package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.tag.StructureTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/**
 * Villages near the war are neutral Urban Territories: each holds a point of its own. Take it with soldiers and they obey, but give little.
 * Win them over (guard them, send supplies) and they join by themselves, pay in full, and raise their own militia.
 */
public final class Villages {
    /** The point in the middle of a village. */
    public static final String TOWN = "village";
    static final class Village {
        BlockPos at;
        int type = type(), number, folk = -1, most, level = 1, hands, cradle, steps, side = -1;
        long recruit, next, born, grown;
        /** What its owner made of it, and whether nobody lives here any more. */
        String path = "";
        boolean ruin, post, guarded;
        /** Golems recruited from the post. */
        int golems;
        final Map<Integer, Double> love = new HashMap<>();
    }

    /** Biomass from whole villages: more health for that side's army, for good. */
    static final Map<Integer, Double> eaten = new HashMap<>();

    private static final List<Village> all = new ArrayList<>();
    private static final Map<Integer, String> given = new HashMap<>();
    private static final Map<Integer, List<Integer>> mods = new HashMap<>();
    private static final Random rnd = new Random();

    private Villages() {}

    /** The village's point, made from the mod's own strategic point: three times the Requisition, and some power. */
    public static List<Sheets.PointRow> rows(List<Sheets.PointRow> old) {
        List<Sheets.PointRow> l = new ArrayList<>(old);
        Sheets.PointRow p = old.get(0);
        l.add(new Sheets.PointRow(l.size(), TOWN, "Village", 0, p.captureSeconds() * 2, p.requisitionPerMin() * 3, 2, p.marker(), p.model(), p.idle(), p.ownedIdle(), p.flagLayers(), p.size()));
        return l;
    }

    static int type() { for (Sheets.PointRow r : Sheets.POINTS) if (r.id().equals(TOWN)) return r.index(); return -1; }

    /** Every village a player finds has its point, not only those the war was laid out with. */
    private static void find(ServerWorld w, DowState st) {
        int type = type();
        if (type < 0 || all.size() >= 24) return;
        for (ServerPlayerEntity p : w.getPlayers()) {
            BlockPos at = p.getBlockPos();
            if (near(at, 110) != null) continue;
            BlockPos v = null;
            for (int[] d : new int[][] {{0, 0}, {32, 0}, {-32, 0}, {0, 32}, {0, -32}}) {
                BlockPos q = at.add(d[0], 0, d[1]);
                if (v != null || !w.isChunkLoaded(q)) continue;
                for (var s : w.getStructureAccessor().getStructureStarts(new net.minecraft.util.math.ChunkPos(q), s -> w.getRegistryManager().get(net.minecraft.registry.RegistryKeys.STRUCTURE).getEntry(s).isIn(StructureTags.VILLAGE))) if (s.hasChildren()) v = s.getChildren().get(0).getBoundingBox().getCenter();
            }
            if (v == null || near(v, 100) != null || Outer.barred(w, v)) continue;
            BlockPos c = v;
            if (st.bases.stream().anyMatch(b -> !b.defeated && Math.hypot(b.pos.getX() - c.getX(), b.pos.getZ() - c.getZ()) < 60)) continue;
            DowState.Point x = new DowState.Point();
            x.type = type;
            x.number = st.points.stream().mapToInt(q -> q.number).max().orElse(0) + 1;
            x.owner = x.ownerArmy = x.attacker = -1;
            x.pos = new BlockPos(v.getX(), WorldMaker.PLANNED, v.getZ());
            st.points.add(x);
            Village o = new Village();
            o.at = v.withY(64);
            o.number = x.number;
            all.add(o);
            st.markDirty();
        }
    }

    /** A village that was set down by us (Protect the village): its point and its book entry. Returns the point's number. */
    public static int add(DowState st, BlockPos v) {
        int type = type();
        Village had = near(v, 60);
        if (had != null) return had.number;
        if (type < 0) return -1;
        DowState.Point x = new DowState.Point();
        x.type = type;
        x.number = st.points.stream().mapToInt(q -> q.number).max().orElse(0) + 1;
        x.owner = x.ownerArmy = x.attacker = -1;
        x.pos = new BlockPos(v.getX(), WorldMaker.PLANNED, v.getZ());
        st.points.add(x);
        Village o = new Village();
        o.at = v.withY(64);
        o.number = x.number;
        all.add(o);
        st.markDirty();
        return x.number;
    }

