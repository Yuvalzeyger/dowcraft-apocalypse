package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.world.Orbital;
import gg.dowcraft.world.Powers;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;

/**
 * The war map. You and your troops chart the land you walk through, and what reaches across the world (orbital strikes, drop pods,
 * marching orders) only works on charted land. One tile is a chunk of 4 by 4 colours.
 */
public final class Mapped {
    private static final Long2ObjectOpenHashMap<byte[]> tiles = new Long2ObjectOpenHashMap<>();
    private static final Map<Integer, LongOpenHashSet> known = new HashMap<>();
    /** Long marches go in steps: a soldier only finds his way over about 30 blocks at once. */
    private static final Map<java.util.UUID, BlockPos> marches = new HashMap<>();
    private static final Map<java.util.UUID, BlockPos> given = new HashMap<>();
    /** Where a drop called from the map comes down. */
    public static BlockPos target;

    private Mapped() {}

    public static void clear() { tiles.clear(); known.clear(); marches.clear(); target = null; }

    public static boolean has(int faction, BlockPos p) {
        LongOpenHashSet s = known.get(faction);
        return s != null && s.contains(ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4));
    }

    public static boolean limited() { return Match.settings().get(WorldOption.GLOBAL_REACH) > 0; }

    /** Why nothing global can be sent here, or null. */
    public static String refuse(ServerPlayerEntity p, BlockPos at) {
        int f = DowWorld.playerFaction(p), mode = (int) Match.settings().get(WorldOption.GLOBAL_REACH);
        if (mode == 1 && !Match.revealed() && !has(f, at)) return "That land isn't on your map yet. Send someone there first.";
        if (mode == 2 && Census.all().stream().noneMatch(r -> r.kind == Census.Kind.BUILDING && r.faction == f && r.owner != null && Math.hypot(r.x - at.getX(), r.z - at.getZ()) <= 300)) return "Too far: at most 300 blocks from one of your buildings.";
        return null;
    }

    /** How many chunks this race has on its map. */
    public static int count(int f) { LongOpenHashSet s = known.get(f); return s == null ? 0 : s.size(); }

    // ---- charting

    private static int draw(ServerWorld w, LongOpenHashSet s, int cx, int cz, int r, int budget) {
        for (int x = cx - r; x <= cx + r && budget > 0; x++) for (int z = cz - r; z <= cz + r && budget > 0; z++) {
            long k = ChunkPos.toLong(x, z);
            if ((x - cx) * (x - cx) + (z - cz) * (z - cz) > r * r + 1 || s.contains(k) || !w.isChunkLoaded(x, z)) continue;
            s.add(k);
            byte[] t = new byte[16];
            for (int i = 0; i < 16; i++) {
                int bx = x * 16 + i % 4 * 4 + 2, bz = z * 16 + i / 4 * 4 + 2, y = w.getTopY(Heightmap.Type.WORLD_SURFACE, bx, bz) - 1;
                BlockPos p = new BlockPos(bx, y, bz);
                BlockState b = w.getBlockState(p);
                MapColor c = b.getMapColor(w, p);
                int north = w.isChunkLoaded(x, bz - 4 >> 4) ? w.getTopY(Heightmap.Type.WORLD_SURFACE, bx, bz - 4) - 1 : y, shade = y > north ? 2 : y < north ? 0 : 1;
                t[i] = (byte) (c.id << 2 | shade);
            }
            tiles.put(k, t);
            budget--;
        }
        return budget;
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        int budget = 60;
        for (ServerPlayerEntity p : w.getPlayers()) {
            int f = DowWorld.playerFaction(p);
            if (f >= 0) budget = draw(w, known.computeIfAbsent(f, k -> new LongOpenHashSet()), p.getChunkPos().x, p.getChunkPos().z, 6, budget);
        }
        int held = 0;
        for (Census.Rec r : Census.all()) {
            if (r.owner == null || r.live == null || r.live.getWorld() != w || r.kind == Census.Kind.WORKER) continue;
            if (budget > 0) budget = draw(w, known.computeIfAbsent(r.faction, k -> new LongOpenHashSet()), (int) Math.floor(r.x) >> 4, (int) Math.floor(r.z) >> 4, r.kind == Census.Kind.BUILDING ? 4 : 3, budget);
            // a tank or aircraft on its way does the same
            if (r.live instanceof gg.dowcraft.entity.VehicleEntity v && v.orderPos() != null && held < 32 && Math.hypot(v.orderPos().getX() - r.x, v.orderPos().getZ() - r.z) > 40) { held++; if (s.getTicks() % 100 < 20) wake(w, v.getBlockPos(), 3); }
            // troops on a march keep the land around them awake, or they would stop at the edge of what you see
            if (r.live instanceof WarriorEntity m && marches.containsKey(r.id)) {
                if (held++ < 32 && s.getTicks() % 100 < 20) wake(w, m.getBlockPos(), 3);
                step(w, m);
            }
        }
    }

    public static boolean marching(java.util.UUID id) { return marches.containsKey(id); }

    public static void halt(java.util.UUID id) { marches.remove(id); given.remove(id); }

    /** An order for one unit, near or far. */
    public static void send(ServerWorld w, Census.Rec r, BlockPos to) {
        halt(r.id);
        if (r.live == null) { wake(w, r.pos(), 2); w.getChunk(r.pos()); }
        if (r.live instanceof gg.dowcraft.entity.VehicleEntity v) { v.clearFollow(); v.order(to, null); return; }
        if (!(r.live instanceof WarriorEntity m)) return;
        m.clearFollow();
        if (w != w.getServer().getOverworld() || Math.hypot(to.getX() - m.getX(), to.getZ() - m.getZ()) < 28) { m.order(to, null); return; }
        marches.put(r.id, to);
        step(w, m);
    }

    private static void step(ServerWorld w, WarriorEntity m) {
        BlockPos goal = marches.get(m.getUuid());
        double dx = goal.getX() - m.getX(), dz = goal.getZ() - m.getZ(), d = Math.hypot(dx, dz);
        if (d < 28) { marches.remove(m.getUuid()); m.order(w.isChunkLoaded(goal) ? DowWorld.surface(w, goal.getX(), goal.getZ()) : goal, null); return; }
        BlockPos o = m.orderPos();
        if (given.containsKey(m.getUuid()) && !given.get(m.getUuid()).equals(o)) { marches.remove(m.getUuid()); given.remove(m.getUuid()); return; }
        if (m.getTarget() != null && m.getTarget().isAlive()) return;
        // a new order from commander view ends the march
        if (o != null && !m.getNavigation().isIdle() && Math.hypot(o.getX() - m.getX(), o.getZ() - m.getZ()) > 6) return;
        double turn = m.getNavigation().isIdle() && o != null && Math.hypot(o.getX() - m.getX(), o.getZ() - m.getZ()) > 6 ? m.getRandom().nextDouble() * 1.6 - 0.8 : 0, a = Math.atan2(dz, dx) + turn;
        int x = (int) (m.getX() + Math.cos(a) * 22), z = (int) (m.getZ() + Math.sin(a) * 22);
        if (w.isChunkLoaded(x >> 4, z >> 4)) { BlockPos q = DowWorld.surface(w, x, z); given.put(m.getUuid(), q); m.order(q, null); }
    }

    public static void wake(ServerWorld w, BlockPos p, int r) { w.getChunkManager().addTicket(ChunkTicketType.PORTAL, new ChunkPos(p), r, p.toImmutable()); }

    // ---- orders from the map

    /** kind: "power" with a number, "drop", or "march" with a squad number. */
    public static String act(ServerPlayerEntity p, NbtCompound n) {
        ServerWorld w = p.getServer().getOverworld();
        BlockPos at = BlockPos.fromLong(n.getLong("at"));
        if (n.getString("do").equals("strike")) return p.getServerWorld() != w ? "The map shows the Overworld. Go back there first." : gg.dowcraft.apoc.kit.Strike.order(p, Muster.pick(p, n), at);
        String no = refuse(p, at);
        if (no != null) return no;
        if (p.getServerWorld() != w) return "The map shows the Overworld. Go back there first.";
        switch (n.getString("do")) {
            case "power" -> {
                wake(w, at, 3);
                w.getChunk(at);
                Powers.use(p, n.getInt("n"), DowWorld.surface(w, at.getX(), at.getZ()));
            }
            case "drop" -> {
                wake(w, at, 3);
                w.getChunk(at);
                target = at;
                try { Orbital.call(p); } finally { target = null; }
            }
            case "mark" -> { return Marks.at(p, at); }
            case "march" -> {
                int squad = n.getInt("n"), k = 0;
                w.getChunk(at);
                BlockPos go = DowWorld.surface(w, at.getX(), at.getZ());
                for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && p.getUuid().equals(r.owner) && r.squad == squad) {
                    if (r.live == null) { wake(w, r.pos(), 2); w.getChunk(r.pos()); }
                    if (r.live instanceof WarriorEntity m) { given.remove(r.id); marches.put(r.id, go.add(k % 3 - 1, 0, k / 3 - 1)); step(w, m); k++; }
                }
                return k == 0 ? "That squad isn't here right now. Try again in a moment." : "On the way.";
            }
            default -> {}
        }
        return null;
    }

    /** Everything the map screen shows. */
    public static NbtCompound tell(ServerPlayerEntity p) {
        DowState st = DowWorld.state(p.getServer());
        int f = DowWorld.playerFaction(p);
        NbtCompound n = new NbtCompound();
        n.putString("t", "map");
        LongOpenHashSet s = known.getOrDefault(f, new LongOpenHashSet());
        long[] k = s.toLongArray();
        byte[] c = new byte[k.length * 16];
        for (int i = 0; i < k.length; i++) System.arraycopy(tiles.getOrDefault(k[i], new byte[16]), 0, c, i * 16, 16);
        n.putLongArray("k", k);
        n.putByteArray("c", c);
        NbtList l = new NbtList();
        Map<Integer, List<Census.Rec>> squads = new java.util.TreeMap<>();
        for (Census.Rec r : Census.all()) {
            boolean mine = r.owner != null && r.faction == f;
            if (r.kind == Census.Kind.WARRIOR && mine && p.getUuid().equals(r.owner)) { squads.computeIfAbsent(r.squad, x -> new ArrayList<>()).add(r); continue; }
            if (r.kind == Census.Kind.BUILDING && (mine || has(f, r.pos()))) {
                var row = gg.dowcraft.apoc.files.Blueprints.building(r.ebp, r.faction);
                boolean hq = row != null && row.kind().equals("hq");
                if (mine || hq) icon(l, hq ? "hq" : row != null && row.kind().equals("listening_post") ? "post" : "house", r.x, r.z, r.faction, 0, "");
            } else if (r.live != null && !mine && r.kind != Census.Kind.WORKER && has(f, r.pos()) && Census.all().stream().anyMatch(o -> o.owner != null && o.faction == f && Math.hypot(o.x - r.x, o.z - r.z) < 64)) icon(l, "foe", r.x, r.z, r.faction, 0, "");
        }
        for (var e : squads.entrySet()) {
            Census.Rec r = e.getValue().get(0);
            String name = r.live instanceof WarriorEntity m && m.role() != null ? m.role().name() : "Squad";
            icon(l, "squad", r.x, r.z, f, e.getKey(), name + " (" + e.getValue().size() + ")");
        }
        for (DowState.Point q : st.points) if (has(f, q.pos)) icon(l, "point", q.pos.getX(), q.pos.getZ(), q.owner, Marks.is(p.getUuid(), q.number) ? 1 : 0, "");
        n.put("icons", l);
        NbtList w = new NbtList();
        DowState.Choice me = st.choices.get(p.getUuid());
        long now = p.getServerWorld().getTime();
        if (f >= 0 && me != null) for (int i = 0; i < Sheets.POWERS.size(); i++) if (Sheets.POWERS.get(i).faction().equals(Sheets.FACTIONS.get(f).id())) {
            NbtCompound o = new NbtCompound();
            o.putInt("n", i);
            o.putString("name", gg.dowcraft.DowData.powerName(Sheets.POWERS.get(i)));
            o.putInt("wait", (int) Math.max(0, (me.powerReady.getOrDefault(i, 0L) - now) / 20));
            o.putInt("cost", Sheets.POWERS.get(i).power());
            w.add(o);
        }
        n.put("powers", w);
        n.putInt("drop", (int) Math.max(0, (st.beaconReady.getOrDefault(p.getUuid(), 0L) - now) / 20));
        n.putInt("limit", (int) Match.settings().get(WorldOption.GLOBAL_REACH));
        return n;
    }

    private static void icon(NbtList l, String kind, double x, double z, int faction, int id, String name) {
        NbtCompound o = new NbtCompound();
        o.putString("k", kind);
        o.putInt("x", (int) Math.floor(x));
        o.putInt("z", (int) Math.floor(z));
        o.putInt("f", faction);
        o.putInt("id", id);
        o.putString("n", name);
        l.add(o);
    }

    // ---- saving

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound();
        long[] k = tiles.keySet().toLongArray();
        ByteArrayOutputStream b = new ByteArrayOutputStream(k.length * 16);
        for (long x : k) b.writeBytes(tiles.get(x));
        n.putLongArray("k", k);
        n.putByteArray("c", b.toByteArray());
        known.forEach((f, s) -> n.putLongArray("f" + f, s.toLongArray()));
        return n;
    }

    public static void read(NbtCompound n) {
        clear();
        long[] k = n.getLongArray("k");
        byte[] c = n.getByteArray("c");
        for (int i = 0; i < k.length && (i + 1) * 16 <= c.length; i++) tiles.put(k[i], java.util.Arrays.copyOfRange(c, i * 16, i * 16 + 16));
        for (String s : n.getKeys()) if (s.matches("f\\d+")) known.put(Integer.parseInt(s.substring(1)), new LongOpenHashSet(n.getLongArray(s)));
    }
}
