package gg.dowcraft.apoc.ai;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.plan.Houses;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Gear;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import io.github.zoyluo.aibot.entity.AIPlayerEntity;
import io.github.zoyluo.aibot.goal.Goal;
import io.github.zoyluo.aibot.goal.GoalExecutor;
import io.github.zoyluo.aibot.manager.AIPlayerManager;
import io.github.zoyluo.aibot.task.MoveTask;
import io.github.zoyluo.aibot.task.TaskManager;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;

/**
 * Enemy commanders in the flesh. Near you, a commander is a real player with AIBot's skills (MIT, by zoyluo): he chops, mines, crafts, cooks, walls in
 * his Headquarters block by block and shoots back. What he brings home feeds his army. His army itself stays with the Commander.
 */
public final class Avatar {
    private static final class Body { int held; Vec3d was; AIPlayerEntity bot; int f, step, wall, idle; BlockPos home; LivingEntity foe; long shot, moved; String name; boolean walling, dead; gg.dowcraft.entity.StructureEntity site; int raised = -999, stuck, lack; long cast; String used = ""; final Map<String, Long> ready = new HashMap<>(); }

    private static final Map<UUID, Body> bodies = new HashMap<>();
    /** Until when a fallen commander stays away, by army. */
    private static final Map<Integer, Integer> down = new HashMap<>();
    private static final Random rnd = new Random();
    private static JsonObject lore;
    private static final io.github.zoyluo.aibot.runtime.TaskOrigin ORIGIN = io.github.zoyluo.aibot.runtime.TaskOrigin.of(io.github.zoyluo.aibot.runtime.TaskOrigin.Kind.JOB, "commander");

    private Avatar() {}

    public static void clear() { bodies.clear(); down.clear(); }

    /** The army a walking commander belongs to, -1 for everybody else. */
    public static int side(UUID id) { Body b = bodies.get(id); return b == null ? -1 : b.f; }
    public static boolean is(ServerPlayerEntity p) { return p instanceof AIPlayerEntity; }

    public static void register() { net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((e, d) -> { if (e instanceof ServerPlayerEntity p) died(p, d); }); }

    /** Faction, colours and slot of the commander somebody walks as; null for real players. */
    public static int[] cast(ServerPlayerEntity p) {
        Body b = bodies.get(p.getUuid());
        Commander.Army a = b == null ? null : army(b.f);
        if (a == null) return null;
        String lead = gg.dowcraft.apoc.files.Starters.leader(Commander.race(a), Commander.race(a).equals("daemons") ? "khorne" : Commander.race(a).equals("chaos") ? "undivided" : "");
        var f = gg.dowcraft.DowData.factions().get(b.f);
        for (int i = 0; i < f.roles().size(); i++) if (f.roles().get(i).row().id().replaceFirst("^[^.]*", "").equals(lead.replaceFirst("^[^.]*", ""))) return new int[] {b.f, a.look, i};
        return null;
    }