    /** When the war is laid out: the villages closest to each army. */
    public static void found(ServerWorld w, DowState st, BlockPos home) {
        all.clear();
        int type = type(), number = st.points.stream().mapToInt(p -> p.number).max().orElse(0);
        if (type < 0 || !w.getServer().getSaveProperties().getGeneratorOptions().shouldGenerateStructures()) return;
        List<BlockPos> from = new ArrayList<>();
        from.add(home);
        for (DowState.Base b : st.bases) if (!Outer.nether(st.bases.indexOf(b))) from.add(b.pos);
        for (BlockPos f : from) {
            if (all.size() >= 8) break;
            BlockPos v = w.locateStructure(StructureTags.VILLAGE, f.withY(64), 20, false);
            if (v == null || all.stream().anyMatch(x -> x.at.isWithinDistance(v.withY(x.at.getY()), 100)) || st.bases.stream().anyMatch(b -> Math.hypot(b.pos.getX() - v.getX(), b.pos.getZ() - v.getZ()) < 70)) continue;
            DowState.Point p = new DowState.Point();
            p.type = type;
            p.number = ++number;
            p.owner = p.ownerArmy = p.attacker = -1;
            // in the middle of the village, laid when somebody comes near
            p.pos = new BlockPos(v.getX() + 5, WorldMaker.PLANNED, v.getZ() + 5);
            st.points.add(p);
            Village x = new Village();
            x.at = v.withY(64);
            x.number = p.number;
            all.add(x);
        }
        gg.dowcraft.apoc.Apocalypse.LOG.info("Villages in the war: {}", all.stream().map(v -> v.at.toShortString()).toList());
    }

    private static DowState.Point point(DowState st, Village v) { for (DowState.Point p : st.points) if (p.number == v.number && p.type == v.type) return p; return null; }

    private static Village near(BlockPos b, double r) { for (Village v : all) if (Math.hypot(v.at.getX() - b.getX(), v.at.getZ() - b.getZ()) < r) return v; return null; }

    private static double love(Village v, int f) { return v.love.getOrDefault(f, 25.0); }

    private static void care(Village v, int f, double n) { v.love.put(f, Math.max(0, Math.min(100, love(v, f) + n))); }

