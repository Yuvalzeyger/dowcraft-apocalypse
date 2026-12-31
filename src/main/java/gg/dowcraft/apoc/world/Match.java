package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.RuleCatalog;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.script.Arena;
import gg.dowcraft.apoc.script.Scar;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.Abilities;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Runs the match: starts and stops the rules, and turns their effects into real changes in the world. */
public final class Match {
    /** Effects that change something in Minecraft today. Others are remembered but wait for the unit or system they belong to. */
    private static final Set<String> WORKING = Set.of("income_requisition_player_modifier", "income_faith_player_modifier", "income_power_player_modifier", "cost_time_modifier", "cost_requisition_modifier", "cost_power_modifier",
            "production_speed_modifier", "construction_speed_modifier", "health_maximum_modifier", "health_maximum_player_modifier", "health_regeneration_modifier", "ability_recharge_modifier",
            "morale_maximum_player_modifier", "morale_maximum_squad_modifier", "morale_rangeddamage_received_modifier", "max_damage_weapon_modifier", "min_damage_weapon_modifier", "armour_modifier",
            "max_squad_cap_player_modifier", "max_support_cap_player_modifier", "squad_cap_player_modifier", "support_cap_player_modifier", "speed_maximum_modifier", "sight_radius_modifier",
            "keen_sight_radius_modifier", "health_rangedamage_received_1_modifier", "health_meleedamage_received_modifier", "accuracy_weapon_modifier", "accuracy_ranged_weapon_modifier",
            "max_troopers_squad_modifier", "max_range_weapon_modifier", "default_weapon_modifier_hardpoint1", "default_weapon_modifier_hardpoint2", "default_weapon_modifier_hardpoint3", "default_weapon_modifier_hardpoint4", "default_weapon_modifier_hardpoint5");
    private static final Identifier HEALTH = Identifier.of(Apocalypse.ID, "health"), SPEED = Identifier.of(Apocalypse.ID, "speed"), DAMAGE = Identifier.of(Apocalypse.ID, "damage"), SIGHT = Identifier.of(Apocalypse.ID, "sight");

    private static MinecraftServer server;
    private static ApocState state;
    private static Scar scar;
    private static MatchSettings pending;
    private static int lastPanel = -1, lastMods = -1;
    private static boolean reveal;
    private static final Set<UUID> safe = new HashSet<>();
    private static final Map<UUID, Long> hit = new HashMap<>();
    private static final Set<Integer> asleep = new HashSet<>(), noRaids = new HashSet<>(), wantsObjective = new HashSet<>();
    private static final Map<Integer, int[]> fixedCaps = new HashMap<>();
    private static final Map<Integer, Double> rich = new HashMap<>();
    private static final List<Mine> mines = new ArrayList<>();

    private record Mine(int faction, BlockPos pos) {}

    private Match() {}