    static JsonObject lore(String race) {
        if (lore == null) try (var in = Avatar.class.getResourceAsStream("/apoc_lore.json")) { lore = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class); } catch (Exception e) { Apocalypse.LOG.warn("Lore: {}", e.toString()); lore = new JsonObject(); }
        JsonObject o = lore.has(race) ? lore.getAsJsonObject(race) : null, mine = Persona.of(race);
        if (o == null || mine == null) return o;
        o = o.deepCopy();
        for (String k : new String[] {"how", "voice"}) if (!Persona.text(mine, k).isEmpty()) o.addProperty(k, Persona.text(mine, k));
        return o;
    }

    /** Every army has one commander with one name for the whole match. */
    static String name(Commander.Army a) {
        JsonObject o = lore(Commander.race(a));
        if (o == null) return "Commander";
        String own = Persona.text(Persona.of(Commander.race(a)), "name");
        if (!own.isEmpty()) return own;
        var l = o.getAsJsonArray("names");
        return l.get(Math.floorMod(a.seed + a.look, l.size())).getAsString();
    }
    static String title(Commander.Army a) { JsonObject o = lore(Commander.race(a)); return (o == null ? "" : o.get("title").getAsString() + " ") + name(a); }
    /** As a player's name: letters only, 16 at most. */
    private static String handle(Commander.Army a) { String n = name(a).split(" (of|the) ")[0].replaceAll("[^A-Za-z]", ""); return n.length() > 16 ? n.substring(0, 16) : n; }

    private static ServerPlayerEntity human(ServerWorld w, BlockPos at, double far) {
        ServerPlayerEntity best = null;
        double d = far * far;
        for (ServerPlayerEntity p : w.getPlayers()) if (!is(p) && !p.isSpectator() && p.squaredDistanceTo(at.getX(), p.getY(), at.getZ()) < d) { d = p.squaredDistanceTo(at.getX(), p.getY(), at.getZ()); best = p; }
        return best;
    }

    /** Once a second: who comes, who goes, and what each of them does next. */
    public static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        int how = (int) Match.settings().get(WorldOption.COMMANDERS), most = !Commander.on(st) || how == 1 ? 0 : how == 0 ? 8 : (int) Match.settings().get(WorldOption.BODIES);
        for (AIPlayerEntity b : new ArrayList<>(AIPlayerManager.INSTANCE.all())) if (!bodies.containsKey(b.getUuid()) && !Boolean.getBoolean("apoc.loosebots")) AIPlayerManager.INSTANCE.despawn(s, b.getGameProfile().getName());
        for (Body b : new ArrayList<>(bodies.values())) {
            Commander.Army a = army(b.f);
            if (a == null || most == 0 || b.dead || b.bot.isRemoved() || !b.bot.isAlive() || Math.hypot(b.bot.getX() - b.home.getX(), b.bot.getZ() - b.home.getZ()) > 200 && human(w, b.bot.getBlockPos(), 60) == null || human(w, b.home, 330) == null) { leave(s, b); continue; }
            try { live(w, st, a, b); } catch (RuntimeException e) { Apocalypse.LOG.warn("{} stumbled: {}", b.name, e.toString()); leave(s, b); down.put(b.f, Commander.clock() + 120); }
        }
        if (bodies.size() >= most || s.getTicks() % 100 >= 20) return;
        // the commander closest to a person steps out first
        record Seat(Commander.Army a, BlockPos at, double d) {}
        List<Seat> l = new ArrayList<>();
        for (Commander.Army a : Commander.armies()) {
            if (down.getOrDefault(a.f, 0) > Commander.clock() || bodies.values().stream().anyMatch(b -> b.f == a.f)) continue;
            for (int i = 0; i < st.bases.size(); i++) {
                DowState.Base b = st.bases.get(i);
                if (b.faction != a.f || b.defeated || b.pos.getY() < -2000 || gg.dowcraft.apoc.world.Outer.nether(i) || !w.isChunkLoaded(b.pos) || !w.shouldTickEntity(b.pos)) continue;
                ServerPlayerEntity p = human(w, b.pos, 230);
                if (p != null) l.add(new Seat(a, b.pos, Math.sqrt(p.squaredDistanceTo(b.pos.toCenterPos()))));
            }
        }
        l.stream().min(Comparator.comparingDouble(Seat::d)).ifPresent(x -> come(s, w, x.a(), x.at()));
    }

    private static Commander.Army army(int f) { for (Commander.Army a : Commander.armies()) if (a.f == f) return a; return null; }

    private static void come(MinecraftServer s, ServerWorld w, Commander.Army a, BlockPos home) {
        String n = handle(a);
        BlockPos at = DowWorld.surface(w, home.getX() + 9, home.getZ() + 9);
        AIPlayerEntity bot;
        quiet = true;
        try { bot = AIPlayerManager.INSTANCE.spawn(s, n, w, Vec3d.ofBottomCenter(at), 0, 0, GameMode.SURVIVAL).orElse(null); } finally { quiet = false; }
        if (bot == null) return;
        Body b = new Body();
        b.bot = bot; b.f = a.f; b.home = home; b.name = n;
        bodies.put(bot.getUuid(), b);
        // a commander is as tough as UA's commander of that race
        double hp = 100;
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(Commander.race(a)) && r.tier().equals("commander")) hp = Math.max(hp, Scale.health(r.ebps()));
        var h = bot.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (h != null) h.setBaseValue(Math.min(1024, hp * (1 + 0.15 * (a.tier - 1))));
        bot.setHealth(bot.getMaxHealth());
        int colour = java.awt.Color.HSBtoRGB((a.f * 0.137f + a.look * 0.31f) % 1, 0.75f, 0.6f) & 0xffffff;
        Item[] suit = {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS};
        EquipmentSlot[] slot = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) { ItemStack x = new ItemStack(suit[i]); x.set(DataComponentTypes.DYED_COLOR, new DyedColorComponent(colour, false)); bot.equipStack(slot[i], x); }
        Apocalypse.LOG.info("{} walks at {}", title(a), at);
        for (ServerPlayerEntity p : w.getPlayers()) if (!is(p) && p.getBlockPos().isWithinDistance(home, 260)) p.sendMessage(net.minecraft.text.Text.literal(title(a) + " leads the " + DowWorld.armyLabel(a.f, a.look) + " here.").formatted(Formatting.GOLD), false);
    }

    /** While a commander steps in or out of the world: nobody needs to read that a player joined or left. */
    public static boolean quiet;

    private static void leave(MinecraftServer s, Body b) {
        bodies.remove(b.bot.getUuid());
        quiet = true;
        try { AIPlayerManager.INSTANCE.despawn(s, b.name); } finally { quiet = false; }
    }

    /** Somebody killed a commander: his army does without him for a while, and the victor gets an Honour. */
    public static void died(ServerPlayerEntity dead, net.minecraft.entity.damage.DamageSource src) {
        Body b = bodies.get(dead.getUuid());
        if (b == null || b.dead) return;
        b.dead = true;
        Commander.Army a = army(b.f);
        down.put(b.f, Commander.clock() + 360);
        if (a == null) return;
        a.hurt = Commander.clock();
        ServerPlayerEntity p = src.getAttacker() instanceof ServerPlayerEntity q ? q : null;
        if (p == null && src.getAttacker() != null) { Census.Rec r = Census.get(src.getAttacker().getUuid()); if (r != null && r.owner != null) p = dead.getServer().getPlayerManager().getPlayer(r.owner); }
        if (p != null && !is(p)) { Gear.honour(p, 1); Hud.title(p, title(a) + " has fallen", "His army fights on without him for a while. You earn an Honour.", Formatting.GOLD); }
    }

    /** For the tests and /ai. */
    public static List<String> report() {
        List<String> l = new ArrayList<>();
        for (Body b : bodies.values()) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < b.bot.getInventory().size(); i++) { ItemStack x = b.bot.getInventory().getStack(i); if (!x.isEmpty()) s.append(x.getCount()).append(' ').append(x.getName().getString()).append(", "); }
            l.add(b.name + " (" + Sheets.FACTIONS.get(b.f).id() + ") at " + b.bot.getBlockPos().toShortString() + ", health " + Math.round(b.bot.getHealth()) + "/" + Math.round(b.bot.getMaxHealth()) + ", job " + b.step + (b.walling ? ", walls " + b.wall : "") + (b.site != null && b.site.isAlive() && !b.site.built() ? ", raises " + b.site.row().id() + " " + Math.round(b.site.progress() * 100) + "%" : "") + (b.used.isEmpty() ? "" : ", last used " + b.used) + (b.foe == null ? "" : ", fights " + b.foe.getName().getString()) + ". Carries " + s);
        }
        return l;
    }

    // ---- his day

    private static void live(ServerWorld w, DowState st, Commander.Army a, Body b) {
        AIPlayerEntity bot = b.bot;
        bot.getHungerManager().setFoodLevel(Math.max(8, bot.getHungerManager().getFoodLevel()));
        if (fight(w, st, a, b)) return;
        if (bot.getHealth() < bot.getMaxHealth()) bot.heal(Math.max(1, bot.getMaxHealth() / 120));
        // with his men, if they are fighting close by
        if (!"fort".equals(job(a))) for (Commander.Mission m : a.missions) if (m.real && !m.back && !m.lurk && m.kind == Commander.Kind.ATTACK && Math.hypot(m.x - bot.getX(), m.z - bot.getZ()) < 140) {
            if (Math.hypot(m.x - bot.getX(), m.z - bot.getZ()) > 12) walk(b, DowWorld.surface(w, (int) m.x, (int) m.z));
            return;
        }
        if (construct(w, st, a, b)) return;
        if (b.walling) { wall(w, a, b); return; }
        if (GoalExecutor.INSTANCE.hasActivePlan(bot)) { b.idle = 0; return; }
        if (++b.idle < 3) return;
        b.idle = 0;
        // the last job is done or was impossible: what came of it goes to the army, then the next one
        GoalExecutor.INSTANCE.lastResult(bot).ifPresent(r -> { if (String.valueOf(r.status()).equals("COMPLETED")) { if (b.lack == 2) { a.req += 40; a.pow += 130; } else { a.req += 200; a.pow += 20; } } });
        // with a good pickaxe he brings what the next thing in UA's build order is waiting for: iron and coal make Power, stone and wood Requisition
        b.lack = Commander.clock() - a.lacked < 60 ? a.lack : 0;
        Goal next = b.lack > 0 && b.step >= 3 && b.step % 3 != 0 && b.step++ > 0 ? b.lack == 2 ? new Goal.HaveItem(Items.IRON_INGOT, count(bot, Items.IRON_INGOT) + 4) : new Goal.HaveItem(Items.COBBLESTONE, count(bot, Items.COBBLESTONE) + 48) : switch (b.step++ % 8) {
            case 0 -> new Goal.HavePickaxeTier(1);
            case 1 -> new Goal.HavePickaxeTier(2);
            case 2, 5 -> new Goal.HaveItem(Items.COBBLESTONE, 96);
            case 4 -> new Goal.HaveItem(Items.IRON_INGOT, 3 * (1 + b.step / 8));
            case 6 -> new Goal.Food(4);
            case 7 -> new Goal.HavePickaxeTier(3);
            default -> null;
        };
        if (next == null || count(bot, Items.COBBLESTONE) >= ("fort".equals(job(a)) ? 48 : 120)) { b.walling = true; return; }
        GoalExecutor.INSTANCE.submit(bot, next);
    }

    /** Is this army's commander here in person? */
    static boolean at(int f, BlockPos home) { for (Body b : bodies.values()) if (b.f == f && !b.dead && Commander.flat(b.home, home) < 20) return true; return false; }

    /** Raises his army's buildings with his own hands: the one that stands half done, or the next in UA's build order. */
    private static boolean construct(ServerWorld w, DowState st, Commander.Army a, Body b) {
        AIPlayerEntity bot = b.bot;
        if (Commander.clock() < b.raised) return false;
        gg.dowcraft.entity.StructureEntity s = b.site;
        if (s == null || !s.isAlive() || s.built()) {
            s = b.site = w.getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, new net.minecraft.util.math.Box(b.home).expand(60, 40, 60), x -> x.isAlive() && !x.isWall() && x.faction() == a.f && x.owner() == null && !x.built()).stream().min(Comparator.comparingDouble(bot::squaredDistanceTo)).orElse(null);
            b.stuck = 0;
        }
        if (s == null && Commander.clock() - b.raised > 20) {
            b.raised = Commander.clock();
            for (int i = 0; i < st.bases.size(); i++) if (st.bases.get(i).faction == a.f && !st.bases.get(i).defeated && Commander.flat(st.bases.get(i).pos, b.home) < 5) { s = b.site = Commander.raise(w, a, i, st.bases.get(i), b.home, Match.settings()); break; }
            if (s != null) b.stuck = 0;
        }
        if (s == null) return false;
        double d = Math.hypot(s.getX() - bot.getX(), s.getZ() - bot.getZ()) - s.footprint() / 2;
        if (d > 5) {
            // the way is blocked: his workers carry on without him
            if (++b.stuck > 30) { b.raised = Commander.clock() + 120; b.site = null; return false; }
            if (GoalExecutor.INSTANCE.hasActivePlan(bot)) GoalExecutor.INSTANCE.cancelAll(bot);
            double k = (s.footprint() / 2 + 2) / Math.max(1, d + s.footprint() / 2);
            walk(b, DowWorld.surface(w, (int) (s.getX() + (bot.getX() - s.getX()) * k), (int) (s.getZ() + (bot.getZ() - s.getZ()) * k)));
            return true;
        }
        bot.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, s.getPos().add(0, 2, 0));
        bot.swingHand(Hand.MAIN_HAND, true);
        s.build(0.02f);
        w.spawnParticles(ParticleTypes.CRIT, bot.getX() + (s.getX() - bot.getX()) * 0.2, bot.getY() + 1.4, bot.getZ() + (s.getZ() - bot.getZ()) * 0.2, 6, 0.3, 0.3, 0.3, 0.1);
        w.playSound(null, bot.getBlockPos(), SoundEvents.BLOCK_ANVIL_PLACE, SoundCategory.BLOCKS, 0.35f, 1.5f);
        return true;
    }

    /** What UA's commander of this race can do. */
    private static String unit(Commander.Army a) { String best = null; for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(Commander.race(a)) && r.tier().equals("commander") && (best == null || gg.dowcraft.apoc.files.Ability.active(r.ebps()).size() > gg.dowcraft.apoc.files.Ability.active(best).size())) best = r.ebps(); return best; }

    /** One of his commander's UA abilities, if one is ready and fits. */
    private static void cast(Commander.Army a, Body b) {
        long now = b.bot.getServerWorld().getTime();
        if (now < b.cast) return;
        String u = unit(a);
        if (u == null) return;
        double d = b.bot.distanceTo(b.foe);
        boolean weak = b.bot.getHealth() < b.bot.getMaxHealth() * 0.6;
        List<gg.dowcraft.apoc.files.Ability> l = new ArrayList<>();
        for (var x : gg.dowcraft.apoc.files.Ability.active(u)) {
            if (b.ready.getOrDefault(x.id(), 0L) > now || gg.dowcraft.apoc.kit.Cast.waits(x, a.tech) != null) continue;
            if (x.kind() ? weak || a.missions.stream().anyMatch(m -> m.real) : x.range() <= 0 ? d < Math.max(5, x.radius()) : d <= x.range() + 2) l.add(x);
        }
        if (l.isEmpty()) {
            if (Boolean.getBoolean("apoc.test") && now % 100 < 20) Apocalypse.LOG.info("[test] CAST none of {} at {}: {}", u, Math.round(d), gg.dowcraft.apoc.files.Ability.active(u).stream().map(q -> q.name() + " range " + q.range() + " waits " + gg.dowcraft.apoc.kit.Cast.waits(q, a.tech)).toList());
            return;
        }
        var x = l.get(rnd.nextInt(l.size()));
        b.ready.put(x.id(), now + (long) (20 * Math.max(15, x.recharge())));
        b.cast = now + 120;
        boolean self = x.kind() || x.range() <= 0;
        gg.dowcraft.apoc.kit.Cast.start(b.bot, x, self ? b.bot : b.foe, !self && (x.ground() || x.radius() > 0.6f) ? b.foe.getPos() : null, a.f);
        b.used = x.name();
        if (Boolean.getBoolean("apoc.test")) Apocalypse.LOG.info("[test] CAST {} uses {}", b.name, b.used);
        for (ServerPlayerEntity p : b.bot.getServerWorld().getPlayers(p -> !is(p) && p.squaredDistanceTo(b.bot) < 50 * 50)) p.sendMessage(net.minecraft.text.Text.literal(b.name + ": " + x.name()).formatted(Formatting.GOLD), true);
    }

    private static String job(Commander.Army a) { return a.plan == null ? "" : a.plan.job; }
    private static int count(AIPlayerEntity p, Item i) { return p.getInventory().count(i); }

    /** People come before buildings, and close ones before far ones. */
    private static double worth(LivingEntity e, AIPlayerEntity bot) { return e.squaredDistanceTo(bot) * (e instanceof ServerPlayerEntity ? 0.5 : 1); }

    /** He doesn't get on: whatever is in front of him gives way, block by block, and he climbs what is left. Chests and bedrock stay. */
    private static void push(ServerWorld w, Body b, Vec3d to) {
        Vec3d at = b.bot.getPos();
        if (b.was != null && b.was.squaredDistanceTo(at) > 0.8) { b.held = 0; b.was = at; return; }
        if (b.was == null) b.was = at;
        if (++b.held < 4) return;
        Vec3d v = to.subtract(at).multiply(1, 0, 1);
        if (v.lengthSquared() < 1) return;
        v = v.normalize();
        BlockPos feet = BlockPos.ofFloored(at.x + v.x * 1.1, at.y + 0.1, at.z + v.z * 1.1);
        boolean free = true;
        for (BlockPos p : new BlockPos[] {feet.up(), feet.up(2), feet}) {
            var s = w.getBlockState(p);
            if (s.getCollisionShape(w, p).isEmpty()) continue;
            // the foot of a hill he can step on, once there is room above it
            if (p.equals(feet) && free) { b.bot.requestTeleport(feet.getX() + 0.5, feet.getY() + 1, feet.getZ() + 0.5); return; }
            free = false;
            if (s.getHardness(w, p) < 0 || s.getHardness(w, p) > 60 || w.getBlockEntity(p) != null) continue;
            b.bot.swingHand(Hand.MAIN_HAND, true);
            w.breakBlock(p, true, b.bot);
            return;
        }
        if (free) b.held = 0;
    }

    private static void walk(Body b, BlockPos to) {
        long now = b.bot.getServerWorld().getTime();
        if (now - b.moved < 60) return;
        b.moved = now;
        GoalExecutor.INSTANCE.cancelAll(b.bot);
        TaskManager.INSTANCE.assignSilently(b.bot, new MoveTask(b.bot, to), ORIGIN);
    }

    /** Stones from his own pockets, one after the other: a wall with four gates around his Headquarters. */
    private static void wall(ServerWorld w, Commander.Army a, Body b) {
        AIPlayerEntity bot = b.bot;
        for (int n = 0; n < 60; n++) {
            int r = 24, all = r * 8, i = b.wall / 3 % all, h = b.wall % 3;
            if (b.wall >= all * 3 || count(bot, Items.COBBLESTONE) < 1) { b.walling = false; if (b.wall >= all * 3) b.wall = 0; a.req += 100; return; }
            int side = i / (2 * r), at = i % (2 * r) - r;
            if (Math.abs(at) < 3) { b.wall++; continue; } // the gates
            int x = b.home.getX() + (side == 0 ? r : side == 1 ? -r : at), z = b.home.getZ() + (side == 2 ? r : side == 3 ? -r : at);
            BlockPos g = DowWorld.surface(w, x, z);
            // the wall grows on itself, so count up from the ground beside it
            BlockPos p = g;
            if (w.getBlockState(g.down()).isOf(Blocks.COBBLESTONE) || w.getBlockState(g.down()).isOf(Houses.stone(a.f).getBlock())) { if (h == 0 || w.getBlockState(g.down(3)).isOf(Blocks.COBBLESTONE)) { b.wall++; continue; } }
            if (!w.isChunkLoaded(p) || Math.abs(p.getY() - b.home.getY()) > 12 || !w.getBlockState(p).isReplaceable() || !w.getFluidState(p).isEmpty() || !w.getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, new net.minecraft.util.math.Box(p).expand(1), e -> true).isEmpty()) { b.wall++; continue; }
            if (bot.squaredDistanceTo(p.toCenterPos()) > 36) { walk(b, p); if (++b.idle > 25) { b.idle = 0; b.wall += 3; } return; }
            b.idle = 0;
            bot.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, p.toCenterPos());
            bot.getInventory().remove(s -> s.isOf(Items.COBBLESTONE), 1, bot.getInventory());
            w.setBlockState(p, Blocks.COBBLESTONE.getDefaultState());
            w.playSound(null, p, SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS, 1, 0.8f);
            bot.swingHand(Hand.MAIN_HAND, true);
            b.wall++;
            return;
        }
    }

    // ---- his gun

    private static boolean foe(DowState st, int f, LivingEntity e) {
        if (!e.isAlive() || e.isSpectator() || e instanceof gg.dowcraft.entity.StructureEntity s && !s.part().equals("turret")) return false;
        int o = side(e.getUuid()) >= 0 ? side(e.getUuid()) : e instanceof ServerPlayerEntity p ? p.isCreative() ? -1 : DowWorld.playerFaction(p) : Census.get(e.getUuid()) == null ? -1 : Census.get(e.getUuid()).faction;
        return o >= 0 && o != f && !Commander.friends(st, f, o) && !e.getCommandTags().contains(Tricks.LURK);
    }

    private static boolean fight(ServerWorld w, DowState st, Commander.Army a, Body b) {
        AIPlayerEntity bot = b.bot;
        if (b.foe != null && (!foe(st, a.f, b.foe) || b.foe.squaredDistanceTo(bot) > 40 * 40 || b.foe.getWorld() != w)) b.foe = null;
        if (b.foe == null) for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, bot.getBoundingBox().expand(26, 14, 26), e -> foe(st, a.f, e) && bot.canSee(e))) if (b.foe == null || e.squaredDistanceTo(bot) < b.foe.squaredDistanceTo(bot)) b.foe = e;
        // a wall can wait while somebody shoots at him
        if (b.foe instanceof gg.dowcraft.entity.StructureEntity || b.foe == null) {
            LivingEntity near = null;
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, bot.getBoundingBox().expand(30, 16, 30), e -> !(e instanceof gg.dowcraft.entity.StructureEntity) && foe(st, a.f, e) && bot.canSee(e))) if (near == null || worth(e, bot) < worth(near, bot)) near = e;
            if (bot.getAttacker() != null && !(bot.getAttacker() instanceof gg.dowcraft.entity.StructureEntity) && foe(st, a.f, bot.getAttacker())) near = bot.getAttacker();
            if (near != null) b.foe = near;
        }
        if (b.foe == null) { b.held = 0; return false; }
        boolean blind = !bot.canSee(b.foe);
        if (blind || bot.distanceTo(b.foe) > 22) push(w, b, b.foe.getPos()); else b.held = 0;
        if (blind) { walk(b, b.foe.getBlockPos()); return true; }
        if (GoalExecutor.INSTANCE.hasActivePlan(bot)) GoalExecutor.INSTANCE.cancelAll(bot);
        bot.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, b.foe.getEyePos());
        cast(a, b);
        double d = bot.distanceTo(b.foe);
        if (d > 22) walk(b, b.foe.getBlockPos());
        else if (d < 7 && bot.getHealth() < bot.getMaxHealth() * 0.35) walk(b, b.home);
        Vec3d from = bot.getEyePos().add(0, -0.3, 0), to = b.foe.getPos().add(0, b.foe.getHeight() * 0.6, 0), v = to.subtract(from);
        for (double k = 1; k < v.length(); k += 1.2) w.spawnParticles(ParticleTypes.CRIT, from.x + v.x * k / v.length(), from.y + v.y * k / v.length(), from.z + v.z * k / v.length(), 1, 0, 0, 0, 0);
        w.playSound(null, bot.getBlockPos(), SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, SoundCategory.HOSTILE, 1.4f, 0.7f);
        bot.swingHand(Hand.MAIN_HAND, true);
        // about a commander's blow; a miss now and then
        if (rnd.nextInt(5) > 0) b.foe.damage(w.getDamageSources().playerAttack(bot), 9 + 2 * a.tier);
        return true;
    }
}
