package gg.dowcraft.apoc.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

/** The war outside the Overworld: capture points in the Nether and the End, roaming daemons, and a Chaos army that starts in the Nether. */
public final class Outer {
    private static final int CELL = 160, PLANNED = -9999;
    private static final Random rnd = new Random();

    private static final class Gate {
        BlockPos pos;
        int faction;
        boolean built, shut;
    }

    /** Points of one realm, in the mod's own shape so its own capture code can run on them. */
    private static final class Realm {
        final DowState state = new DowState();
        final Set<Long> cells = new HashSet<>();
    }

    private static Realm nether = new Realm(), end = new Realm();
    /** Base number to the place of its citadel in the Nether (y = -9999 until it is built). */
    private static final Map<Integer, BlockPos> citadels = new LinkedHashMap<>();
    private static final List<Gate> gates = new ArrayList<>();
    private static long lastGate = -1;
    private static int number = 200;

    private Outer() {}

    public static void clear() {
        nether = new Realm();
        end = new Realm();
        citadels.clear();
        gates.clear();
        lastGate = -1;
        number = 200;
        Keeps.clear();
    }

    // ---- what others ask

    public static boolean nether(int base) { return citadels.containsKey(base); }
    public static ServerWorld worldOf(MinecraftServer s, int base) { return nether(base) ? s.getWorld(World.NETHER) : s.getOverworld(); }
    public static BlockPos posOf(DowState st, int base) { return citadels.getOrDefault(base, st.bases.get(base).pos); }

    public static List<BlockPos> gates(int faction) {
        List<BlockPos> l = new ArrayList<>();
        for (Gate g : gates) if (g.faction == faction && !g.shut) l.add(g.pos);
        return l;
    }

    public static List<DowState.Point> points() {
        List<DowState.Point> l = new ArrayList<>(nether.state.points);
        l.addAll(end.state.points);
        return l;
    }

    /** Critical points only in the End. */
    public static boolean crowned(MatchSettings set) { return set.on(WorldOption.OUTER_POINTS) && set.on(WorldOption.END_CRITICAL); }

    /** Whether this side holds a point of this type anywhere. */
    public static boolean holds(int f, int type) {
        for (DowState.Point p : DowWorld.state(Match.server()).points) if (p.type == type && p.owner == f) return true;
        for (DowState.Point p : points()) if (p.type == type && p.owner == f) return true;
        return false;
    }

    /** Whether there is a point of this type to be had. */
    public static boolean any(int type) {
        if (type == 1 && crowned(Match.settings())) return true;
        for (DowState.Point p : DowWorld.state(Match.server()).points) if (p.type == type) return true;
        for (DowState.Point p : points()) if (p.type == type) return true;
        return false;
    }

    /** Points this side holds in the Nether. */
    static int held(int f) { int n = 0; for (DowState.Point p : nether.state.points) if (p.owner == f) n++; return n; }

    /** Around a critical point nobody can build. */
    public static boolean barred(ServerWorld w, BlockPos at) {
        if (w.getRegistryKey() != World.END) return false;
        for (DowState.Point p : end.state.points) if (p.type == 1 && Math.hypot(p.pos.getX() - at.getX(), p.pos.getZ() - at.getZ()) < 40) return true;
        return false;
    }

    /** The points of the realm this world belongs to. */
    public static List<DowState.Point> of(ServerWorld w) { return w.getRegistryKey() == World.NETHER ? nether.state.points : w.getRegistryKey() == World.END ? end.state.points : DowWorld.state(w.getServer()).points; }

    static void add(ServerWorld w, int type, BlockPos at) {
        DowState.Point o = new DowState.Point();
        o.type = type;
        o.number = ++number;
        o.owner = o.ownerArmy = o.attacker = -1;
        o.pos = at;
        of(w).add(o);
        if (at.getY() > -2000) DowWorldCalls.buildPoint(w, o, Sheets.POINTS.get(type));
    }

