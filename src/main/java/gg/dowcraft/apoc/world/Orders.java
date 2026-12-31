package gg.dowcraft.apoc.world;

import gg.dowcraft.world.DowWorld;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Orders that go on: a list of places one after the other, patrols, and where new troops gather. */
public final class Orders {
    private static final class Way { final Deque<BlockPos> next = new ArrayDeque<>(); boolean round; long since; List<UUID> men = new ArrayList<>(); }

    private static final Map<String, Way> ways = new HashMap<>();
    private static final Map<UUID, BlockPos> rally = new HashMap<>();

    private Orders() {}

    public static void clear() { ways.clear(); rally.clear(); }

    private static String key(List<Census.Rec> q) { return q.get(0).owner + "|" + (q.get(0).squad > 0 ? "s" + q.get(0).squad : q.get(0).id); }

    /** Any new order ends the old list. */
    static void drop(List<List<Census.Rec>> l) { for (var q : l) ways.remove(key(q)); }

    static boolean busy(List<Census.Rec> q) { return ways.containsKey(key(q)); }

    /** After what they do now, go there too. */
    static void add(List<List<Census.Rec>> l, BlockPos to) {
        for (var q : l) { Way w = ways.computeIfAbsent(key(q), k -> new Way()); w.round = false; w.next.add(to); w.men = q.stream().map(r -> r.id).toList(); }
    }

    /** To and fro between here and there. */
    static void patrol(List<List<Census.Rec>> l, BlockPos to) {
        for (var q : l) { Way w = new Way(); w.round = true; w.next.add(to); w.next.add(q.get(0).pos()); w.men = q.stream().map(r -> r.id).toList(); ways.put(key(q), w); }
    }

    static void gather(ServerPlayerEntity p, BlockPos at) { if (at == null) rally.remove(p.getUuid()); else rally.put(p.getUuid(), at); }

    /** New troops go to the rally point by themselves. */
    static void fresh(ServerPlayerEntity p, net.minecraft.entity.LivingEntity m) {
        BlockPos at = rally.get(p.getUuid());
        if (at != null) born.put(m.getUuid(), at);
    }

    private static final Map<UUID, BlockPos> born = new HashMap<>();

    /** Once a second. */
    static void tick(ServerWorld w) {
        for (var e : new ArrayList<>(born.entrySet())) { Census.Rec r = Census.get(e.getKey()); if (r == null || r.live == null || r.live.age < 25) continue; born.remove(e.getKey()); Mapped.send(w, r, spread(w, e.getValue(), r.id)); }
        for (var e : new ArrayList<>(ways.entrySet())) {
            Way y = e.getValue();
            List<Census.Rec> men = new ArrayList<>();
            for (UUID id : y.men) { Census.Rec r = Census.get(id); if (r != null) men.add(r); }
            if (men.isEmpty() || y.next.isEmpty()) { ways.remove(e.getKey()); continue; }
            boolean busy = false;
            for (Census.Rec r : men) busy |= Mapped.marching(r.id) || r.live instanceof net.minecraft.entity.mob.MobEntity m && (!m.getNavigation().isIdle() || m.getTarget() != null && m.getTarget().isAlive());
            long now = w.getTime();
            if (busy) { y.since = now; continue; }
            if (now - y.since < 40) continue;
            BlockPos to = y.next.poll();
            if (y.round) y.next.add(to);
            y.since = now;
            for (Census.Rec r : men) Mapped.send(w, r, spread(w, to, r.id));
        }
    }

    private static BlockPos spread(ServerWorld w, BlockPos to, UUID id) {
        int x = to.getX() + Math.floorMod(id.hashCode(), 7) - 3, z = to.getZ() + Math.floorMod(id.hashCode() >> 8, 7) - 3;
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return to;
        BlockPos at = DowWorld.surface(w, x, z);
        return Math.abs(at.getY() - to.getY()) > 6 ? to : at;
    }

    static NbtCompound write() { NbtCompound n = new NbtCompound(); rally.forEach((k, v) -> n.putLong(k.toString(), v.asLong())); return n; }
    static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) rally.put(UUID.fromString(k), BlockPos.fromLong(n.getLong(k))); }
}