    public static void register() {
        Census.register();
        Wild.register();
        ServerLifecycleEvents.SERVER_STARTED.register(Match::open);
        ServerLifecycleEvents.SERVER_STOPPING.register(Lamps::out);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> close());
        ServerTickEvents.END_SERVER_TICK.register(Match::tick);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((e, src, n) -> !(safe.contains(e.getUuid()) || inSafeSquad(e)));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((e, src, n) -> Wards.allow(e, src));
        ServerLivingEntityEvents.AFTER_DEATH.register(Match::died);
        ServerPlayerEvents.AFTER_RESPAWN.register((a, b, alive) -> { ApocNet.sendInfo(b); Kept.back(b); });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((e, w) -> { Beasts.fit(e); Paths.fit(e); });
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register(Paths::crossed);
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((h, s, srv) -> srv.execute(() -> { ApocNet.sendInfo(h.player); gg.dowcraft.apoc.net.Prices.tell(h.player); }));
    }

    private static void open(MinecraftServer s) {
        close();
        server = s;
        state = ApocState.get(s);
        Census.read(state.census);
        Outer.load(state.outer);
        gg.dowcraft.apoc.ai.Commander.read(state.commander);
        if (DowWorld.state(s).setup && !state.known) {
            state.known = true;
            if (state.settings == null) state.settings = MatchSettings.forOldWorld();
        }
        Training.read(state.training);
        Research.read(state.research);
        Tech.read(state.tech);
        gg.dowcraft.apoc.tech.Stock.read(state.tech.getCompound("stock"));
        gg.dowcraft.apoc.kit.Garrison.read(state.tech.getCompound("garrison"));
        gg.dowcraft.apoc.kit.Fortress.read(state.tech.getCompound("fortress"));
        gg.dowcraft.apoc.kit.Leaders.read(state.tech.getCompound("leaders"));
        Elements.read(state.tech.getCompound("places"));
        Outposts.read(state.tech.getCompound("posts"));
        gg.dowcraft.apoc.kit.Bless.read(state.tech.getCompound("bless"));
        Orders.read(state.tech.getCompound("rally"));
        Marks.read(state.tech.getCompound("marks"));
        gg.dowcraft.apoc.kit.Squads.read(state.tech.getList("squads", 10));
        Quests.read(state.tech.getCompound("quests"));
        Villages.read(state.tech.getCompound("villages"));
        Mapped.read(state.mapped);
        gg.dowcraft.apoc.net.Prices.watch(s, true);
        Morale.on = settings().on(WorldOption.MORALE) || settings().rules.stream().anyMatch(r -> r.contains("fallback") || r.contains("surrender"));
    }

    private static void close() {
        if (scar != null) scar.ended();
        Income.clear();
        gg.dowcraft.apoc.kit.Garrison.clear();
        gg.dowcraft.apoc.kit.Fortress.clear();
        gg.dowcraft.apoc.kit.Warp.clear();
        gg.dowcraft.apoc.kit.Ascend.clear();
        gg.dowcraft.apoc.ai.Tactics.clear();
        gg.dowcraft.apoc.kit.Leaders.clear();
        Orders.clear();
        Marks.clear();
        Outposts.clear();
        Elements.clear();
        Workers.clear(); Trees.clear(); Jobs.clear(); Deeds.clear(); Paths.clear(); below.clear(); Bodies.clear(); Biomass.clear(); Tunnels.clear(); Feats.clear(); Stealth.clear(); gg.dowcraft.apoc.ai.Larder.clear(); Launch.clear(); Craters.clear();
        server = null;
        state = null;
        scar = null;
        pending = null;
        reveal = false;
        Mods.clear();
        gg.dowcraft.apoc.kit.Cast.clear();
        gg.dowcraft.apoc.kit.Traits.clear(); gg.dowcraft.apoc.kit.Guns.clear(); gg.dowcraft.apoc.kit.Squads.clear(); gg.dowcraft.apoc.kit.Builders.clear(); gg.dowcraft.apoc.kit.Bless.clear();
        gg.dowcraft.apoc.kit.Hold.clear();
        gg.dowcraft.apoc.kit.Garage.clear();
        gg.dowcraft.apoc.ai.Convoy.clear();
        gg.dowcraft.apoc.ai.Marcher.clear();
        Heavy.clear();
        Trade.clear();
        gg.dowcraft.apoc.kit.Delivery.clear();
        Hud.clear();
        Morale.clear();
        Nerve.clear();
        Shields.clear();
        Siege.reset();
        Heat.reset();
        Outer.clear();
        Zone.clear();
        Wild.clear();
        Research.clear();
        Tech.clear();
        gg.dowcraft.apoc.tech.Stock.clear();
        Quests.clear();
        Territory.clear();
        Villages.clear();
        Ruin.clear();
        Provisions.clear();
        gg.dowcraft.apoc.ai.Avatar.clear();
        Mapped.clear();
        gg.dowcraft.apoc.kit.Strike.clear();
        gg.dowcraft.apoc.ai.Commander.clear();
        Training.clear();
        Speech.clear();
        Census.clear();
        safe.clear();
        hit.clear();
        asleep.clear();
        noRaids.clear();
        wantsObjective.clear();
        fixedCaps.clear();
        rich.clear();
        mines.clear();
    }

    public static MatchSettings settings() {
        if (state != null && state.settings != null) return state.settings;
        if (pending != null) return pending;
        return new MatchSettings();
    }

    public static MinecraftServer server() { return server; }
    public static Scar scar() { return scar; }
    public static ApocState state() { return state; }
    public static boolean revealed() { return reveal; }

    /** New settings from the setup screen or the in-game screen. */
    public static void choose(MatchSettings s) {
        if (state == null) { pending = s; return; }
        boolean rules = state.settings == null || !state.settings.rules.equals(s.rules);
        state.settings = s;
        if (rules) {
            state.finished = "";
            state.scriptData = new com.google.gson.JsonObject();
            state.sides = new com.google.gson.JsonObject();
            state.matchTime = 0;
            stopRules();
        }
        Morale.on = s.on(WorldOption.MORALE) || s.rules.stream().anyMatch(r -> r.contains("fallback") || r.contains("surrender"));
        ApocNet.sendInfoToAll();
    }

    private static void stopRules() {
        if (scar != null) scar.ended();
        scar = null;
        Mods.clear();
        gg.dowcraft.apoc.kit.Cast.clear();
        gg.dowcraft.apoc.kit.Traits.clear();
        gg.dowcraft.apoc.kit.Hold.clear();
        gg.dowcraft.apoc.kit.Garage.clear();
        gg.dowcraft.apoc.ai.Convoy.clear();
        gg.dowcraft.apoc.ai.Marcher.clear();
        Heavy.clear();
        Trade.clear();
        gg.dowcraft.apoc.kit.Delivery.clear();
        Tech.changed();
        Villages.again();
        Keeps.again();
        Hud.clear();
        safe.clear();
        asleep.clear();
        noRaids.clear();
        wantsObjective.clear();
        fixedCaps.clear();
        mines.clear();
        reveal = false;
    }

    /** Survival rules need every computer army on the same side, against you. */
    public static boolean survivalRule(MatchSettings s) {
        for (String id : s.rules) {
            RuleCatalog.Rule r = RuleCatalog.all().get(id);
            if (r != null && r.kind() == RuleCatalog.Kind.SURVIVAL) return true;
        }
        return false;
    }

    private static boolean ready(DowState dow) {
        for (DowState.Choice c : dow.choices.values()) if (c.hq != null && !c.bases.isEmpty()) return true;
        return false;
    }

    public static void beforeSave(ApocState s) {
        if (server == null || s != state) return;
        s.census = Census.write();
        s.commander = gg.dowcraft.apoc.ai.Commander.write();
        gg.dowcraft.apoc.ai.Genes.save();
        s.outer = Outer.write();
        s.training = Training.write();
        s.research = Research.write();
        var old = s.tech;
        s.tech = Tech.write();
        // little marks that nobody else keeps
        for (String k : new String[] {"starts", "remotes"}) if (old.contains(k)) s.tech.put(k, old.get(k));
        s.tech.put("villages", Villages.write());
        s.tech.put("quests", Quests.write());
        s.tech.put("places", Elements.write());
        s.tech.put("posts", Outposts.write());
        s.tech.put("bless", gg.dowcraft.apoc.kit.Bless.write());
        s.tech.put("rally", Orders.write());
        s.tech.put("marks", Marks.write());
        s.tech.put("squads", gg.dowcraft.apoc.kit.Squads.write());
        s.tech.put("garrison", gg.dowcraft.apoc.kit.Garrison.write());
        s.tech.put("fortress", gg.dowcraft.apoc.kit.Fortress.write());
        s.tech.put("leaders", gg.dowcraft.apoc.kit.Leaders.write());
        s.tech.put("stock", gg.dowcraft.apoc.tech.Stock.write());
        s.mapped = Mapped.write();
        if (scar != null) {
            s.scriptData = scar.save();
            s.matchTime = scar.time;
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            for (Arena.Side d : scar.arena.sides) {
                com.google.gson.JsonObject j = new com.google.gson.JsonObject();
                j.addProperty("alive", d.alive);
                j.addProperty("index", d.index);
                j.addProperty("team", d.team);
                j.addProperty("army", d.army);
                j.addProperty("name", d.name);
                j.addProperty("start", d.start.asLong());
                j.addProperty("killed", d.killed);
                j.addProperty("lost", d.lost);
                j.addProperty("razed", d.razed);
                j.addProperty("fell", d.fell);
                o.add(String.valueOf(d.faction), j);
            }
            o.add("away", scar.arena.writeAway());
            s.sides = o;
        }
    }

    // ---- every tick

    private static void tick(MinecraftServer s) {
        if (state == null || s != server) return;
        DowState dow = DowWorld.state(s);
        ServerWorld w = s.getOverworld();
        long t = s.getTicks();
        if (t % 40 == 11) gg.dowcraft.apoc.net.Prices.watch(s, false);
        if (!dow.setup) return;
        if (!state.known) {
            state.known = true;
            if (state.settings == null) state.settings = pending != null ? pending : new MatchSettings();
            pending = null;
            ApocNet.sendInfoToAll();
        }
        MatchSettings set = settings();
        if (t % 20 == 3) {
            Kept.rule(s);
            WorldMaker.wake(w, dow);
            Census.refresh();
            gg.dowcraft.apoc.kit.Buffs.tick(w.getTime());
            Morale.tick(w.getTime());
            Nerve.tick(s);
            Shields.tick(w);
            effects(w);
            mines(w);
            Outer.tick(s, dow, set, t);
            gg.dowcraft.apoc.ai.Commander.tick(w, dow, set);
            if (scar != null) scar.arena.march();
        }
        if (t % 200 == 50) WorldMaker.expand(w, dow, state, set);
        if (t % 20 == 7) s.getWorlds().forEach(Heat::tick);
        if (t % 200 == 150) Siege.enemyWalls(w, dow, state, set);
        if (t % 20 == 9) bonus(dow, set);
        gg.dowcraft.apoc.kit.Bless.tick(s);
        Training.tick(s);
        gg.dowcraft.apoc.kit.Cast.tick(s);
        gg.dowcraft.apoc.kit.Strike.tick(s);
        gg.dowcraft.apoc.kit.Warp.tick();
        gg.dowcraft.apoc.kit.Ascend.tick();
        if (t % 20 == 8) { gg.dowcraft.apoc.kit.Fortress.tick(s); gg.dowcraft.apoc.kit.Warp.think(); gg.dowcraft.apoc.kit.Ascend.think(); }
        gg.dowcraft.apoc.ai.Convoy.tick(w);
        gg.dowcraft.apoc.ai.Marcher.tick(w);
        Heavy.tick(w, t);
        if (t % 4 == 1) Ruin.tick(w);
        if (t % 2 == 0) gg.dowcraft.apoc.kit.Works.tick();
        if (t % 10 == 5) Stealth.tick(s);
        if (t % 2 == 0) Launch.tick(s);
        if (t % 2 == 1) for (ServerPlayerEntity q : s.getPlayerManager().getPlayerList()) if (q.getVehicle() instanceof VehicleEntity car) {
            int cd = ((gg.dowcraft.apoc.kit.Bless.Reload) car).apoc$reload();
            int[] was = driving.computeIfAbsent(q.getUuid(), k -> new int[] {-1, 1});
            if (cd > was[1] || cd > was[0]) was[1] = Math.max(1, cd);
            if (cd != was[0]) { was[0] = cd; net.minecraft.nbt.NbtCompound n = new net.minecraft.nbt.NbtCompound(); n.putString("t", "drive"); n.putInt("cd", cd); n.putInt("max", was[1]); gg.dowcraft.apoc.plan.PlanNet.send(q, n); }
        } else driving.remove(q.getUuid());
        Craters.tick();
        if (t % 10 == 7 && settings().rules.contains("zzz_dev_instant")) for (Census.Rec r : new ArrayList<>(Census.all())) if (r.kind == Census.Kind.BUILDING && r.live instanceof StructureEntity b && b.isAlive() && b.progress() < 1) b.build(1f);
        if (t % 100 == 37) Wards.tick(s, w, dow);
        if (t % 20 == 12) Villages.guards(w, dow);
        if (t % 20 == 2) { Provisions.tick(s); Income.tick(s); }
        if (t % 20 == 4) gg.dowcraft.apoc.ai.Avatar.tick(s, w, dow);
        if (t % 4 == 0) gg.dowcraft.apoc.ai.Commander.mines(w);
        if (t % 4 == 1) Lamps.tick(s);
        if (t % 1200 == 611) Trade.restock();
        if (t % 20 == 11) { Boost.tick(s); gg.dowcraft.apoc.kit.Hold.tick(s); gg.dowcraft.apoc.kit.Garage.tick(s); gg.dowcraft.apoc.kit.Delivery.tick(s); Deeds.drop(s); Deeds.armies(s); Deeds.archons(s); Paths.tick(s); Biomass.tick(s); Tunnels.tick(); Feats.tick(s); gg.dowcraft.apoc.kit.Titans.tick(s); for (ServerPlayerEntity sp : s.getPlayerManager().getPlayerList()) gg.dowcraft.apoc.kit.Skills.tick(sp); }
        Raids.tick(w, dow, set);
        if (t % 10 == 6) Outer.capture(s);
        if (t % 10 == 8) Wild.capture(w, dow);
        if (t % 20 == 13) Research.tick(s);
        if (t % 20 == 14) Tech.tick(s);
        if (t % 20 == 16) Quests.tick(s);
        if (t % 20 == 17 && DowWorld.state(s).setup) Territory.tick(s.getOverworld(), DowWorld.state(s));
        if (t % 20 == 18 && DowWorld.state(s).setup) Villages.tick(s.getOverworld(), DowWorld.state(s));
        if (t % 20 == 15) gg.dowcraft.apoc.tech.Stock.tick(s);
        if (t % 20 == 16) Mapped.tick(s);
        if (t % 20 == 3) { Speech.points(w, dow); Speech.watch(w, dow); Orders.tick(w); }
        if (t % 1200 == 611) Income.slagTick(dow);
        if (t % 5 == 1) for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) gg.dowcraft.apoc.kit.Guns.tick(p);
        if (t % 20 == 5) { gg.dowcraft.apoc.kit.Guns.count(w); gg.dowcraft.apoc.kit.Squads.tick(s); }
        if (t % 100 == 37) Marks.tick(w.getServer());
        if (t % 10 == 7) gg.dowcraft.apoc.kit.Leaders.tick();
        if (t % 20 == 6) { Outposts.tick(s); Trees.tick(); Workers.tick(s, w, dow); Jobs.tick(s, w, dow); Bodies.tick(s, w, dow); gg.dowcraft.apoc.kit.Builders.tick(s); gg.dowcraft.apoc.kit.Bless.think(s); Remote.tick(s, w, dow); }
        if (t % 40 == 27) Elements.tick(dow);
        if (t % 20 == 13) gg.dowcraft.apoc.ai.Tactics.tick(w);
        if (scar == null && state.finished.isEmpty() && !set.rules.isEmpty() && t % 20 == 7 && ready(dow) && !s.getPlayerManager().getPlayerList().isEmpty()) start(set);
        if (scar != null) {
            if (t % 10 == 1) { Census.refresh(); scar.arena.refresh(); }
            scar.tick();
        }
        if (t % 10 == 5 && (Hud.version != lastPanel || Mods.version != lastMods || t % 100 == 5)) {
            lastPanel = Hud.version;
            lastMods = Mods.version;
            ApocNet.sendInfoToAll();
        }
    }

    private static void start(MatchSettings set) {
        Arena arena = new Arena(server);
        arena.build(set, state.matchTime > 0 ? state.sides : null);
        scar = new Scar(arena);
        for (Arena.Side d : arena.sides) {
            var j = state.sides.get(String.valueOf(d.faction));
            if (j == null) continue;
            var o = j.getAsJsonObject();
            d.alive = o.get("alive").getAsBoolean();
            d.killed = o.get("killed").getAsInt();
            d.lost = o.get("lost").getAsInt();
            d.razed = o.get("razed").getAsInt();
            if (o.has("fell")) d.fell = o.get("fell").getAsInt();
        }
        if (state.matchTime > 0 && state.sides.has("away")) arena.readAway(state.sides.getAsJsonArray("away"));
        List<String> ids = new ArrayList<>(set.rules);
        if (!Boolean.getBoolean("apoc.test")) ids.removeIf(RuleCatalog::hidden);
        // threats, tasks and helps are part of Survival, so it comes with them
        if (!ids.contains("survival_anywhere") && !ids.contains("survival_stronghold") && ids.stream().anyMatch(x -> !x.equals("zombieapocalypse") && RuleCatalog.all().containsKey(x) && RuleCatalog.all().get(x).kind() == RuleCatalog.Kind.SURVIVAL)) ids.add("survival_anywhere");
        for (RuleCatalog.Rule r : RuleCatalog.all().values()) if (r.alwaysOn() && !ids.contains(r.id()) && r.kind() != RuleCatalog.Kind.AI && r.kind() != RuleCatalog.Kind.DEV) ids.add(r.id());
        ids.sort(null);
        if (state.matchTime > 0) scar.resume(state.scriptData, state.matchTime);
        else for (String id : set.rules) if (RuleCatalog.all().containsKey(id)) Apocalypse.LOG.info("Match rule: {}", RuleCatalog.all().get(id).title());
        scar.load(ids);
        Hud.cue(server, state.matchTime > 0 ? "The match goes on" : "The match has begun", set.rules.size() + (set.rules.size() == 1 ? " rule" : " rules") + " from Ultimate Apocalypse. Type /rules to see them.", "gold");
        ApocNet.sendInfoToAll();
    }

    private static void bonus(DowState dow, MatchSettings set) {
        if (state.bonusGiven || !ready(dow)) return;
        state.bonusGiven = true;
        for (DowState.Choice c : dow.choices.values()) if (c.hq != null) for (var e : dow.choices.entrySet()) if (e.getValue() == c && server.getPlayerManager().getPlayer(e.getKey()) instanceof ServerPlayerEntity p) Crew.gift(p);
        int n = (int) set.get(WorldOption.START_BONUS);
        if (n > 0) for (DowState.Choice c : dow.choices.values()) c.bankReq += n;
        dow.markDirty();
    }

    public static boolean abilities() { return server == null || settings().on(WorldOption.ABILITIES); }

    // ---- turning modifiers into changes

    public static boolean works(String type) {
        return WORKING.contains(type);
    }

    /** One value for a unit: whole army, its own name, its squad's name and itself. */
    public static double mul(int faction, String type, String ebp, UUID id) {
        double all = Mods.mul(faction, type, ebp, id == null ? null : "#" + id, squadMark(id));
        double base = Mods.mul(faction, type), best = 1;
        for (String s : Blueprints.squadsOf(ebp)) {
            double n = Mods.mul(faction, type, s) / (base == 0 ? 1 : base);
            if (Math.abs(n - 1) > Math.abs(best - 1)) best = n;
        }
        return all * best * gg.dowcraft.apoc.kit.Buffs.mul(id, type);
    }

    /** {times, plus}: a price becomes price * times + plus. */
    public static double[] line(int faction, String type, String ebp) {
        double at0 = Mods.get(faction, type, 0, ebp), at1 = Mods.get(faction, type, 1, ebp), all0 = Mods.get(faction, type, 0), all1 = Mods.get(faction, type, 1), times = all1 - all0, best = 1, plus = at0;
        for (String s : Blueprints.squadsOf(ebp)) {
            double a = Mods.get(faction, type, 0, s), n = (Mods.get(faction, type, 1, s) - a) / (times == 0 ? 1 : times);
            if (Math.abs(n - 1) > Math.abs(best - 1)) best = n;
        }
        return new double[] {(at1 - at0) * best, plus * best};
    }

    private static String squadMark(UUID id) {
        if (id == null || scar == null) return null;
        Census.Rec r = Census.get(id);
        if (r == null || r.live == null) return null;
        Arena.Squad q = scar.arena.squadOf(r.live);
        return q == null ? null : "#" + q.id;
    }

    /** Tyranids that are underground now. */
    private static final java.util.Set<UUID> below = new java.util.HashSet<>();

    private static void effects(ServerWorld w) {
        for (Census.Rec r : Census.all()) {
            if (r.live == null) continue;
            double hp = Mods.mul(r.faction, "health_maximum_player_modifier") * mul(r.faction, "health_maximum_modifier", r.ebp, r.id);
            hp *= Trees.of(r, Trees.Effect.HEALTH);
            attribute(r.live, EntityAttributes.GENERIC_MAX_HEALTH, HEALTH, hp, true);
            if (r.kind == Census.Kind.BUILDING) continue;
            double speed = mul(r.faction, "speed_maximum_modifier", r.ebp, r.id);
            if (r.live instanceof WarriorEntity k && Morale.broken(k)) speed *= 1.2;
            attribute(r.live, EntityAttributes.GENERIC_FOLLOW_RANGE, SIGHT, mul(r.faction, "sight_radius_modifier", r.ebp, r.id) * Elements.sight(r.live, r.faction), false);
            speed *= Provisions.pace(r.id) * Elements.pace(r.live, r.faction);
            if (r.live instanceof gg.dowcraft.entity.WorkerEntity k) speed *= Workers.pace(k.owner(), k.faction()) * gg.dowcraft.apoc.kit.Builders.foreman(k, k.owner(), k.faction());
            speed *= Trees.of(r, Trees.Effect.WALK);
            double mends = Trees.of(r, Trees.Effect.REGEN);
            if (mends > 0 && r.live.isAlive() && r.live.getHealth() < r.live.getMaxHealth()) r.live.heal((float) (r.live.getMaxHealth() * mends / 100));
            if (r.live instanceof gg.dowcraft.entity.VehicleEntity wetv) speed *= Heavy.wet(wetv);
            Paths.lava(r.live);
            // Tyranids rule the underground (T55): no sky above and well below the surface, they are faster, hit harder and mend
            boolean deep = Sheets.FACTIONS.get(Math.max(0, r.faction)).id().equals("tyranids") && settings().on(WorldOption.TRAITS) && !w.isSkyVisible(r.live.getBlockPos().up()) && r.live.getY() < w.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, r.live.getBlockX(), r.live.getBlockZ()) - 4;
            if (deep) { speed *= 1.25; below.add(r.id); if (r.live.getHealth() < r.live.getMaxHealth()) r.live.heal(r.live.getMaxHealth() * 0.02f); } else below.remove(r.id);
            // Tyranids swim and never drown (T47)
            if (r.live.isTouchingWater() && r.kind != Census.Kind.VEHICLE && settings().on(WorldOption.TRAITS) && Sheets.FACTIONS.get(Math.max(0, r.live instanceof WarriorEntity tw ? tw.faction() : r.faction)).id().equals("tyranids")) {
                r.live.setAir(r.live.getMaxAir());
                var eff = r.live.getAttributeInstance(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY);
                if (eff != null && eff.getBaseValue() < 0.8) eff.setBaseValue(0.8);
            }
            if (gg.dowcraft.apoc.kit.Buffs.stuck(r.id)) speed = 0;
            attribute(r.live, EntityAttributes.GENERIC_MOVEMENT_SPEED, SPEED, gait(r.live, r.ebp, speed), false);
            double heal = Mods.get(r.faction, "health_regeneration_modifier", 0, r.ebp);
            if (heal > 0 && r.live.getHealth() < r.live.getMaxHealth()) r.live.heal((float) Math.min(4, heal / 20));
            if (Mods.on(r.faction, "keen_sight_radius_modifier", r.ebp) || mul(r.faction, "keen_sight_radius_modifier", r.ebp, r.id) > 1) {
                for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new Box(r.live.getBlockPos()).expand(6), LivingEntity::isInvisible)) if (Census.get(e.getUuid()) == null || Census.get(e.getUuid()).faction != r.faction) e.setInvisible(false);
            }
        }
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            int f = DowWorld.playerFaction(p);
            DowData.Role role = f < 0 ? null : DowWorld.playerRole(p);
            String ebp = role == null ? "" : Blueprints.base(role.row().ebps());
            double hp = f < 0 ? 1 : (gg.dowcraft.apoc.kit.Traits.honour(role) && !gg.dowcraft.apoc.kit.Become.plain(p) ? gg.dowcraft.apoc.kit.Traits.HONOUR_HP : 1) * Mods.mul(f, "health_maximum_player_modifier") * mul(f, "health_maximum_modifier", ebp, p.getUuid());
            attribute(p, EntityAttributes.GENERIC_MAX_HEALTH, HEALTH, Math.max(0.3, hp), true);
            gg.dowcraft.apoc.kit.Traits.wear(p, role, f, ebp);
        }
    }

    /** UA's speeds next to a marine's. A mob that walks by itself moves with the square of its speed value, so roots are taken here. */
    private static double gait(LivingEntity e, String ebp, double times) {
        if (times <= 0) return 0;
        if (!Scale.on() || !(e instanceof WarriorEntity) && !(e instanceof VehicleEntity v && !v.hasControllingPassenger() && v.row() != null && gg.dowcraft.Sheets.FLIGHT.stream().noneMatch(x -> x.kind().equals(v.row().kind())))) return times;
        double base = e.getAttributeBaseValue(EntityAttributes.GENERIC_MOVEMENT_SPEED), ua = Math.max(6, Math.min(60, gg.dowcraft.apoc.kit.Traits.of(e instanceof VehicleEntity v ? v.row().ebps() : ((WarriorEntity) e).baseRole() == null ? null : ((WarriorEntity) e).baseRole().row().ebps()).speed()));
        return base <= 0 ? times : 0.28 * Math.sqrt(ua / 16 * times * (e instanceof VehicleEntity ? settings().get(WorldOption.VEHICLE_SPEED) : 1)) / base;
    }

    /** Speed at once, without waiting for the second to pass: for a soldier just stunned or spurred on. */
    public static void hurry(LivingEntity e) {
        Census.Rec r = Census.get(e.getUuid());
        if (r == null || r.kind == Census.Kind.BUILDING) { if (e instanceof ServerPlayerEntity p) { int f = DowWorld.playerFaction(p); DowData.Role role = f < 0 ? null : DowWorld.playerRole(p); if (role != null) gg.dowcraft.apoc.kit.Traits.wear(p, role, f, Blueprints.base(role.row().ebps())); } return; }
        attribute(e, EntityAttributes.GENERIC_MOVEMENT_SPEED, SPEED, gait(e, r.ebp, gg.dowcraft.apoc.kit.Buffs.stuck(r.id) ? 0 : mul(r.faction, "speed_maximum_modifier", r.ebp, r.id)), false);
    }

    public static void attribute(LivingEntity e, RegistryEntry<EntityAttribute> which, Identifier id, double times, boolean health) {
        EntityAttributeInstance a = e.getAttributeInstance(which);
        if (a == null) return;
        EntityAttributeModifier have = a.getModifier(id);
        double want = times - 1;
        if (have == null ? Math.abs(want) < 1e-4 : Math.abs(have.value() - want) < 1e-4) return;
        float part = health ? e.getHealth() / Math.max(0.01f, e.getMaxHealth()) : 0;
        a.removeModifier(id);
        if (Math.abs(want) >= 1e-4) a.addPersistentModifier(new EntityAttributeModifier(id, want, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        if (health && !e.isDead()) e.setHealth(Math.max(0.5f, part * e.getMaxHealth()));
    }

    /** Changes a hit's strength: the attacker's weapon effects, broken morale and the victim's protection. */
    public static float damage(LivingEntity victim, DamageSource src, float amount) {
        if (server == null || victim.getWorld().isClient) return amount;
        if (gg.dowcraft.apoc.kit.Cast.dealing) return gg.dowcraft.apoc.kit.Buffs.keep(victim, amount * (float) gg.dowcraft.apoc.kit.Buffs.ward(victim, true));
        float n = amount;
        Entity by = src.getAttacker();
        // neutral daemons and the monsters beside them don't hurt each other
        if (by instanceof LivingEntity one && (Keeps.wild(one) && (Wild.wild(victim) || Keeps.wild(victim)) || Keeps.wild(victim) && Wild.wild(one))) return 0;
        if (by != null && gg.dowcraft.apoc.kit.Buffs.unarmed(by.getUuid(), src.getSource() != by)) return 0;
        if (by instanceof ServerPlayerEntity shooter) { Census.Rec hitRec = Census.get(victim.getUuid()); if (hitRec != null && hitRec.owner == null) gg.dowcraft.apoc.ai.Commander.betrayed(DowWorld.playerFaction(shooter), hitRec.faction); }
        float ua = Scale.damage(victim, src);
        if (ua >= 0) n = ua;
        else if (victim instanceof gg.dowcraft.entity.StructureEntity wall && wall.isWall()) n = Siege.againstWall(by, n);
        n *= Provisions.might(by);
        if (by instanceof LivingEntity brewed && settings().on(WorldOption.POTIONS)) n *= Deeds.brew(brewed, src.getSource() != by);
        if (by instanceof ServerPlayerEntity shooter && victim instanceof gg.dowcraft.entity.StructureEntity hitOne) gg.dowcraft.apoc.ai.Commander.lead(DowWorld.playerFaction(shooter), hitOne.faction());
        else if (by instanceof WarriorEntity soldier && soldier.owner() != null && victim instanceof gg.dowcraft.entity.StructureEntity hitOne) gg.dowcraft.apoc.ai.Commander.lead(soldier.faction(), hitOne.faction());
        boolean ranged = src.getSource() != by;
        int from = -1;
        if (by != null) {
            Census.Rec a = Census.get(by.getUuid());
            if (a != null) {
                from = a.faction;
                n *= (float) ((mul(a.faction, "max_damage_weapon_modifier", a.ebp, a.id) + mul(a.faction, "min_damage_weapon_modifier", a.ebp, a.id)) / 2);
                n *= (float) ((Scale.weapons(a.faction, "max_damage_weapon_modifier", by, ranged) + Scale.weapons(a.faction, "min_damage_weapon_modifier", by, ranged)) / 2);
                n *= (float) Trees.of(a, Trees.Effect.DAMAGE) * Biomass.deals(a.owner);
                if (below.contains(a.id)) n *= 1.15f;
                if (ranged) n *= (float) Math.min(1.5, mul(a.faction, "accuracy_weapon_modifier", a.ebp, a.id) * gg.dowcraft.apoc.kit.Buffs.mul(a.id, "entity_accuracy_modifier"));
                n *= (float) gg.dowcraft.apoc.kit.Buffs.pace(a.id);
                if (by instanceof WarriorEntity w && Morale.broken(w)) n *= ranged ? 0.2f : 0.5f;
                if (by instanceof WarriorEntity w) n = gg.dowcraft.apoc.kit.Arms.hit(w, victim, n, ranged);
            } else if (by instanceof ServerPlayerEntity p) { from = DowWorld.playerFaction(p); n *= gg.dowcraft.apoc.kit.Traits.strength(p, from, ranged) * (float) Trees.of(p, Trees.Effect.DAMAGE); if (Nerve.broken(p.getUuid())) n *= ranged ? 0.5f : 0.7f; }
        }
        if (victim instanceof ServerPlayerEntity) n *= (float) gg.dowcraft.apoc.kit.Buffs.ward(victim, ranged);
        Census.Rec v = Census.get(victim.getUuid());
        if (v != null) {
            n *= (float) mul(v.faction, ranged ? "health_rangedamage_received_1_modifier" : "health_meleedamage_received_modifier", v.ebp, v.id);
            if (ranged) n *= (float) gg.dowcraft.apoc.kit.Buffs.mul(v.id, "health_rangedamage_received_2_modifier");
            double armour = mul(v.faction, "armour_modifier", v.ebp, v.id);
            if (armour > 0) n /= (float) armour;
            n /= (float) Math.max(0.1, Trees.of(v, Trees.Effect.ARMOUR));
            n *= Biomass.takes(v.owner);
            hit.put(victim.getUuid(), victim.getWorld().getTime());
            if (scar != null) scar.hurt(victim, from);
            if (victim instanceof WarriorEntity w) Morale.hit(w, n, src.isIn(net.minecraft.registry.tag.DamageTypeTags.IS_FIRE));
        }
        if (victim instanceof ServerPlayerEntity hurt) Nerve.hit(hurt, n, src.isIn(net.minecraft.registry.tag.DamageTypeTags.IS_FIRE));
        int to = v != null ? v.faction : victim instanceof ServerPlayerEntity p ? DowWorld.playerFaction(p) : -1;
        MatchSettings m = settings();
        if (from >= 0) n *= (float) m.get(mine(from) ? WorldOption.MY_HIT : WorldOption.FOE_HIT);
        if (to >= 0) n /= (float) Math.max(0.1, m.get(mine(to) ? WorldOption.MY_TOUGH : WorldOption.FOE_TOUGH));
        // UA's retaliation (Act of Faith: Divine Retribution): a share of the hit goes back to whoever dealt it
        if (!striking && by instanceof LivingEntity back && back != victim && back.isAlive()) {
            double share = gg.dowcraft.apoc.kit.Buffs.add(victim.getUuid(), ranged ? "retaliation_ranged_modifier" : "retaliation_modifier") / 100;
            if (share > 0 && n > 0) { striking = true; try { back.damage(victim.getDamageSources().thorns(victim), (float) (n * Math.min(1, share))); } finally { striking = false; } }
        }
        return gg.dowcraft.apoc.kit.Buffs.keep(victim, Shields.take(victim, n));
    }
    private static boolean striking;

    /** Does somebody real play this army? The walking commanders are players to Minecraft too. */
    public static boolean mine(int faction) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) if (!gg.dowcraft.apoc.ai.Avatar.is(p) && DowWorld.playerFaction(p) == faction) return true;
        return false;
    }


    // ---- what the scripts ask for

    private static boolean inSafeSquad(LivingEntity e) {
        if (scar == null) return false;
        Arena.Squad q = scar.arena.squadOf(e);
        return q != null && q.invulnerable;
    }

    public static void invulnerable(UUID id, boolean on) {
        if (id == null) return;
        if (on) safe.add(id); else safe.remove(id);
    }

    public static boolean invulnerable(UUID id) { return id != null && safe.contains(id); }

    public static boolean hitLately(UUID id) { return id != null && server != null && hit.getOrDefault(id, -1000L) + 40 > server.getOverworld().getTime(); }

    public static void revealAll(boolean on) { reveal = on; }

    public static void enemyActive(int faction, boolean on) { if (on) asleep.remove(faction); else asleep.add(faction); }
    public static boolean active(int faction) { return !asleep.contains(faction); }
    public static void enemyRaids(int faction, boolean on) { if (on) noRaids.remove(faction); else noRaids.add(faction); }
    public static boolean mayRaid(int faction) { return active(faction) && !noRaids.contains(faction); }
    public static void enemyWantsObjective(int faction) { wantsObjective.add(faction); }
    public static boolean takeWantsObjective(int faction) { return wantsObjective.remove(faction); }

    /** The computer got resources: every 1,500 or so become a building, up to 6 waiting. */
    public static void enemyRich(int faction, double amount) {
        if (gg.dowcraft.apoc.ai.Commander.gift(faction, amount)) return;
        double n = rich.merge(faction, amount, Double::sum);
        if (server == null || n < 1500) return;
        DowState dow = DowWorld.state(server);
        for (DowState.Base b : dow.bases) if (b.faction == faction && !b.defeated && n >= 1500 && b.pending < 6) { b.pending++; n -= 1500; }
        rich.put(faction, Math.min(n, 9000));
        dow.markDirty();
    }

    /** A rule gives a far-away enemy another building: it goes up when someone comes near. */
    public static void enemyBuilds(int faction) {
        DowState dow = DowWorld.state(server);
        for (DowState.Base b : dow.bases) if (b.faction == faction && !b.defeated && b.pending < 10) { b.pending++; dow.markDirty(); return; }
    }

    /** An army has lost by a rule of ours (its village is dead). With UA's match rules running it is out as UA puts an army out; else its bases fall. */
    public static void fallen(int faction, String why) {
        if (server == null) return;
        if (scar != null) { for (Arena.Side side : scar.arena.sides) if (side.faction == faction && side.alive) { defeat(scar, side, why); return; } }
        DowState dow = DowWorld.state(server);
        boolean human = dow.choices.values().stream().anyMatch(c -> c.faction == faction);
        Hud.cue(server, (human ? "You have" : DowWorld.armyLabel(faction, 0) + " has") + " been defeated", why, "warning");
        if (human) return;
        for (DowState.Base b : dow.bases) if (b.faction == faction) b.defeated = true;
        for (Census.Rec r : new ArrayList<>(Census.all())) if (r.faction == faction && r.owner == null && r.live != null) { if (r.kind == Census.Kind.BUILDING) r.live.kill(); else r.live.discard(); }
        dow.markDirty();
    }

    private static final Map<UUID, int[]> driving = new HashMap<>();

    public static void defeat(Scar s, Arena.Side side, String why) {
        if (!side.alive) return;
        side.alive = false;
        String name = side.name.replaceFirst("^Computer ", "").replaceFirst(" \\d+$", "");
        Hud.cue(server, (side.human ? "You have" : name + " " + (name.endsWith("s") ? "have" : "has")) + " been defeated", "", "warning");
        if (!side.human) {
            DowState dow = s.arena.dow;
            for (int i = 0; i < dow.bases.size(); i++) {
                DowState.Base b = dow.bases.get(i);
                if (b.faction != side.faction || b.defeated) continue;
                b.defeated = true;
            }
            for (Census.Rec r : new ArrayList<>(Census.all())) if (r.faction == side.faction && r.owner == null && r.live != null) {
                if (r.kind == Census.Kind.BUILDING) r.live.kill(); else r.live.discard();
            }
            Set<UUID> gone = new HashSet<>();
            for (Census.Rec r : Census.all()) if (r.faction == side.faction && r.owner == null) gone.add(r.id);
            asleep.add(side.faction);
            dow.markDirty();
        } else for (UUID u : side.players) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(u);
            if (p != null) Hud.title(p, "Defeat", "Your army has fallen", Formatting.DARK_RED);
        }
    }

    public static void won(Scar s, int team, String why) {
        RuleCatalog.Rule rule = RuleCatalog.all().get(why);
        state.finished = "team " + team;
        for (Arena.Side d : s.arena.sides) {
            if (!d.human) continue;
            boolean win = d.team == team;
            String text = rule == null ? "" : win ? rule.win() : rule.lose();
            for (UUID u : d.players) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(u);
                if (p == null) continue;
                Hud.title(p, win ? "Victory!" : "Defeat", text, win ? Formatting.GOLD : Formatting.DARK_RED);
                if (win) DowWorld.victory(p);
            }
        }
    }

    public static void over(Scar s) {
        if (state.finished.isEmpty()) state.finished = "over";
        Hud.cue(server, "The match is over", "The world stays open. Start another match any time with /rules.", "gold");
    }

    private static final Map<String, Integer> tierNames = new HashMap<>();

    /** Research that raises the tier works; the rest waits for UA's research. */
    public static boolean grantResearch(Arena.Side s, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("tier_?(\\d)").matcher(name);
        if (!m.find()) {
            // wargear and other research UA's rules hand out
            var i = gg.dowcraft.apoc.tech.Tech.named(name);
            if (i == null) return false;
            if (s.human) for (UUID u : s.players) { ServerPlayerEntity p = server.getPlayerManager().getPlayer(u); if (p != null && i.race().equals(gg.dowcraft.apoc.tech.Stock.race(s.faction))) gg.dowcraft.apoc.tech.Tech.gift(p, i); }
            else gg.dowcraft.apoc.ai.Commander.learn(s.faction, i.id());
            return true;
        }
        if (!s.human) return false;
        int tier = Math.min(6, Integer.parseInt(m.group(1)));
        for (UUID u : s.players) {
            DowState.Choice c = DowWorld.state(server).choices.get(u);
            if (c != null) c.tier = Math.max(c.tier, tier);
        }
        return true;
    }

    public static int squadMax(Arena.Squad q) {
        Blueprints.Unit u = q.side == null ? null : Blueprints.unit(q.sbp, q.side.faction);
        return u == null || u.role() == null ? 1 : Math.max(1, u.role().squadMax());
    }

    public static void addLeader(Arena.Squad q) {
        List<Census.Rec> m = q.members();
        for (Census.Rec r : m) if (r.leader) return;
        for (Census.Rec r : m) if (r.live instanceof WarriorEntity w && w.baseRole() != null && !gg.dowcraft.apoc.files.UaUnits.leads(w.baseRole().row().ebps()).isEmpty()) {
            WarriorEntity n = gg.dowcraft.apoc.kit.Squads.lead(w, gg.dowcraft.apoc.files.UaUnits.leads(w.baseRole().row().ebps()).get(0));
            if (n != null) q.ids.add(n.getUuid());
            return;
        }
    }

    public static void upgradeWeapons(Arena.Squad q, int n) {
        int left = n;
        for (Census.Rec r : q.members()) if (left > 0 && r.live instanceof WarriorEntity w && w.baseRole() != null) {
            var ups = w.baseRole().row().upgrades();
            for (int i = 0; i < ups.size(); i++) if (w.rangedUp() < 0 && !ups.get(i).melee()) { w.setUpgrades(i, w.meleeUp()); break; }
            left--;
        }
    }

    public static void reinforce(Arena a, Arena.Squad q) {
        if (q.vehicle || q.away || q.members().size() >= squadMax(q)) return;
        for (Census.Rec r : q.members()) if (r.live instanceof WarriorEntity w) {
            // a new man costs what UA asks for him, unless the rules say he is free
            if (w.owner() != null && !settings().on(WorldOption.FREE_REINFORCE) && w.baseRole() != null) {
                DowState.Choice c = DowWorld.state(server).choices.get(w.owner());
                int r1 = w.baseRole().row().reinforce().getOrDefault("dowcraft:requisition", 0), p1 = w.baseRole().row().reinforce().getOrDefault("dowcraft:power", 0);
                if (c == null || c.bankReq < r1 || c.bankPow < p1) return;
                c.bankReq -= r1; c.bankPow -= p1;
            }
            WarriorEntity n = DowCraft.WARRIOR.create(a.world);
            if (n == null) return;
            BlockPos p = DowWorld.surface(a.world, w.getBlockX() + 1, w.getBlockZ() + 1);
            n.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
            n.setup(w.faction(), w.army(), w.slot(), w.owner());
            n.setSquad(w.squad());
            if (w.orderPos() != null) n.order(w.orderPos(), null);
            a.world.spawnEntity(n);
            q.ids.add(n.getUuid());
            return;
        }
    }

    private static final Map<String, String> armour = new HashMap<>();

    public static boolean hasArmour(Arena.Squad q, String name) {
        Blueprints.Squad s = Blueprints.squad(q.sbp);
        String ebp = s == null ? q.sbp : s.trooper();
        String have = armour.computeIfAbsent(ebp, k -> {
            for (String f : UaFiles.list("attrib/ebps")) if (f.endsWith("/" + k + ".rgd")) {
                Object t = Rgd.parse(UaFiles.read(f)).get("type_ext", "type_armour");
                if (t instanceof Map<?, ?> m) for (Object v : m.values()) if (v instanceof String x && x.contains("tp_")) return Blueprints.base(x);
            }
            return "";
        });
        return have.equals(name);
    }

    public static boolean postOn(Arena a, Arena.Ent point) {
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && Math.abs(r.x - point.x) < 7 && Math.abs(r.z - point.z) < 7) return true;
        return false;
    }

    public static void useAbility(LivingEntity e) {
        if (e instanceof WarriorEntity w && w.baseRole() != null) Abilities.use(w, w.baseRole().row().ability(), w.getTarget());
    }

    public static void mines(Arena a, Arena.Side s, double x, double z) {
        for (int i = 0; i < 5; i++) mines.add(new Mine(s.faction, BlockPos.ofFloored(x + (i % 3 - 1) * 3, 0, z + (i / 3) * 3)));
    }

    /** Your own mines glint for you. Anyone else's show a wisp of smoke when you are almost on top of them. */
    private static void glint(ServerWorld w) {
        for (Mine m : mines) for (ServerPlayerEntity p : w.getPlayers()) {
            double d = Math.hypot(p.getX() - m.pos.getX() - 0.5, p.getZ() - m.pos.getZ() - 0.5);
            boolean own = DowWorld.playerFaction(p) == m.faction;
            if (d > (own ? 32 : 4) || !w.isChunkLoaded(m.pos)) continue;
            int y = w.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, m.pos.getX(), m.pos.getZ());
            w.spawnParticles(p, own ? net.minecraft.particle.DustParticleEffect.DEFAULT : net.minecraft.particle.ParticleTypes.SMOKE, false, m.pos.getX() + 0.5, y + 0.2, m.pos.getZ() + 0.5, own ? 3 : 1, 0.15, 0.05, 0.15, 0);
        }
    }

    /** Tells you who got you, and from how far. */
    private static void killer(ServerPlayerEntity p, DamageSource src) {
        Entity by = src.getAttacker();
        if (by == null || by == p) return;
        Census.Rec r = Census.get(by.getUuid());
        String who = by.getName().getString(), army = r != null ? DowWorld.armyLabel(r.faction, r.army) : "";
        p.sendMessage(net.minecraft.text.Text.literal("You were killed by " + who + (army.isEmpty() ? "" : " of the " + army) + ", " + Math.round(by.distanceTo(p)) + " blocks away" + (src.getSource() == by ? ", in close combat." : ".")).formatted(Formatting.RED));
    }

    private static void mines(ServerWorld w) {
        if (w.getTime() % 40 < 4) glint(w);
        for (Iterator<Mine> it = mines.iterator(); it.hasNext(); ) {
            Mine m = it.next();
            if (!w.isChunkLoaded(m.pos())) continue;
            for (Entity e : w.getOtherEntities(null, new Box(m.pos().getX() - 1.5, w.getBottomY(), m.pos().getZ() - 1.5, m.pos().getX() + 2.5, w.getTopY(), m.pos().getZ() + 2.5), e -> e instanceof LivingEntity && !(e instanceof StructureEntity))) {
                Census.Rec r = Census.get(e.getUuid());
                int f = r != null ? r.faction : e instanceof ServerPlayerEntity p && !p.isCreative() && !p.isSpectator() ? DowWorld.playerFaction(p) : -1;
                if (f < 0 || f == m.faction()) continue;
                w.createExplosion(null, e.getX(), e.getY(), e.getZ(), 2.2f, net.minecraft.world.World.ExplosionSourceType.NONE);
                w.spawnParticles(ParticleTypes.EXPLOSION, e.getX(), e.getY(), e.getZ(), 2, 0.4, 0.2, 0.4, 0);
                it.remove();
                break;
            }
        }
    }

    private static void died(LivingEntity e, DamageSource src) {
        if (server == null) return;
        gg.dowcraft.apoc.kit.Ascend.died(e);
        Provisions.feast(e);
        if (e instanceof ServerPlayerEntity d && !gg.dowcraft.apoc.ai.Avatar.is(d)) killer(d, src);
        if (e instanceof ServerPlayerEntity p && settings().on(WorldOption.ONE_LIFE) && state.finished.isEmpty()) {
            state.finished = "died";
            Hud.title(p, "Defeat", "You only had one life", Formatting.DARK_RED);
            if (scar != null) { Arena.Side s = scar.arena.side(DowWorld.playerFaction(p)); if (s != null) defeat(scar, s, ""); scar.over = true; }
        }
        if (scar == null) return;
        Census.Rec r = Census.get(e.getUuid());
        Arena.Side lost = r == null ? null : scar.arena.side(r.faction);
        Entity by = src.getAttacker();
        int f = by instanceof ServerPlayerEntity p ? DowWorld.playerFaction(p) : by != null && Census.get(by.getUuid()) != null ? Census.get(by.getUuid()).faction : -1;
        Arena.Side win = scar.arena.side(f);
        boolean building = r != null && r.kind == Census.Kind.BUILDING;
        if (lost != null && !building) lost.lost++;
        if (lost != null && building && r.built) lost.fell++;
        if (win != null && r != null) { if (building) win.razed++; else win.killed++; }
    }

    /** Two buildings can't stand in each other. */
    public static boolean crowded(ServerWorld w, BlockPos at, double size) {
        for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(40, 30, 40), s -> s.isAlive() && !s.isWall())) {
            double gap = (size + s.footprint()) / 2 * 0.85;
            if (Math.abs(s.getX() - at.getX() - 0.5) < gap && Math.abs(s.getZ() - at.getZ() - 0.5) < gap) return true;
        }
        return false;
    }

    // ---- army limits

    public static int squadsUsed(int faction) {
        Set<String> s = new HashSet<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && r.faction == faction && r.owner != null) s.add(r.squad > 0 ? r.owner + ":" + r.squad : r.id.toString());
        return s.size() + gg.dowcraft.apoc.kit.Hold.aboard(faction) + Training.waiting(faction, false);
    }

    public static int vehiclesUsed(int faction) {
        int n = 0;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.VEHICLE && r.faction == faction && r.owner != null) n++;
        return n + Training.waiting(faction, true);
    }

    private static final Map<Integer, int[]> raceCaps = new HashMap<>();

    /** {squads at the start, vehicles at the start, most squads, most vehicles} from UA's race file. */
    private static int[] raceCap(int faction) {
        return raceCaps.computeIfAbsent(faction, f -> {
            int[] c = {10, 1, 40, 40};
            byte[] b = UaFiles.read("attrib/racebps/" + Blueprints.race(f) + ".rgd");
            if (b != null) {
                Rgd r = Rgd.parse(b);
                c[0] = (int) r.num(10, "race_squad_cap_table", "base_squad_cap");
                c[1] = (int) r.num(1, "race_squad_cap_table", "base_support_cap");
                c[2] = (int) r.num(40, "race_squad_cap_table", "max_squad_cap");
                c[3] = (int) r.num(40, "race_squad_cap_table", "max_support_cap");
            }
            return c;
        });
    }

    public static void setCap(int faction, boolean vehicles, int n) {
        fixedCaps.computeIfAbsent(faction, k -> new int[]{-1, -1})[vehicles ? 1 : 0] = n;
    }

    /** UA raises the limit with research. Without UA's tech tree each tier gives +5 squads and +3 vehicles instead. Each vehicle building is +2 vehicles. */
    public static int squadCap(int faction, boolean vehicles) {
        // Orks have no squad cap in UA: how many there are is what counts
        if (gg.dowcraft.apoc.tech.Stock.orks(gg.dowcraft.apoc.tech.Stock.race(faction))) return 999;
        int[] c = raceCap(faction), fix = fixedCaps.get(faction);
        int tier = 1;
        if (server != null) for (DowState.Choice x : DowWorld.state(server).choices.values()) if (x.faction == faction) tier = Math.max(tier, x.tier);
        double n = Tech.on() ? vehicles ? c[1] : c[0] : vehicles ? c[1] + (tier - 1) * 3 : c[0] + (tier - 1) * 5;
        // buildings add to the caps by themselves, as their UA files say (Tech.standing)
        if (fix != null && fix[vehicles ? 1 : 0] >= 0) n = fix[vehicles ? 1 : 0];
        double most = Mods.get(faction, vehicles ? "max_support_cap_player_modifier" : "max_squad_cap_player_modifier", c[vehicles ? 3 : 2]);
        n = Mods.get(faction, vehicles ? "support_cap_player_modifier" : "squad_cap_player_modifier", n);
        // the players' own slider, or the one for everybody else
        double k = settings().get(server != null && DowWorld.state(server).choices.values().stream().anyMatch(x -> x.faction == faction) ? WorldOption.MY_CAP : WorldOption.FOE_CAP);
        return (int) Math.max(1, Math.round(Math.min(n, most) * k));
    }

    private static boolean makesVehicles(String ebp) {
        for (Sheets.PartRow p : Sheets.PARTS) if (Blueprints.base(p.ebps()).equals(ebp)) for (String t : p.trains()) if (DowData.vehicleRow(t) != null) return true;
        return false;
    }

    // ---- what an army may use

    public static boolean allowed(int faction, String kind, String name) {
        return !Mods.banned(faction, kind + ":" + Blueprints.base(name));
    }

    /** Units that left a race for good: the Grey Knights fight for the Inquisition. */
    public static boolean gone(String ebps) { return ebps.contains("/space_marines/") && Blueprints.base(ebps).contains("grey_knight"); }

    public static boolean allowedUnit(int faction, String ebps) {
        if (gone(ebps)) return false;
        String ebp = Blueprints.base(ebps);
        List<String> l = Blueprints.squadsOf(ebp);
        if (l.isEmpty()) return !Mods.banned(faction, "squad:" + ebp);
        if (Mods.banned(faction, "squad:" + Blueprints.squadOf(ebp))) return false;
        int no = 0;
        for (String s : l) if (Mods.banned(faction, "squad:" + s)) no++;
        return no * 2 < l.size() || no == 0;
    }

    public static boolean allowedGrenades(int faction) {
        for (String s : Mods.bans(faction)) if (s.startsWith("ability:") && s.contains("grenade")) return false;
        return true;
    }

    /** Null if it's fine, else why not. */
    public static String refuse(ServerPlayerEntity p, Sheets.PartRow building, int action, int arg) {
        int f = DowWorld.playerFaction(p);
        if (f < 0) return null;
        if (action == 1 && arg >= 0 && arg < Sheets.PARTS.size() && !allowed(f, "building", Sheets.PARTS.get(arg).ebps())) return "The match rules don't allow this building.";
        if (action == 1 && arg >= 0 && arg < Sheets.PARTS.size()) { String no = Limits.building(p.getUuid(), f, Sheets.PARTS.get(arg)); if (no != null) return no; }
        if (action == 6) {
            DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
            if (c != null && !allowedTier(f, c.tier + 1)) return "The match rules don't allow tier " + c.tier + ".";
        }
        if (action == 13 && !allowedGrenades(f)) return "The match rules don't allow grenades.";
        if (action != 2 || building == null || arg < 0 || arg >= building.trains().size()) return null;
        String t = building.trains().get(arg);
        Sheets.RoleRow r = DowData.roleRow(t);
        Sheets.VehicleRow v = DowData.vehicleRow(t);
        if (r != null && gone(r.ebps())) return "The Grey Knights fight for the Inquisition.";
        if (r != null && !allowedUnit(f, r.ebps()) || v != null && !allowedUnit(f, v.ebps())) return "The match rules don't allow this unit.";
        String other = r == null && v == null ? null : Limits.refuse(p.getUuid(), f, r != null ? r.ebps() : v.ebps(), Tech.of(p.getUuid()));
        if (other != null) return other;
        if (settings().on(WorldOption.ARMY_CAP) && (r != null || v != null)) {
            boolean veh = r == null;
            int used = veh ? vehiclesUsed(f) : squadsUsed(f), cap = squadCap(f, veh);
            if (used >= cap) return (veh ? "Vehicle" : "Squad") + " limit reached (" + used + " of " + cap + ")." + (veh ? " Vehicle buildings and research raise it." : " Research raises it.");
        }
        return r == null && v == null ? null : gg.dowcraft.apoc.tech.Stock.refuse(p, r != null ? r.ebps() : v.ebps(), r != null ? Math.max(1, r.squadStart()) : 1);
    }

    private static final Map<String, Set<String>> tierAddons = new HashMap<>();

    /** Tier rules in UA switch off Headquarters add-ons. The mod's tiers use the same names on screen, so we match on those. */
    public static boolean allowedTier(int faction, int tier) {
        Sheets.TierRow row = DowData.tierRow(Sheets.FACTIONS.get(faction).id(), tier);
        if (row == null) return true;
        String item = gg.dowcraft.apoc.files.UaUnits.tierItem.get(Sheets.FACTIONS.get(faction).id() + tier);
        if (item != null) {
            for (String b : Mods.bans(faction)) if (b.equals("addon:slow_tier_" + tier) || b.substring(b.indexOf(':') + 1).equalsIgnoreCase(item)) return false;
            return true;
        }
        Set<String> names = tierAddons.computeIfAbsent(row.id(), k -> {
            Set<String> out = new HashSet<>();
            for (String f : UaFiles.list("attrib/addons")) {
                if (!f.endsWith(".rgd")) continue;
                try {
                    if (row.nameRef().equals(Rgd.parse(UaFiles.read(f)).str("ui_info", "screen_name_id"))) out.add(Blueprints.base(f));
                } catch (RuntimeException ignored) {}
            }
            return out;
        });
        for (String b : Mods.bans(faction)) {
            if (b.startsWith("addon:") && names.contains(b.substring(6))) return false;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("tier_?(\\d)|_t(\\d)$").matcher(b);
            // UA counts its tiers from I, which is the mod's second; our own rules already count like the mod
            if (m.find() && Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2)) + (b.contains("slow_tier") ? 0 : 1) == tier) return false;
        }
        return true;
    }

    // ---- prices and times

    public static double incomeMul(int faction, boolean power) {
        return Mods.mul(faction, power ? "income_power_player_modifier" : "income_requisition_player_modifier") * settings().eff(WorldOption.INCOME);
    }

    public static double timeMul(int faction, String ebps, String builder) {
        double[] x = line(faction, "cost_time_modifier", Blueprints.base(ebps));
        // seconds that are added, as a share of the time it takes
        double t = x[0] + x[1] / Math.max(1, Training.seconds(ebps));
        double s = builder == null ? 1 : mul(faction, "production_speed_modifier", Blueprints.base(builder), null);
        // UA's speed rules set both; the scripts mean one change, not two
        double q = builder == null ? 1 : Mods.mul(faction, "recruit_time_player_modifier");
        return q * (s <= 0 ? t : Math.abs(t - 1) > 1e-6 ? t : 1 / s);
    }

    public static VehicleEntity vehicle(Entity e) { return e instanceof VehicleEntity v ? v : null; }
}