    /** One critical point for every army: on the dragon's island, and past ten of them on the islands beyond. */
    private static void crown(ServerWorld w, DowState st) {
        Set<Integer> armies = new HashSet<>();
        st.bases.forEach(b -> armies.add(b.faction));
        st.choices.values().forEach(c -> armies.add(c.faction));
        int n = Math.max(1, armies.size()), near = Math.min(10, n);
        Random q = new Random(w.getSeed() ^ 5150);
        double turn = q.nextDouble() * 6.28;
        for (int i = 0; i < near; i++) { double a = turn + i * Math.PI * 2 / near; add(w, 1, new BlockPos((int) (Math.cos(a) * 76), PLANNED, (int) (Math.sin(a) * 76))); }
        for (int i = near; i < n; i++) for (int t = 0; t < 200; t++) {
            double a = q.nextDouble() * Math.PI * 2, d = 1050 + q.nextInt(500 + t * 4);
            int x = (int) (Math.cos(a) * d), z = (int) (Math.sin(a) * d);
            if (t < 199 && (WorldMaker.height(w, x, z) < 40 || WorldMaker.height(w, x + 12, z) < 40 || WorldMaker.height(w, x, z + 12) < 40 || end.state.points.stream().anyMatch(o -> Math.hypot(o.pos.getX() - x, o.pos.getZ() - z) < 100))) continue;
            add(w, 1, new BlockPos(x, PLANNED, z));
            break;
        }
    }

    /** Held points in the End are webway gates. */
    public static List<BlockPos> webway(int faction) {
        List<BlockPos> l = new ArrayList<>();
        for (DowState.Point p : end.state.points) if (p.owner == faction && p.pos.getY() > -2000) l.add(p.pos);
        return l;
    }

    /** Requisition and power a minute from points out here. */
    public static double[] income(int faction) {
        double[] d = new double[2];
        for (DowState.Point p : points()) if (p.owner == faction) { d[0] += Sheets.POINTS.get(p.type).requisitionPerMin(); d[1] += Sheets.POINTS.get(p.type).power(); }
        // a citadel in the Nether lives off the warp
        if (citadels.size() > 0 && faction == chaos()) { d[0] += 6; d[1] += 6; }
        return d;
    }

    /** What a citadel in the Nether brings its army, in the mod's old numbers a minute. */
    public static double[] favour(int f) { return citadels.size() > 0 && f == chaos() ? new double[] {6, 6} : new double[2]; }

    public static int chaos() { return DowData.faction("chaos") == null ? 1 : DowData.faction("chaos").row().index(); }

    public static double density(MatchSettings set) {
        return switch ((int) set.get(WorldOption.POINT_DENSITY)) { case 1 -> 0.33; case 2 -> 0.66; case 4 -> 2; case 5 -> 3.5; default -> 1; };
    }

    // ---- every second

    public static void tick(MinecraftServer s, DowState st, MatchSettings set, long t) {
        ServerWorld n = s.getWorld(World.NETHER), e = s.getWorld(World.END);
        if (e != null && crowned(set) && end.state.points.stream().noneMatch(p -> p.type == 1)) crown(e, st);
        Keeps.tick(s, st, set, t);
        if (set.on(WorldOption.OUTER_POINTS)) {
            if (n != null) lay(n, nether, set, true, st);
            if (e != null) lay(e, end, set, false, st);
        }
        if (n != null && set.on(WorldOption.DAEMONS) && (t / 20) % 15 == 4) daemons(n, st);
        if (!citadels.isEmpty() && n != null) citadels(s, n, st, t);
        if (!gates.isEmpty() || !citadels.isEmpty()) gates(s.getOverworld(), st, set, t);
    }

    /** Runs the mod's capture code on our points, as often as the mod does on its own. */
    public static void capture(MinecraftServer s) {
        ServerWorld n = s.getWorld(World.NETHER), e = s.getWorld(World.END);
        if (n != null && !n.getPlayers().isEmpty() && !nether.state.points.isEmpty()) { DowWorldCalls.capture(n, nether.state); Wild.capture(n, nether.state); }
        if (e != null && !e.getPlayers().isEmpty() && !end.state.points.isEmpty()) { DowWorldCalls.capture(e, end.state); Wild.capture(e, end.state); }
    }

