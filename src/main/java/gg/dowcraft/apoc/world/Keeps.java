package gg.dowcraft.apoc.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.Twins;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Gear;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.loot.LootPool;
import net.minecraft.loot.condition.RandomChanceLootCondition;
import net.minecraft.loot.entry.ItemEntry;
import net.minecraft.loot.function.SetCountLootFunction;
import net.minecraft.loot.provider.number.UniformLootNumberProvider;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/**
 * The hard places: Nether fortresses and bastions with daemons and turrets that fight beside the mobs there, the C'tan who walks the End,
 * and what Chaos and the Daemons gain from the Nether. They belong to a side of their own, so nobody has them for free.
 */
public final class Keeps {
    /** Whoever carries this stays at his post, however far the players are. */
    public static final String GUARD = "apoc_guard", LORD = "apoc_lord";
    private static final Random rnd = new Random();
    private static final Set<String> seen = new HashSet<>();
    private static final Map<Integer, List<Integer>> gifts = new HashMap<>();
    private static final Map<Integer, Integer> given = new HashMap<>();
    private static final Map<Integer, Long> quests = new HashMap<>();
    private static final Map<String, Long> lordDown = new HashMap<>();

    private Keeps() {}

    public static void clear() { seen.clear(); gifts.clear(); given.clear(); quests.clear(); lordDown.clear(); }

    /** A side no army plays, for troops that belong to nobody: the race's second army, or its first if the second is in the field. */
    static int side(String race) {
        int first = DowData.faction(race) == null ? Outer.chaos() : DowData.faction(race).row().index(), other = first + Twins.races();
        DowState st = DowWorld.state(Match.server());
        return st.bases.stream().noneMatch(b -> b.faction == other) && st.choices.values().stream().noneMatch(c -> c.faction == other) ? other : first;
    }

    public static boolean wild(LivingEntity e) { return e.getCommandTags().contains("apoc_daemon"); }