    public static void tick(ServerWorld w, DowState st) {
        if (w.getServer().getTicks() % 100 < 20) find(w, st);
        if (all.isEmpty() || w.getTime() / 20 % 5 != 0) return;
        if (Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.FOLK)) for (Village v : all) work(w, st, v);
        for (DowState.Choice c : st.choices.values()) {
            int f = c.faction, loyal = 0, held = 0;
            for (Village v : all) {
                DowState.Point p = point(st, v);
                if (p == null) continue;
                if (p.owner == f) {
                    held++;
                    care(v, f, 0.06);
                    if (love(v, f) >= 60) loyal++;
                    if (love(v, f) >= 75 && !WorldMaker.planned(p.pos) && w.isChunkLoaded(p.pos)) guard(w, st, c, v, p);
                } else if (p.owner < 0 && love(v, f) >= 70 && p.attacker < 0) {
                    p.owner = f;
                    p.ownerArmy = c.army;
                    p.progress = 0;
                    st.markDirty();
                    if (!WorldMaker.planned(p.pos) && w.isChunkLoaded(p.pos)) gg.dowcraft.apoc.mixin.DowWorldCalls.updateFlag(w, p);
                    Hud.cue(w.getServer(), "A village joins you", "They came to you of their own will. x " + v.at.getX() + ", z " + v.at.getZ(), "gold");
                }
            }
            // UA's Urban Territory: room for more squads and faster relics; half of it from people who only obey
            String now = held + "/" + loyal + "/" + eaten.getOrDefault(f, 0.0);
            if (now.equals(given.get(f))) continue;
            given.put(f, now);
            mods.getOrDefault(f, List.of()).forEach(Mods::remove);
            List<Integer> l = new ArrayList<>();
            int full = held + loyal;
            if (full > 0) {
                l.add(Mods.apply(f, "squad_cap_player_modifier", Mods.ADD, false, full, ""));
                l.add(Mods.apply(f, "support_cap_player_modifier", Mods.ADD, false, full, ""));
                l.add(Mods.apply(f, "population_growth_rate_player_modifier", Mods.ADD, false, (gg.dowcraft.apoc.tech.Stock.orks(gg.dowcraft.apoc.tech.Stock.race(f)) ? 0.02 : 0.1) * full, ""));
            }
            if (eaten.getOrDefault(f, 0.0) > 0) l.add(Mods.apply(f, "health_maximum_modifier", Mods.MULTIPLY, false, 1 + eaten.get(f), ""));
            mods.put(f, l);
        }
    }

    // ---- iron golems

    /** Prices in the same Requisition as everything else. */
    public static final int SUPPLY = 150, LEVY = 250;
    private static final int GOLEM_IRON = 20, GOLEM_REQ = 300, GOLEM_POWER = 100, GOLEMS = 2;
    private static String mark(Village v) { return "apoc_golem_" + v.number; }

    private static net.minecraft.entity.passive.IronGolemEntity golem(ServerWorld w, Village v, BlockPos at, boolean bought) {
        var g = net.minecraft.entity.EntityType.IRON_GOLEM.create(w);
        if (g == null) return null;
        BlockPos s = DowWorld.surface(w, at.getX(), at.getZ());
        g.refreshPositionAndAngles(s.getX() + 0.5, s.getY(), s.getZ() + 0.5, rnd.nextInt(360), 0);
        g.setPlayerCreated(true); // never angry at the villagers' friends by accident
        g.addCommandTag(mark(v));
        if (bought) g.addCommandTag("apoc_golem_bought");
        g.setPersistent();
        w.spawnEntity(g);
        return g;
    }

    private static int sideOf(LivingEntity e) {
        if (e instanceof ServerPlayerEntity p) return p.isCreative() || p.isSpectator() ? -1 : DowWorld.playerFaction(p);
        Census.Rec r = Census.get(e.getUuid());
        return r == null ? -1 : r.faction;
    }

    /** Once a second: two golems keep every village, and go for whoever tries to take its point. */
    static void guards(ServerWorld w, DowState st) {
        if (!Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.GOLEMS)) return;
        for (Village v : all) {
            DowState.Point q = point(st, v);
            if (q == null || v.ruin || WorldMaker.planned(q.pos) || !w.isChunkLoaded(q.pos) || !w.shouldTickEntity(q.pos)) continue;
            if (!v.guarded) { v.guarded = true; golem(w, v, q.pos.add(5, 0, 0), false); golem(w, v, q.pos.add(-5, 0, 0), false); }
            var l = w.getEntitiesByClass(net.minecraft.entity.passive.IronGolemEntity.class, new net.minecraft.util.math.Box(q.pos).expand(64, 40, 64), g -> g.isAlive() && g.getCommandTags().contains(mark(v)));
            if (l.isEmpty()) continue;
            LivingEntity thief = null;
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, new net.minecraft.util.math.Box(q.pos).expand(8, 4, 8), LivingEntity::isAlive)) {
                int f = e instanceof gg.dowcraft.entity.StructureEntity ? -1 : sideOf(e);
                if (f >= 0 && f != q.owner && !(q.owner >= 0 && Teams.allied(f, q.owner)) && (thief == null || e.squaredDistanceTo(q.pos.toCenterPos()) < thief.squaredDistanceTo(q.pos.toCenterPos()))) thief = e;
            }
            for (var g : l) {
                LivingEntity t = g.getTarget();
                if (t != null && sideOf(t) >= 0 && (sideOf(t) == q.owner || q.owner >= 0 && Teams.allied(sideOf(t), q.owner))) { g.setTarget(null); g.setAngryAt(null); }
                if (thief != null && (t == null || !t.isAlive())) { g.setTarget(thief); g.setAngryAt(thief.getUuid()); }
                else if (thief == null && (t == null || !t.isAlive()) && g.squaredDistanceTo(q.pos.toCenterPos()) > 24 * 24) g.getNavigation().startMovingTo(q.pos.getX() + 0.5, q.pos.getY(), q.pos.getZ() + 0.5, 1);
            }
        }
    }

    /** Whether this golem has business with that side: then they may shoot back. */
    public static boolean foe(net.minecraft.entity.passive.IronGolemEntity g, int side) { return g.getTarget() != null && side >= 0 && (sideOf(g.getTarget()) == side || Teams.allied(sideOf(g.getTarget()), side)); }

    // ---- what each race does with the people

    private static List<VillagerEntity> people(ServerWorld w, Village v) { return w.getEntitiesByClass(VillagerEntity.class, new net.minecraft.util.math.Box(v.at).expand(80, 200, 80), VillagerEntity::isAlive); }

    private static boolean awake(ServerWorld w, Village v) { return w.isChunkLoaded(v.at.getX() >> 4, v.at.getZ() >> 4) && w.shouldTickEntity(v.at.withY(64)); }

    /** Near a player the real villagers are counted; elsewhere the village is a number. */
    private static void count(ServerWorld w, Village v) {
        if (v.ruin) { v.folk = 0; return; }
        if (!awake(w, v)) { if (v.folk < 0) { v.folk = 10; v.most = 10; } return; }
        List<VillagerEntity> l = people(w, v);
        l.removeIf(x -> x.getCommandTags().contains(Governor.TAG));
        boolean busy = !v.path.isEmpty();
        // those who were taken while nobody looked are gone when you come back
        for (int i = l.size(); v.folk >= 0 && i > v.folk && i > l.size() - 4 && busy; i--) l.get(i - 1).discard();
        v.folk = v.folk >= 0 && busy ? Math.min(v.folk, l.size()) : l.size();
        v.most = Math.max(v.most, Math.max(6, v.folk));
    }

    static void lose(ServerWorld w, Village v, int n, Folk.Way y) { for (int i = 0; i < n; i++) { v.folk--; if (awake(w, v)) { List<VillagerEntity> l = people(w, v); l.removeIf(x -> x.getCommandTags().contains(Governor.TAG)); if (!l.isEmpty()) gone(w, l.get(rnd.nextInt(l.size())), y); } } }

    private static long pause(Folk.Way y, Village v) { return (long) (y.minutes() * 1200 / (1 + 0.25 * v.hands) / (y.id().equals("good") ? 1.25 : 1) / Math.max(0.05, Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.FOLK_PACE))); }

    private static int room(Village v) { return (int) Math.round((v.most + 3 * v.cradle) * (v.path.equals("hive") ? 2 : 1)); }

    /** Whether its owner has built a post on the point in the middle. */
    private static boolean post(DowState st, Village v, DowState.Point q) {
        if (q == null || q.owner < 0) return false;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.faction == q.owner && r.built && Math.hypot(r.x - q.pos.getX(), r.z - q.pos.getZ()) < 18 && r.live instanceof gg.dowcraft.entity.StructureEntity s && s.row() != null && s.row().kind().equals("listening_post")) return true;
        if (v.post && !WorldMaker.planned(q.pos) && !awakeAt(q.pos)) return true;
        return st.choices.values().stream().noneMatch(c -> c.faction == q.owner);
    }

    private static boolean awakeAt(BlockPos p) { ServerWorld w = Match.server().getOverworld(); return w.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4) && w.shouldTickEntity(p); }

    private static void work(ServerWorld w, DowState st, Village v) {
        DowState.Point q = point(st, v);
        long now = w.getTime();
        count(w, v);
        // life goes on: a child every eight minutes while there is room
        if (now > v.born && !v.ruin) { v.born = now + (long) (9600 / (1 + 0.5 * v.cradle) / (v.path.equals("agri") ? 2 : 1)); if (v.folk >= 1 && v.folk < room(v)) { v.folk++; if (awake(w, v)) birth(w, v); } }
        int side = q == null ? -1 : q.owner;
        if (side != v.side) {
            if (v.path.equals("cult") && v.side >= 0) betray(w, st, v, side);
            v.side = side;
            v.path = "";
            v.level = 1;
            v.hands /= 2;
            v.cradle /= 2;
            v.steps = 0;
            v.grown = now;
        }
        if (side < 0) return;
        v.post = post(st, v, q);
        if (awake(w, v) && !WorldMaker.planned(q.pos)) Governor.tick(w, st, v, q.pos);
        boolean player = st.choices.values().stream().anyMatch(c -> c.faction == side);
        if (v.path.equals("cult") && awake(w, v) && v.folk > 1) {
            for (Census.Rec r : Census.all()) if (r.live != null && r.kind != Census.Kind.BUILDING && r.kind != Census.Kind.WORKER && r.faction != side && !Teams.allied(r.faction, side) && Math.hypot(r.x - v.at.getX(), r.z - v.at.getZ()) < 38) { betray(w, st, v, r.faction); break; }
            for (ServerPlayerEntity p : w.getPlayers()) { int f = DowWorld.playerFaction(p); if (!v.path.isEmpty() && f >= 0 && f != side && !Teams.allied(f, side) && !p.isCreative() && !p.isSpectator() && Math.hypot(p.getX() - v.at.getX(), p.getZ() - v.at.getZ()) < 32) betray(w, st, v, f); }
        }
        List<Folk.Way> ways = Folk.of(side);
        if (ways.isEmpty()) return;
        if (!player && v.path.isEmpty() && !v.ruin && now > v.grown + 1200) {
            Folk.Way y = ways.get(rnd.nextInt(ways.size()));
            begin(w, st, v, y, side, null);
        }
        // enemy commanders build their villages up as well
        if (!player && !v.path.isEmpty() && v.level < 3 && now > v.grown + 24000L * v.level && gg.dowcraft.apoc.ai.Commander.spend(side, 1200 * v.level, 400 * v.level)) { v.level++; v.grown = now; }
        Folk.Way y = Folk.get(side, v.path);
        if (y == null || y.minutes() <= 0 || now < v.next || !v.post) return;
        v.next = now + pause(y, v);
        if (v.folk < y.least()) return;
        VillagerEntity one = null;
        if (y.takes()) {
            v.folk--;
            if (awake(w, v)) { List<VillagerEntity> l = people(w, v); l.removeIf(x -> x.getCommandTags().contains(Governor.TAG)); if (!l.isEmpty()) one = l.get(rnd.nextInt(l.size())); }
        }
        BlockPos at = one != null ? one.getBlockPos() : v.at;
        if (y.love() != 0) care(v, side, y.love());
        if (!player) { gg.dowcraft.apoc.ai.Commander.gift(side, y.worth() * (1 + 0.5 * (v.level - 1))); if (one != null) gone(w, one, y); return; }
        for (var e : st.choices.entrySet()) if (e.getValue().faction == side) {
            String say = Folk.pay(w, w.getServer().getPlayerManager().getPlayer(e.getKey()), e.getKey(), e.getValue(), y, v, at, awake(w, v));
            var p = w.getServer().getPlayerManager().getPlayer(e.getKey());
            if (p != null && say != null) p.sendMessage(Text.literal(say).formatted(Formatting.GOLD), Math.hypot(p.getX() - v.at.getX(), p.getZ() - v.at.getZ()) > 120);
            if (y.takes() && v.folk == y.least() - 1 && p != null) p.sendMessage(Text.literal("Hardly anyone is left in the village. It needs time to recover.").formatted(Formatting.YELLOW), false);
            break;
        }
        if (one != null) gone(w, one, y);
        st.markDirty();
    }

    /** The cult throws off its masks. */
    private static void betray(ServerWorld w, DowState st, Village v, int by) {
        int side = v.side, n = awake(w, v) ? Folk.reveal(w, st, v, side) : v.folk;
        v.path = "";
        v.folk = 0;
        v.most = 0;
        v.ruin = true;
        for (ServerPlayerEntity p : w.getPlayers()) { int f = DowWorld.playerFaction(p); if (f == side || f == by) p.sendMessage(Text.literal(f == side ? "The cult rises: " + n + " Genestealers. Nobody lives there any more." : "They were never villagers. " + n + " Genestealers!").formatted(f == side ? Formatting.LIGHT_PURPLE : Formatting.DARK_RED), false); }
        st.markDirty();
    }

    /** What an army that is only counted meets here besides soldiers. */
    public static double hidden(int number) { for (Village v : all) if (v.number == number && v.path.equals("cult")) return v.folk * 45; return 0; }

    private static void begin(ServerWorld w, DowState st, Village v, Folk.Way y, int side, ServerPlayerEntity p) {
        v.path = y.id();
        v.next = w.getTime() + pause(y, v);
        v.steps = 0;
        if (!y.ends()) return;
        DowState.Choice c = st.choices.values().stream().filter(x -> x.faction == side).findFirst().orElse(null);
        if (c != null && p != null) { Deeds.sacked(p, v.folk); String say = Folk.ruin(w, p, p.getUuid(), c, y, v); p.sendMessage(Text.literal(say).formatted(Formatting.GOLD), false); }
        else { gg.dowcraft.apoc.ai.Commander.gift(side, y.worth()); if (y.id().equals("devour")) { eaten.merge(side, 0.02 * Math.max(1, v.folk) / 5, Double::sum); } }
        for (VillagerEntity x : awake(w, v) ? people(w, v) : List.<VillagerEntity>of()) gone(w, x, y);
        v.folk = 0;
        v.most = 0;
        v.ruin = true;
        if (!y.id().equals("devour")) Ruin.start(w, v.at, y.id().equals("loot"));
        if (y.minutes() <= 0) v.path = "";
    }

    static void gone(ServerWorld w, VillagerEntity one, Folk.Way y) {
        w.spawnParticles(y.dust(), one.getX(), one.getY() + 1, one.getZ(), 30, 0.4, 0.8, 0.4, 0.05);
        w.playSound(null, one.getBlockPos(), net.minecraft.sound.SoundEvents.ENTITY_EVOKER_CAST_SPELL, net.minecraft.sound.SoundCategory.NEUTRAL, 0.8f, 0.8f);
        one.discard();
    }

    private static void birth(ServerWorld w, Village v) {
        VillagerEntity k = net.minecraft.entity.EntityType.VILLAGER.create(w);
        if (k == null) return;
        List<VillagerEntity> l = people(w, v);
        BlockPos at = l.isEmpty() ? DowWorld.surface(w, v.at.getX(), v.at.getZ()) : l.get(0).getBlockPos();
        k.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        k.setBaby(true);
        w.spawnEntity(k);
    }

    /** For tests: the village at this point starts or stops, and its next turn comes at once. */
    public static void now(int number) { for (Village v : all) if (v.number == number) v.next = 0; }

    /** For tests: this village as new, with some people, held by that side, doing this. */
    public static String stage(ServerWorld w, DowState st, ServerPlayerEntity p, int number, int side, String path) {
        for (Village v : all) if (v.number == number) {
            v.ruin = false; v.side = side; v.path = ""; v.level = 2; v.steps = 0; v.post = true;
            for (VillagerEntity x : people(w, v)) x.discard();
            for (int i = 0; i < 8; i++) birth(w, v);
            for (VillagerEntity x : people(w, v)) x.setBaby(false);
            v.folk = 8; v.most = 8;
            act(p, number, path);
            return v.path + (v.ruin ? " ruin" : "");
        }
        return "?";
    }
    public static List<String> ways(int side) { return Folk.of(side).stream().map(Folk.Way::id).toList(); }
    public static String state(int number) { for (Village v : all) if (v.number == number) return v.path + " folk " + v.folk + " ruin " + v.ruin + " post " + v.post + " level " + v.level + " steps " + v.steps; return "?"; }

    /** Rules that start over wipe every modifier, so give them again. */
    public static void again() { given.clear(); }

    /** A loyal village keeps up to four of your plain soldiers of its own, a new one every ten minutes. */
    private static void guard(ServerWorld w, DowState st, DowState.Choice c, Village v, DowState.Point p) {
        if (w.getTime() < v.recruit) return;
        v.recruit = w.getTime() + 12000;
        int f = c.faction;
        long n = w.getEntitiesByClass(gg.dowcraft.entity.WarriorEntity.class, new net.minecraft.util.math.Box(p.pos).expand(40), s -> s.faction() == f && s.getCommandTags().contains("apoc_militia")).size();
        String race = Sheets.FACTIONS.get(f).id();
        Sheets.RoleRow r = Sheets.ROLES.stream().filter(x -> x.faction().equals(race) && x.tier().equals("line")).findFirst().orElse(null);
        if (n >= 4 || r == null) return;
        var s = gg.dowcraft.DowCraft.WARRIOR.create(w);
        if (s == null) return;
        BlockPos at = DowWorld.surface(w, v.at.getX() + rnd.nextInt(12) - 6, v.at.getZ() + rnd.nextInt(12) - 6);
        s.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        s.setup(f, c.army, gg.dowcraft.DowData.localSlot(r), st.choices.entrySet().stream().filter(e -> e.getValue() == c).map(Map.Entry::getKey).findFirst().orElse(null));
        s.setHome(at);
        s.addCommandTag("apoc_militia");
        w.spawnEntity(s);
    }

    /** Killing monsters around a village makes you friends; killing villagers doesn't. */
    public static void died(LivingEntity e, DamageSource src) {
        if (all.isEmpty() || e.getWorld().isClient) return;
        if (e.getCommandTags().contains("apoc_golem_bought")) for (Village x : all) if (e.getCommandTags().contains(mark(x))) x.golems = Math.max(0, x.golems - 1);
        Village v = near(e.getBlockPos(), 90);
        ServerPlayerEntity p = v == null ? null : Quests.owner(e.getServer(), src.getAttacker());
        if (p == null || DowWorld.playerFaction(p) < 0) return;
        if (e instanceof VillagerEntity) { care(v, DowWorld.playerFaction(p), -20); p.sendMessage(Text.literal("The village won't forget that.").formatted(Formatting.RED), true); }
        else if (e instanceof Monster) care(v, DowWorld.playerFaction(p), 1);
    }

    // ---- ringing the bell

    public static void register() {
        UseBlockCallback.EVENT.register((p, w, hand, hit) -> {
            if (w.isClient || !(p instanceof ServerPlayerEntity q) || !w.getBlockState(hit.getBlockPos()).isOf(Blocks.BELL) || hand != net.minecraft.util.Hand.MAIN_HAND) return ActionResult.PASS;
            Village v = near(hit.getBlockPos(), 110);
            if (v != null && DowWorld.playerFaction(q) >= 0) tell(q, v);
            return ActionResult.PASS;
        });
        // the post on the point in the middle is where you give the orders
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register((p, w, hand, e, hit) -> {
            if (!(e instanceof gg.dowcraft.entity.StructureEntity s) || s.row() == null || !s.row().kind().equals("listening_post") || !s.built() || p.isSneaking() || hand != net.minecraft.util.Hand.MAIN_HAND) return ActionResult.PASS;
            if (w.isClient) return ActionResult.PASS;
            Village v = p instanceof ServerPlayerEntity q && s.faction() == DowWorld.playerFaction(q) ? all.stream().filter(x -> { DowState.Point o = point(DowWorld.state(q.getServer()), x); return o != null && Math.hypot(o.pos.getX() - s.getX(), o.pos.getZ() - s.getZ()) < 18; }).findFirst().orElse(null) : null;
            if (v == null) return ActionResult.PASS;
            v.post = true;
            tell((ServerPlayerEntity) p, v);
            return ActionResult.SUCCESS;
        });
    }

    private static void tell(ServerPlayerEntity p, Village v) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Point q = point(st, v);
        int f = DowWorld.playerFaction(p);
        NbtCompound n = new NbtCompound();
        n.putString("t", "village");
        n.putInt("number", v.number);
        n.putInt("love", (int) Math.round(love(v, f)));
        n.putInt("state", q == null || q.owner < 0 ? 0 : q.owner == f ? 1 : 2);
        n.putString("owner", q == null || q.owner < 0 ? "Nobody" : DowWorld.armyLabel(q.owner, q.ownerArmy));
        count(p.getServerWorld(), v);
        if (q != null && q.owner == f) v.post = post(st, v, q);
        n.putBoolean("post", v.post && q != null && q.owner == f);
        n.putBoolean("ruin", v.ruin);
        n.putInt("room", room(v));
        n.putInt("level", v.level);
        n.putInt("hands", v.hands);
        n.putInt("cradle", v.cradle);
        n.putString("path", q != null && q.owner == f ? v.path : "");
        int[] pr = price(v);
        n.putIntArray("price", pr);
        n.putInt("golems", Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.GOLEMS) ? v.golems : -1);
        n.putInt("iron", p.isCreative() ? 999 : p.getInventory().count(net.minecraft.item.Items.IRON_INGOT));
        n.putInt("wait", v.path.isEmpty() ? 0 : (int) Math.max(0, (v.next - p.getServerWorld().getTime()) / 20));
        NbtList ways = new NbtList();
        if (Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.FOLK)) for (Folk.Way y : Folk.of(f)) {
            NbtCompound o = new NbtCompound();
            o.putString("id", y.id());
            o.putString("name", y.name());
            o.putString("tip", y.tip());
            o.putInt("price", 10 * y.price());
            o.putBoolean("last", y.last());
            o.putBoolean("ends", y.ends());
            ways.add(o);
        }
        n.put("ways", ways);
        n.putInt("folk", Math.max(0, v.folk));
        DowState.Choice c = st.choices.get(p.getUuid());
        n.putInt("req", p.isCreative() ? 99999 : c == null ? 0 : c.bankReq);
        n.putInt("pow", p.isCreative() ? 99999 : c == null ? 0 : c.bankPow);
        gg.dowcraft.apoc.plan.PlanNet.send(p, n);
    }

    public static void act(ServerPlayerEntity p, int number, String what) {
        Village v = all.stream().filter(x -> x.number == number).findFirst().orElse(null);
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        if (v == null || c == null || Math.hypot(v.at.getX() - p.getX(), v.at.getZ() - p.getZ()) > 140) return;
        DowState.Point q = point(st, v);
        String say = null;
        switch (what) {
            case "supply" -> {
                if (!p.isCreative() && c.bankReq < SUPPLY) { say = "You need " + SUPPLY + " Requisition in the bank."; break; }
                if (!p.isCreative()) c.bankReq -= SUPPLY;
                care(v, c.faction, 10);
                say = "Food and tools for the village. They like you better now.";
            }
            case "worker" -> {
                if (q == null || q.owner != c.faction || love(v, c.faction) < 50) { say = "Only a village of yours that likes you (50 or more) sends its people."; break; }
                care(v, c.faction, -15);
                DowWorld.spawnWorker(p.getServerWorld(), c.faction, c.army, p.getUuid(), -1, p.getBlockPos(), c.hq == null ? p.getBlockPos() : c.hq);
                say = "One of the villagers takes up a tool for you.";
            }
            case "levy" -> {
                if (q == null || q.owner != c.faction) { say = "The village isn't yours."; break; }
                if (love(v, c.faction) < 10) { say = "There is nothing left to take."; break; }
                care(v, c.faction, -25);
                c.bankReq += LEVY;
                say = "You took " + LEVY + " Requisition. Nobody waved goodbye.";
            }
            case "golem" -> {
                if (q == null || q.owner != c.faction || !v.post) { say = "Build a Listening Post on the point in the middle first. It becomes your Village Post."; break; }
                if (v.golems >= GOLEMS) { say = "A village post keeps two golems at most."; break; }
                if (!p.isCreative()) {
                    if (p.getInventory().count(net.minecraft.item.Items.IRON_INGOT) < GOLEM_IRON || c.bankReq < GOLEM_REQ || c.bankPow < GOLEM_POWER) { say = "A golem takes " + GOLEM_IRON + " iron ingots, " + GOLEM_REQ + " Requisition and " + GOLEM_POWER + " Power."; break; }
                    p.getInventory().remove(s -> s.isOf(net.minecraft.item.Items.IRON_INGOT), GOLEM_IRON, p.getInventory());
                    c.bankReq -= GOLEM_REQ;
                    c.bankPow -= GOLEM_POWER;
                }
                if (golem(p.getServerWorld(), v, q.pos.add(4, 0, 4), true) == null) break;
                v.golems++;
                say = "An iron golem stands guard.";
            }
            case "level", "hands", "cradle" -> {
                if (q == null || q.owner != c.faction || !v.post) { say = "Build a Listening Post on the point in the middle first. It becomes your Village Post."; break; }
                if (v.ruin && !what.equals("level")) { say = "Nobody lives here any more."; break; }
                int k = what.equals("level") ? 0 : what.equals("hands") ? 2 : 3, r = price(v)[k], e = k == 0 ? price(v)[1] : 0;
                if ((k == 0 ? v.level : k == 2 ? v.hands : v.cradle) >= 3) { say = "It can't get better."; break; }
                if (!p.isCreative() && (c.bankReq < r || c.bankPow < e)) { say = "You need " + r + " Requisition" + (e > 0 ? " and " + e + " Power." : "."); break; }
                if (!p.isCreative()) { c.bankReq -= r; c.bankPow -= e; }
                if (k == 0) v.level++; else if (k == 2) v.hands++; else v.cradle++;
                say = k == 0 ? "The village is level " + v.level + " now." : k == 2 ? "They work faster." : "More children, and room for them.";
            }
            default -> {
                Folk.Way y = Folk.get(c.faction, what);
                if (y == null) break;
                if (q == null || q.owner != c.faction || !v.post) { say = "Build a Listening Post on the point in the middle first. It becomes your Village Post."; break; }
                if (v.ruin) { say = "There is no village here any more."; break; }
                Folk.Way old = Folk.get(c.faction, v.path);
                if (old == y) { say = "They already do that."; break; }
                if (old != null && old.last()) { say = "This stays a " + old.name() + "."; break; }
                if (!p.isCreative() && c.bankReq < 10 * y.price()) { say = "You need " + 10 * y.price() + " Requisition."; break; }
                if (!p.isCreative()) c.bankReq -= 10 * y.price();
                p.sendMessage(Text.literal(y.start()).formatted(Formatting.GOLD), false);
                begin(p.getServerWorld(), st, v, y, c.faction, p);
            }

        }
        st.markDirty();
        if (say != null) p.sendMessage(Text.literal(say), true);
        tell(p, v);
    }

    /** Next level in Requisition and Power, faster work, more children. */
    private static int[] price(Village v) { return new int[] {400 * v.level, 120 * v.level, 250 * (v.hands + 1), 200 * (v.cradle + 1)}; }

    /** Where the Eldar have hidden a gate: they can travel there. */
    public static List<BlockPos> gates(int f) { return all.stream().filter(v -> v.side == f && v.path.equals("gate")).map(v -> v.at).toList(); }

    /** The village a governor or a post belongs to. */
    static Village at(BlockPos b) { return near(b, 70); }
    static List<Village> all() { return all; }
    /** Where the villages with a point lie, nearest first, for tests and /apoc. */
    public static List<String> places(BlockPos from) { return all.stream().sorted(java.util.Comparator.comparingDouble(v -> v.at.getSquaredDistance(from))).map(v -> v.number + " " + v.at.getX() + " " + v.at.getY() + " " + v.at.getZ()).toList(); }

    // ---- saving

    public static void clear() { all.clear(); given.clear(); mods.clear(); eaten.clear(); }

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound();
        NbtList l = new NbtList();
        for (Village v : all) {
            NbtCompound o = new NbtCompound();
            o.putLong("at", v.at.asLong());
            o.putInt("n", v.number);
            o.putInt("type", v.type);
            o.putLong("r", v.recruit);
            o.putLong("next", v.next);
            o.putLong("born", v.born);
            o.putInt("folk", v.folk);
            o.putInt("most", v.most);
            o.putString("path", v.path);
            o.putBoolean("ruin", v.ruin);
            o.putBoolean("post", v.post);
            o.putIntArray("up", new int[] {v.level, v.hands, v.cradle, v.steps, v.side});
            o.putLong("grown", v.grown);
            o.putBoolean("guarded", v.guarded);
            o.putInt("golems", v.golems);
            v.love.forEach((f, d) -> o.putDouble("l" + f, d));
            l.add(o);
        }
        n.put("all", l);
        NbtCompound g = new NbtCompound();
        eaten.forEach((f, d) -> g.putDouble("" + f, d));
        n.put("eaten", g);
        return n;
    }

    public static void read(NbtCompound n) {
        clear();
        NbtCompound g = n.getCompound("eaten");
        for (String k : g.getKeys()) eaten.put(Integer.parseInt(k), g.getDouble(k));
        NbtList l = n.getList("all", 10);
        for (int i = 0; i < l.size(); i++) {
            NbtCompound o = l.getCompound(i);
            Village v = new Village();
            v.at = BlockPos.fromLong(o.getLong("at"));
            v.number = o.getInt("n");
            v.type = o.contains("type") ? o.getInt("type") : 1;
            v.recruit = o.getLong("r");
            v.next = o.getLong("next");
            v.born = o.getLong("born");
            v.folk = o.contains("folk") ? o.getInt("folk") : -1;
            v.most = o.getInt("most");
            v.path = o.getString("path");
            v.ruin = o.getBoolean("ruin");
            v.post = o.getBoolean("post");
            int[] up = o.getIntArray("up");
            if (up.length == 5) { v.level = up[0]; v.hands = up[1]; v.cradle = up[2]; v.steps = up[3]; v.side = up[4]; }
            v.grown = o.getLong("grown");
            v.guarded = o.getBoolean("guarded");
            v.golems = o.getInt("golems");
            for (int f = 0; f < 24; f++) if (o.contains("l" + f)) v.love.put(f, o.getDouble("l" + f));
            all.add(v);
        }
    }
}