    private static void lay(ServerWorld w, Realm r, MatchSettings set, boolean hell, DowState st) {
        List<Integer> lords = new ArrayList<>();
        if (hell && set.on(WorldOption.NETHER_GIFT)) for (DowState.Base b : st.bases) if (!b.defeated && Keeps.warpborn(b.faction) && !lords.contains(b.faction)) lords.add(b.faction);
        for (ServerPlayerEntity p : w.getPlayers()) {
            if (DowWorld.playerFaction(p) < 0) continue;
            int cx = Math.floorDiv(p.getBlockX(), CELL), cz = Math.floorDiv(p.getBlockZ(), CELL);
            for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) if (r.cells.add((long) x << 32 ^ z & 0xffffffffL)) {
                Random q = new Random(w.getSeed() * 37 + x * 341873128712L + z * 132897987541L);
                double want = (hell ? 0.9 : 0.8) * density(set);
                int n = (int) want + (q.nextDouble() < want % 1 ? 1 : 0);
                for (int i = 0; i < n; i++) {
                    DowState.Point o = new DowState.Point();
                    double d = q.nextDouble();
                    // the Nether is rich in slag, the End in relics
                    o.type = hell ? d < 0.45 ? 3 : d < 0.75 ? 0 : d < 0.9 ? 1 : 2 : d < 0.45 ? 2 : d < 0.75 ? 1 : 0;
                    if (o.type == 2 && set.on(WorldOption.RARE_RELICS)) o.type = 3;
                    if (o.type == 1 && crowned(set)) o.type = 0;
                    o.number = ++number;
                    o.owner = o.ownerArmy = o.attacker = -1;
                    if (hell && !citadels.isEmpty() && q.nextInt(3) > 0) { o.owner = chaos(); o.ownerArmy = 0; }
                    else if (!lords.isEmpty() && q.nextInt(5) < 2) { o.owner = lords.get(q.nextInt(lords.size())); o.ownerArmy = 0; }
                    o.pos = new BlockPos(x * CELL + 10 + q.nextInt(CELL - 20), PLANNED, z * CELL + 10 + q.nextInt(CELL - 20));
                    r.state.points.add(o);
                }
            }
            for (DowState.Point o : new ArrayList<>(r.state.points)) {
                if (o.pos.getY() != PLANNED || Math.hypot(o.pos.getX() - p.getX(), o.pos.getZ() - p.getZ()) > 90 || !ready(w, o.pos, 1)) continue;
                BlockPos at = floor(w, o.pos, hell);
                if (at == null && o.type == 1) at = o.pos.withY(62);
                if (at == null) { r.state.points.remove(o); return; }
                o.pos = at;
                DowWorldCalls.buildPoint(w, o, Sheets.POINTS.get(o.type));
                if (o.owner >= 0) for (int i = 0; i < 3; i++) if (o.owner == chaos()) daemon(w, at.add(3 - i * 3, 0, 5), at, "chaos.chaos_horror"); else Keeps.spawn(w, o.owner, gg.dowcraft.apoc.ai.Commander.footman(o.owner), at.add(3 - i * 3, 0, 5));
                return;
            }
        }
    }

    private static boolean ready(ServerWorld w, BlockPos p, int r) {
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) if (!w.isChunkLoaded((p.getX() >> 4) + x, (p.getZ() >> 4) + z)) return false;
        return true;
    }

    /** Somewhere to stand near here, or null. */
    private static BlockPos floor(ServerWorld w, BlockPos near, boolean hell) {
        for (int i = 0; i < 24; i++) {
            int x = near.getX() + (i == 0 ? 0 : rnd.nextInt(29) - 14), z = near.getZ() + (i == 0 ? 0 : rnd.nextInt(29) - 14);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            BlockPos p = DowWorld.surface(w, x, z);
            if (hell ? p.getY() < 110 : p.getY() > 20 && w.getBlockState(p.down()).isSolidBlock(w, p.down())) return p;
        }
        return hell ? near.withY(66) : null;
    }

    // ---- daemons

    private static int slot(String id) {
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals(id)) return DowData.localSlot(r);
        return DowWorld.slotFor(chaos(), "elite", net.minecraft.util.math.random.Random.create());
    }

    private static void daemon(ServerWorld w, BlockPos at, BlockPos goal, String id) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        if (e == null) return;
        e.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextInt(360), 0);
        e.setup(chaos(), 0, slot(id), null);
        e.setHome(goal);
        e.setObjective(goal);
        e.addCommandTag("apoc_daemon");
        e.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, -1, 0, false, false));
        w.spawnEntity(e);
    }

    private static void daemons(ServerWorld w, DowState st) {
        List<WarriorEntity> lost = new ArrayList<>();
        for (var e : w.iterateEntities()) if (e instanceof WarriorEntity d && d.getCommandTags().contains("apoc_daemon") && !d.getCommandTags().contains(Keeps.GUARD) && w.getClosestPlayer(d, 150) == null) lost.add(d);
        lost.forEach(WarriorEntity::discard);
        for (ServerPlayerEntity p : w.getPlayers()) {
            if (p.isSpectator() || DowWorld.playerFaction(p) < 0) continue;
            int have = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(90, 60, 90), d -> d.getCommandTags().contains("apoc_daemon")).size();
            if (have >= 9) continue;
            double a = rnd.nextDouble() * Math.PI * 2;
            int d = 34 + rnd.nextInt(24), x = p.getBlockX() + (int) (Math.cos(a) * d), z = p.getBlockZ() + (int) (Math.sin(a) * d);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            BlockPos at = DowWorld.surface(w, x, z);
            if (at.getY() >= 110) continue;
            // some hunt, the rest wander past
            BlockPos goal = rnd.nextInt(3) == 0 ? p.getBlockPos() : at.add(rnd.nextInt(61) - 30, 0, rnd.nextInt(61) - 30);
            boolean lord = w.getServer().getOverworld().getTimeOfDay() > 24000L * 4 && rnd.nextInt(25) == 0;
            if (lord) { daemon(w, at, goal, rnd.nextBoolean() ? "chaos.chaos_bloodthirster" : "chaos.chaos_daemon_prince"); continue; }
            int n = 2 + rnd.nextInt(3);
            for (int i = 0; i < n; i++) daemon(w, at.add(i % 2, 0, i / 2), goal, rnd.nextInt(3) == 0 ? "chaos.chaos_possessed_marine" : "chaos.chaos_horror");
        }
    }

    // ---- Chaos starts in the Nether

    /** Called while the world is laid out: this base stands in the Nether, and a first warp gate opens in the Overworld. */
    static void hide(ServerWorld w, DowState st, DowState.Base b, int index, BlockPos home, double distance) {
        double a = rnd.nextDouble() * Math.PI * 2, d = Math.max(130, Math.min(2500, distance / 8));
        BlockPos p = new BlockPos((int) (home.getX() / 8.0 + Math.cos(a) * d), PLANNED, (int) (home.getZ() / 8.0 + Math.sin(a) * d));
        citadels.put(index, p);
        b.pos = p;
        gate(w, b.faction, home, Math.max(70, distance * 0.8));
        lastGate = w.getTimeOfDay() / 24000L;
    }

    private static void gate(ServerWorld w, int faction, BlockPos near, double distance) {
        Gate g = new Gate();
        g.faction = faction;
        g.pos = WorldMaker.land(w, near, rnd.nextDouble() * Math.PI * 2, distance, rnd).withY(PLANNED);
        gates.add(g);
    }

    private static void citadels(MinecraftServer s, ServerWorld n, DowState st, long t) {
        for (var e : new ArrayList<>(citadels.entrySet())) {
            if (e.getKey() >= st.bases.size()) continue;
            DowState.Base b = st.bases.get(e.getKey());
            BlockPos p = e.getValue();
            if (b.defeated) continue;
            if (p.getY() == PLANNED) {
                boolean near = n.getPlayers().stream().anyMatch(q -> Math.hypot(q.getX() - p.getX(), q.getZ() - p.getZ()) < 150);
                if (!near || !ready(n, p, 2)) continue;
                BlockPos at = floor(n, p, true);
                hall(n, at);
                citadels.put(e.getKey(), at);
                b.pos = at;
                DowWorldCalls.buildBase(n, b, e.getKey());
                b.pos = at.withY(PLANNED);
                st.markDirty();
                Hud.cue(s, "The Chaos citadel", "It stands in the Nether at x " + at.getX() + ", z " + at.getZ() + ". Destroy its main building to defeat the army.", "warning");
            } else if (t % 300 < 20) {
                // the mod keeps bases guarded only in the Overworld, so lend it this one for a moment
                List<BlockPos> keep = new ArrayList<>();
                for (DowState.Base o : st.bases) { keep.add(o.pos); o.pos = o.pos.withY(PLANNED); }
                b.pos = p;
                boolean[] out = new boolean[st.bases.size()];
                for (int i = 0; i < out.length; i++) { out[i] = st.bases.get(i).defeated; if (i != e.getKey()) st.bases.get(i).defeated = true; }
                try { DowWorldCalls.bases(n, st); }
                finally { for (int i = 0; i < out.length; i++) { st.bases.get(i).pos = keep.get(i); st.bases.get(i).defeated = out[i]; } }
            }
        }
    }

    /** The mod wants to know where a base was when its main building falls. */
    public static void falling(int base) {
        DowState st = DowWorld.state(Match.server());
        if (nether(base) && base < st.bases.size()) st.bases.get(base).pos = citadels.get(base);
    }

    private static void hall(ServerWorld w, BlockPos c) {
        int r = 34;
        BlockState floor = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState(), rock = Blocks.NETHERRACK.getDefaultState(), air = Blocks.AIR.getDefaultState();
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > r) continue;
            for (int y = -3; y < 0; y++) { p.set(c.getX() + x, c.getY() + y, c.getZ() + z); if (y == -1 || !w.getBlockState(p).isSolidBlock(w, p)) w.setBlockState(p, y == -1 && (x + z & 3) == 0 ? floor : rock, 2); }
            int top = (int) Math.max(5, 18 - d * d / (r * r) * 12);
            for (int y = 0; y < top; y++) { p.set(c.getX() + x, c.getY() + y, c.getZ() + z); if (!w.getBlockState(p).isAir() && !w.getBlockState(p).isOf(Blocks.BEDROCK)) w.setBlockState(p, air, 2); }
        }
    }

    // ---- warp gates

    private static void gates(ServerWorld w, DowState st, MatchSettings set, long t) {
        for (Gate g : gates) {
            if (g.shut) continue;
            if (!g.built) {
                boolean near = w.getPlayers().stream().anyMatch(q -> Math.hypot(q.getX() - g.pos.getX(), q.getZ() - g.pos.getZ()) < 110);
                if (!near || !ready(w, g.pos, 1)) continue;
                g.pos = DowWorld.surface(w, g.pos.getX(), g.pos.getZ());
                raise(w, g.pos);
                g.built = true;
                for (int i = 0; i < 4; i++) daemon(w, g.pos.add(i * 2 - 3, 0, 4), g.pos, "chaos.chaos_horror");
            } else if (w.isChunkLoaded(g.pos) && !w.getBlockState(g.pos.up()).isOf(Blocks.NETHER_PORTAL)) {
                g.shut = true;
                Hud.cue(w.getServer(), "A warp gate is closed", "Chaos can't come through there any more.", "gold");
            }
        }
        if (t % 1200 >= 20) return;
        int f = chaos();
        boolean lives = false;
        for (int i : citadels.keySet()) if (i < st.bases.size() && !st.bases.get(i).defeated) lives = true;
        if (!lives) { for (Gate g : gates) g.shut = true; return; }
        long day = w.getTimeOfDay() / 24000L;
        List<BlockPos> open = gates(f);
        if (day - lastGate >= 2 && open.size() < 5) {
            lastGate = day;
            List<BlockPos> homes = new ArrayList<>();
            st.choices.values().forEach(c -> homes.addAll(c.bases));
            for (int i = 0; i < st.bases.size(); i++) if (!nether(i) && !st.bases.get(i).defeated) homes.add(st.bases.get(i).pos);
            if (!homes.isEmpty()) {
                gate(w, f, homes.get(rnd.nextInt(homes.size())).withY(64), Math.max(90, set.get(WorldOption.DISTANCE) * Math.pow(0.7, gates.size())));
                BlockPos g = gates.get(gates.size() - 1).pos;
                Hud.cue(w.getServer(), "A warp gate has opened", "Chaos is coming back from the Nether: x " + g.getX() + ", z " + g.getZ() + ". Break its portal to close it.", "warning");
            }
        }
        boolean landed = false;
        for (int i = 0; i < st.bases.size(); i++) if (st.bases.get(i).faction == f && !nether(i) && !st.bases.get(i).defeated) landed = true;
        if (!landed && open.size() >= 2 && day >= 4) {
            BlockPos g = open.get(rnd.nextInt(open.size()));
            WorldMaker.found(w, st, f, st.bases.get(citadels.keySet().iterator().next()).army, WorldMaker.land(w, g.withY(64), rnd.nextDouble() * 6.28, 60, rnd));
        }
    }

    static void raise(ServerWorld w, BlockPos c) {
        for (int x = -6; x <= 6; x++) for (int z = -5; z <= 5; z++) if (x * x + z * z <= 34) {
            w.setBlockState(c.add(x, -1, z), (rnd.nextInt(5) == 0 ? Blocks.MAGMA_BLOCK : rnd.nextInt(3) == 0 ? Blocks.CRIMSON_NYLIUM : Blocks.NETHERRACK).getDefaultState(), 2);
            for (int y = 0; y < 6; y++) w.setBlockState(c.add(x, y, z), Blocks.AIR.getDefaultState(), 2);
        }
        for (int x = -2; x <= 1; x++) for (int y = 0; y <= 4; y++) if (x == -2 || x == 1 || y == 0 || y == 4) w.setBlockState(c.add(x, y, 0), (rnd.nextInt(4) == 0 ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN).getDefaultState(), 2);
        // a frame with crying obsidian can't be lit by hand, but holds a portal that is already open
        for (int x = -1; x <= 0; x++) for (int y = 1; y <= 3; y++) w.setBlockState(c.add(x, y, 0), Blocks.NETHER_PORTAL.getDefaultState().with(NetherPortalBlock.AXIS, Direction.Axis.X), 2 | 16);
        for (int x : new int[] {-4, 3}) for (int y = 0; y < 3; y++) w.setBlockState(c.add(x, y, 1), (y < 2 ? Blocks.BONE_BLOCK : Blocks.SOUL_LANTERN).getDefaultState(), 2);
    }

    // ---- saving

    private static JsonObject write(Realm r) {
        JsonObject o = new JsonObject();
        JsonArray c = new JsonArray();
        r.cells.forEach(c::add);
        o.add("cells", c);
        JsonArray a = new JsonArray();
        for (DowState.Point p : r.state.points) {
            JsonArray q = new JsonArray();
            q.add(p.type); q.add(p.number); q.add(p.owner); q.add(p.ownerArmy); q.add(p.pos.getX()); q.add(p.pos.getY()); q.add(p.pos.getZ());
            a.add(q);
        }
        o.add("points", a);
        return o;
    }

    private static Realm read(JsonObject o) {
        Realm r = new Realm();
        if (o == null) return r;
        for (JsonElement e : o.getAsJsonArray("cells")) r.cells.add(e.getAsLong());
        for (JsonElement e : o.getAsJsonArray("points")) {
            JsonArray q = e.getAsJsonArray();
            DowState.Point p = new DowState.Point();
            p.type = q.get(0).getAsInt();
            p.number = q.get(1).getAsInt();
            p.owner = q.get(2).getAsInt();
            p.ownerArmy = q.get(3).getAsInt();
            p.attacker = -1;
            p.pos = new BlockPos(q.get(4).getAsInt(), q.get(5).getAsInt(), q.get(6).getAsInt());
            number = Math.max(number, p.number);
            r.state.points.add(p);
        }
        return r;
    }

    public static JsonObject write() {
        JsonObject o = new JsonObject();
        o.add("nether", write(nether));
        o.add("end", write(end));
        JsonArray c = new JsonArray(), g = new JsonArray();
        citadels.forEach((i, p) -> { JsonArray q = new JsonArray(); q.add(i); q.add(p.getX()); q.add(p.getY()); q.add(p.getZ()); c.add(q); });
        for (Gate x : gates) { JsonArray q = new JsonArray(); q.add(x.faction); q.add(x.pos.getX()); q.add(x.pos.getY()); q.add(x.pos.getZ()); q.add(x.built); q.add(x.shut); g.add(q); }
        o.add("citadels", c);
        o.add("gates", g);
        o.addProperty("lastGate", lastGate);
        o.add("keeps", Keeps.write());
        return o;
    }

    public static void load(JsonObject o) {
        clear();
        if (o == null || !o.has("nether")) return;
        nether = read(o.getAsJsonObject("nether"));
        end = read(o.getAsJsonObject("end"));
        for (JsonElement e : o.getAsJsonArray("citadels")) { JsonArray q = e.getAsJsonArray(); citadels.put(q.get(0).getAsInt(), new BlockPos(q.get(1).getAsInt(), q.get(2).getAsInt(), q.get(3).getAsInt())); }
        for (JsonElement e : o.getAsJsonArray("gates")) {
            JsonArray q = e.getAsJsonArray();
            Gate g = new Gate();
            g.faction = q.get(0).getAsInt();
            g.pos = new BlockPos(q.get(1).getAsInt(), q.get(2).getAsInt(), q.get(3).getAsInt());
            g.built = q.get(4).getAsBoolean();
            g.shut = q.get(5).getAsBoolean();
            gates.add(g);
        }
        lastGate = o.get("lastGate").getAsLong();
        Keeps.load(o.getAsJsonObject("keeps"));
    }


    /** How many points outside the Overworld players hold: the Nether's, or the End's. */
    public static int held(boolean inNether) {
        var r = inNether ? nether : end;
        if (r == null || r.state == null || Match.server() == null) return 0;
        java.util.Set<Integer> players = new java.util.HashSet<>();
        for (DowState.Choice c : DowWorld.state(Match.server()).choices.values()) players.add(c.faction);
        int n = 0;
        for (DowState.Point p : r.state.points) if (players.contains(p.owner)) n++;
        return n;
    }
}