    static WarriorEntity spawn(ServerWorld w, int side, Sheets.RoleRow r, BlockPos at, String... tags) {
        WarriorEntity e = r == null ? null : DowCraft.WARRIOR.create(w);
        if (e == null) return null;
        e.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextInt(360), 0);
        e.setup(side, 0, DowData.localSlot(r), null);
        e.setHome(at);
        e.setPersistent();
        for (String t : tags) e.addCommandTag(t);
        if (w.getRegistryKey() == World.NETHER) e.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, -1, 0, false, false));
        w.spawnEntity(e);
        return e;
    }

    public static void tick(MinecraftServer s, DowState st, MatchSettings set, long t) {
        ServerWorld n = s.getWorld(World.NETHER), e = s.getWorld(World.END);
        if (n != null && set.on(WorldOption.NETHER_KEEPS) && t / 20 % 2 == 0) for (ServerPlayerEntity p : n.getPlayers()) look(n, p, Set.of("fortress", "bastion_remnant"), st);
        if (e != null && t / 20 % 2 == 1) for (ServerPlayerEntity p : e.getPlayers()) look(e, p, Set.of("end_city"), st);
        if (e != null && set.on(WorldOption.END_LORD)) lord(e);
        if (t / 20 % 10 == 3) gifts(st, set);
        if (e != null && t / 20 % 15 == 8 && Outer.crowned(set)) quests(e, st, set);
    }

    // ---- strongholds

    private static void look(ServerWorld w, ServerPlayerEntity p, Set<String> which, DowState st) {
        if (DowWorld.playerFaction(p) < 0) return;
        var reg = w.getRegistryManager().get(RegistryKeys.STRUCTURE);
        int cx = p.getBlockX() >> 4, cz = p.getBlockZ() >> 4;
        for (int x = cx - 8; x <= cx + 8; x++) for (int z = cz - 8; z <= cz + 8; z++) {
            String key = w.getRegistryKey().getValue().getPath() + x + "," + z;
            if (seen.contains(key)) continue;
            var c = w.getChunkManager().getWorldChunk(x, z);
            if (c == null) continue;
            for (var e : c.getStructureStarts().entrySet()) {
                Identifier id = reg.getId(e.getKey());
                if (id == null || !which.contains(id.getPath()) || !e.getValue().hasChildren()) continue;
                if (man(w, e.getValue(), id.getPath(), st)) seen.add(key);
                return;
            }
        }
    }

    /** Somewhere to stand inside this box, with this much room around, or null. */
    private static BlockPos stand(ServerWorld w, BlockBox b, int room) {
        for (int i = 0; i < 24; i++) {
            int x = b.getMinX() + rnd.nextInt(b.getBlockCountX()), z = b.getMinZ() + rnd.nextInt(b.getBlockCountZ());
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            for (int y = b.getMinY(); y <= b.getMaxY(); y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (!w.getBlockState(p.down()).isSolidBlock(w, p.down())) continue;
                boolean free = true;
                for (int q = -room; q <= room && free; q++) for (int r = -room; r <= room && free; r++) for (int h = 0; h < 3; h++) if (!w.isAir(p.add(q, h, r))) free = false;
                if (free) return p;
            }
        }
        return null;
    }

    private static boolean man(ServerWorld w, StructureStart start, String kind, DowState st) {
        List<BlockBox> rooms = new ArrayList<>();
        for (var piece : start.getChildren()) { BlockBox b = piece.getBoundingBox(); if (w.isChunkLoaded(b.getCenter().getX() >> 4, b.getCenter().getZ() >> 4)) rooms.add(b); }
        // wait until most of it is there
        if (rooms.size() < start.getChildren().size() * 0.6) return false;
        BlockPos altar = null;
        if (Match.settings().on(WorldOption.OUTER_POINTS) && Match.settings().on(WorldOption.RARE_RELICS)) {
            for (int i = 0; altar == null && i < 60; i++) altar = stand(w, rooms.get(rnd.nextInt(rooms.size())), i < 30 ? 2 : 1);
            if (altar != null) Outer.add(w, 2, altar);
        }
        if (kind.equals("end_city")) return true;
        int side = side("daemons");
        List<Sheets.RoleRow> men = new ArrayList<>();
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals("daemons") && r.tier().matches("line|elite") && Scale.health(r.ebps()) < 120) men.add(r);
        if (men.isEmpty()) for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals("chaos.chaos_horror")) men.add(r);
        int guns = 0, foot = 0;
        for (int i = 0; i < 80 && guns < 3; i++) {
            BlockPos at = stand(w, rooms.get(rnd.nextInt(rooms.size())), 2);
            if (at == null || altar != null && at.isWithinDistance(altar, 9) || !w.getEntitiesByClass(StructureEntity.class, new Box(at).expand(14), x -> true).isEmpty()) continue;
            if (turret(w, side, at)) guns++;
        }
        for (int i = 0; i < 60 && foot < 10; i++) {
            BlockPos at = stand(w, rooms.get(rnd.nextInt(rooms.size())), 1);
            if (at != null && spawn(w, side, men.get(rnd.nextInt(men.size())), at, "apoc_daemon", GUARD) != null) foot++;
        }
        gg.dowcraft.apoc.Apocalypse.LOG.info("{} manned at {}: {} daemons, {} turrets, relic {}", kind, start.getBoundingBox().getCenter().toShortString(), foot, guns, altar);
        for (ServerPlayerEntity p : w.getPlayers()) if (p.getBlockPos().isWithinDistance(start.getBoundingBox().getCenter(), 160)) Hud.title(p, "Daemon stronghold", altar == null ? "Daemons and Nether beasts guard it together" : "They guard a relic", net.minecraft.util.Formatting.DARK_RED);
        return true;
    }

    private static boolean turret(ServerWorld w, int side, BlockPos at) {
        String race = Stock.race(side);
        Sheets.PartRow r = Sheets.PARTS.stream().filter(x -> x.faction().equals(race) && x.kind().equals("turret")).findFirst().orElse(null);
        if (r == null) return false;
        StructureEntity s = DowWorld.spawnStructure(w, side, 0, r.id(), at, rnd.nextInt(4) * 90, 1, null, -900);
        if (s == null) return false;
        s.addCommandTag("apoc_daemon");
        s.addCommandTag(GUARD);
        return true;
    }

    // ---- the C'tan in the End: the Nightbringer on one side of the island, the Deceiver on the other, the dragon above both

    private static final String[] GODS = {"night_bringer", "deceiver"};

    private static void lord(ServerWorld w) {
        if (w.getPlayers(p -> !p.isSpectator() && DowWorld.playerFaction(p) >= 0 && Math.hypot(p.getX(), p.getZ()) < 180).isEmpty() || w.getTime() % 100 >= 20) return;
        long day = w.getServer().getOverworld().getTimeOfDay() / 24000;
        List<String> fresh = new ArrayList<>();
        for (int i = 0; i < GODS.length; i++) {
            String tag = LORD + "_" + GODS[i];
            if (!w.isChunkLoaded(i == 0 ? 3 : -4, 0) || lordDown.containsKey(GODS[i]) && day < lordDown.get(GODS[i]) + 10) continue;
            boolean here = false;
            for (var e : w.iterateEntities()) if (e.getCommandTags().contains(tag)) here = true;
            for (Census.Rec r : Census.all()) if (r.live != null && r.live.getCommandTags().contains(tag)) here = true;
            if (here) continue;
            Sheets.RoleRow who = null;
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals("necrons") && Blueprints.base(r.ebps()).replace("_", "").contains(GODS[i].replace("_", ""))) who = r;
            if (who == null) continue;
            int side = i == 0 ? 1 : -1;
            BlockPos at = DowWorld.surface(w, side * 54, side * 6);
            if (at.getY() < 20) at = DowWorld.surface(w, side * 30, side * 6);
            WarriorEntity e = spawn(w, side("necrons"), who, at, "apoc_daemon", GUARD, LORD, tag);
            if (e == null) continue;
            e.makeBoss(DowData.faction("necrons").role(DowData.localSlot(who)).name(), 1500, 1.4f);
            fresh.add(e.bossName());
        }
        if (!fresh.isEmpty()) for (ServerPlayerEntity p : w.getPlayers()) Hud.title(p, String.join(" and ", fresh), "The dragon does not guard the End alone", net.minecraft.util.Formatting.DARK_PURPLE);
    }

    /** A C'tan is down: he comes back after ten days. */
    public static void fell(WarriorEntity e) { for (String g : GODS) if (e.getCommandTags().contains(LORD + "_" + g)) lordDown.put(g, e.getServer().getOverworld().getTimeOfDay() / 24000); }

    /** The dragon and the C'tan leave each other alone. */
    public static boolean truce(net.minecraft.entity.Entity hit, net.minecraft.entity.damage.DamageSource d) {
        return hit.getCommandTags().contains(LORD) && (d.getAttacker() instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity || d.getSource() instanceof net.minecraft.entity.AreaEffectCloudEntity c && c.getOwner() instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity)
            || hit instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity && d.getAttacker() != null && d.getAttacker().getCommandTags().contains(LORD);
    }

    // ---- what Chaos and the Daemons draw from the Nether

    public static boolean warpborn(int f) { return f >= 0 && Stock.race(f).matches("chaos|daemons"); }

    /** Buildings and points they hold in the Nether, up to ten. */
    public static int roots(int f) {
        int n = 0;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.faction == f && r.hell && r.built) n++;
        return Math.min(10, n + Outer.held(f));
    }

    private static void gifts(DowState st, MatchSettings set) {
        Set<Integer> who = new HashSet<>();
        st.choices.values().forEach(c -> who.add(c.faction));
        st.bases.forEach(b -> { if (!b.defeated) who.add(b.faction); });
        for (int f : who) {
            int n = warpborn(f) && set.on(WorldOption.NETHER_GIFT) ? roots(f) : 0;
            if (n == given.getOrDefault(f, 0)) continue;
            given.put(f, n);
            gifts.getOrDefault(f, List.of()).forEach(Mods::remove);
            List<Integer> l = new ArrayList<>();
            if (n > 0) {
                for (String m : new String[] {"cost_requisition_modifier", "cost_power_modifier"}) l.add(Mods.apply(f, m, Mods.MULTIPLY, false, 1 - 0.02 * n, ""));
                for (String m : new String[] {"income_requisition_player_modifier", "income_power_player_modifier"}) l.add(Mods.apply(f, m, Mods.MULTIPLY, false, 1 + 0.03 * n, ""));
                l.add(Mods.apply(f, "health_maximum_modifier", Mods.MULTIPLY, false, 1 + 0.01 * n, ""));
            }
            gifts.put(f, l);
            for (ServerPlayerEntity p : Match.server().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(p) == f) p.sendMessage(net.minecraft.text.Text.literal("The warp favours you, " + n + " of 10: everything " + 2 * n + "% cheaper, income " + 3 * n + "% higher, troops " + n + "% tougher.").formatted(net.minecraft.util.Formatting.LIGHT_PURPLE), false);
        }
    }

    /** Rules that start over wipe every modifier, so give them again. */
    public static void again() { given.clear(); }

    /** Their first Headquarters tears a way to the Nether open beside it. */
    public static void rift(ServerPlayerEntity p, BlockPos hq) {
        ServerWorld w = p.getServerWorld();
        if (w.getRegistryKey() != World.OVERWORLD || !warpborn(DowWorld.playerFaction(p)) || !Match.settings().on(WorldOption.NETHER_GIFT) || !seen.add("rift" + p.getUuid())) return;
        BlockPos best = null;
        int least = 99;
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            BlockPos at = DowWorld.surface(w, hq.getX() + (int) (Math.cos(a) * 30), hq.getZ() + (int) (Math.sin(a) * 30));
            int d = Math.abs(at.getY() - hq.getY()) + (w.getFluidState(at.down()).isEmpty() ? 0 : 50);
            if (d < least) { least = d; best = at; }
        }
        Outer.raise(w, best);
        Hud.cue(w.getServer(), "The warp opens", "A gate to the Nether stands by your Headquarters: x " + best.getX() + ", z " + best.getZ() + ". What you build and hold there makes your army cheaper, richer and tougher.", "warning");
    }

    // ---- computer armies reach for the End

    /** An army ready for its last tier needs a critical point, like you do. It sends an expedition. */
    private static void quests(ServerWorld w, DowState st, MatchSettings set) {
        long now = w.getServer().getOverworld().getTime();
        Set<Integer> armies = new HashSet<>();
        st.bases.forEach(b -> { if (!b.defeated && Commander.leads(b.faction)) armies.add(b.faction); });
        quests.keySet().retainAll(armies);
        for (int f : armies) {
            if (Commander.tier(f) < 5 || Outer.holds(f, 1)) { quests.remove(f); continue; }
            int look = st.bases.stream().filter(b -> b.faction == f).findFirst().map(b -> b.army).orElse(0);
            Long due = quests.get(f);
            if (due == null) {
                quests.put(f, now + (long) (12 * 1200 * Math.max(1, set.eff(WorldOption.SLOW_RESEARCH))));
                Hud.cue(w.getServer(), DowWorld.armyLabel(f, look) + " marches for the End", "They want a critical point there, to reach tier 5. They arrive in about " + Math.round(12 * Math.max(1, set.eff(WorldOption.SLOW_RESEARCH))) + " minutes.", "warning");
                continue;
            }
            if (now < due) continue;
            DowState.Point goal = null;
            for (DowState.Point p : Outer.points()) {
                if (p.type != 1 || p.owner >= 0 && (Commander.allies(f, p.owner))) continue;
                if (goal == null || (p.owner < 0 ? 0 : 1) < (goal.owner < 0 ? 0 : 1)) goal = p;
            }
            if (goal == null) continue;
            DowState.Point g = goal;
            boolean watched = g.pos.getY() > -2000 && w.isChunkLoaded(g.pos) && !w.getPlayers(p -> p.squaredDistanceTo(g.pos.toCenterPos()) < 150 * 150).isEmpty();
            quests.put(f, now + 3600);
            if (watched) {
                // somebody is there to see it, so they have to fight for it
                Sheets.RoleRow r = Commander.footman(f);
                for (int i = 0; r != null && i < 8; i++) {
                    BlockPos at = DowWorld.surface(w, g.pos.getX() + 22 + i % 4 * 2, g.pos.getZ() - 4 + i / 4 * 2);
                    if (at.getY() < 20) at = g.pos.add(3 - i % 4 * 2, 0, 5);
                    WarriorEntity e = spawn(w, f, r, at, GUARD);
                    if (e != null) { e.setHome(g.pos); e.setObjective(g.pos); }
                }
            } else if (g.owner < 0) {
                g.owner = f;
                g.ownerArmy = look;
                g.progress = 0;
                if (g.pos.getY() > -2000 && w.isChunkLoaded(g.pos)) DowWorldCalls.updateFlag(w, g);
                Hud.cue(w.getServer(), DowWorld.armyLabel(f, look) + " holds a critical point", "Take it from them in the End, x " + g.pos.getX() + ", z " + g.pos.getZ() + ", and they can't reach tier 5.", "warning");
            }
        }
    }

    // ---- what lies in the chests

    private static LootPool.Builder pool(float chance, Item what, int lo, int hi) {
        return LootPool.builder().conditionally(RandomChanceLootCondition.builder(chance)).with(ItemEntry.builder(what).apply(SetCountLootFunction.builder(UniformLootNumberProvider.create(lo, hi))));
    }

    public static void register() {
        LootTableEvents.MODIFY.register((key, table, from, reg) -> {
            String id = key.getValue().getPath();
            if (!from.isBuiltin() || !id.startsWith("chests/")) return;
            // how rich the place is: Nether and End strongholds, then rare buildings
            int rich = id.matches("chests/(nether_bridge|bastion_.*|end_city_treasure|ancient_city)") ? 3 : id.matches("chests/(woodland_mansion|desert_pyramid|jungle_temple|pillager_outpost|igloo_chest|shipwreck_treasure|stronghold_.*)") ? 1 : 0;
            if (rich == 0) return;
            boolean hoard = id.equals("chests/bastion_treasure") || id.equals("chests/end_city_treasure");
            table.pool(pool(rich == 3 ? 0.8f : 0.5f, DowCraft.REQUISITION, 6 * rich, 16 * rich));
            table.pool(pool(rich == 3 ? 0.7f : 0.35f, DowCraft.POWER, 4 * rich, 10 * rich));
            table.pool(pool(hoard ? 0.9f : rich == 3 ? 0.35f : 0.12f, DowCraft.RELIC, 1, hoard ? 3 : 1));
            table.pool(pool(hoard ? 0.5f : rich == 3 ? 0.12f : 0.02f, Gear.HONOUR, 1, 1));
            if (hoard) table.pool(pool(0.5f, Items.NETHERITE_SCRAP, 1, 3));
        });
    }

    // ---- saving

    static JsonObject write() {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        seen.forEach(a::add);
        o.add("seen", a);
        JsonObject gods = new JsonObject();
        lordDown.forEach(gods::addProperty);
        o.add("gods", gods);
        JsonObject q = new JsonObject();
        quests.forEach((f, t) -> q.addProperty("" + f, t));
        o.add("quests", q);
        return o;
    }

    static void load(JsonObject o) {
        clear();
        if (o == null) return;
        for (JsonElement e : o.getAsJsonArray("seen")) seen.add(e.getAsString());
        if (o.has("gods")) for (var e : o.getAsJsonObject("gods").entrySet()) lordDown.put(e.getKey(), e.getValue().getAsLong());
        for (var e : o.getAsJsonObject("quests").entrySet()) quests.put(Integer.parseInt(e.getKey()), e.getValue().getAsLong());
    }
}
