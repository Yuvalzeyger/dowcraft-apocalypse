package gg.dowcraft.apoc.world;

import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** Capture points a player has marked: squads with nothing to do go there by themselves until the point is his. */
public final class Marks {
    private static final int SQUADS = 2, FAR = 200;
    private static final Map<UUID, Set<Integer>> marked = new HashMap<>();
    /** Squad to the point it was sent to. */
    private static final Map<String, Integer> sent = new HashMap<>();
    private static java.lang.reflect.Field follows;

    private Marks() {}

    public static void clear() { marked.clear(); sent.clear(); }
    public static boolean is(UUID p, int number) { return marked.getOrDefault(p, Set.of()).contains(number); }
    public static int count(UUID p) { return marked.getOrDefault(p, Set.of()).size(); }

    /** The point nearest to where he looks, or to where he stands when he looks at the sky. */
    static String look(ServerPlayerEntity p) {
        HitResult h = p.raycast(192, 1, false);
        BlockPos at = h.getType() == HitResult.Type.MISS ? p.getBlockPos() : BlockPos.ofFloored(h.getPos());
        return toggle(p, nearest(p, at, 120), "No known capture point within 120 blocks of there.");
    }

    /** A click on the war map. */
    static String at(ServerPlayerEntity p, BlockPos at) { return toggle(p, nearest(p, at, 40), "No capture point there."); }

    private static DowState.Point nearest(ServerPlayerEntity p, BlockPos at, int far) {
        return DowWorld.state(p.getServer()).points.stream().filter(q -> !WorldMaker.planned(q.pos) && q.pos.getY() > -2000 && away(q.pos, at.getX(), at.getZ()) <= far).min(Comparator.comparingDouble(q -> away(q.pos, at.getX(), at.getZ()))).orElse(null);
    }

    private static double away(BlockPos a, double x, double z) { return Math.hypot(a.getX() - x, a.getZ() - z); }

    public static String toggle(ServerPlayerEntity p, DowState.Point q, String none) {
        if (q == null) return none;
        int f = DowWorld.playerFaction(p);
        Set<Integer> l = marked.computeIfAbsent(p.getUuid(), k -> new TreeSet<>());
        DowWorld.state(p.getServer()).markDirty();
        if (l.remove(q.number)) return "That point is not marked any more.";
        if (q.owner == f || q.owner >= 0 && Teams.allied(q.owner, f)) return "That point is on your side already.";
        l.add(q.number);
        return "Marked: the point at " + q.pos.getX() + ", " + q.pos.getZ() + ". Free squads go and take it.";
    }

    /** Every few seconds. */
    static void tick(MinecraftServer s) {
        if (marked.isEmpty()) return;
        DowState st = DowWorld.state(s);
        ServerWorld w = s.getOverworld();
        for (var e : marked.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(e.getKey());
            if (p == null) continue;
            int f = DowWorld.playerFaction(p);
            Map<String, List<Census.Rec>> all = Muster.squads(p);
            sent.keySet().removeIf(k -> k.startsWith(p.getUuid() + "|") && !all.containsKey(k.substring(37)));
            for (int n : new ArrayList<>(e.getValue())) {
                DowState.Point q = st.points.stream().filter(x -> x.number == n).findFirst().orElse(null);
                if (q == null || q.owner == f || q.owner >= 0 && Teams.allied(q.owner, f)) {
                    e.getValue().remove(n);
                    sent.values().removeIf(x -> x == n);
                    if (q != null) p.sendMessage(Text.literal("Your squads took the marked point at " + q.pos.getX() + ", " + q.pos.getZ() + ".").formatted(Formatting.GREEN), false);
                    continue;
                }
                int on = 0;
                for (var x : all.entrySet()) if (sent.getOrDefault(p.getUuid() + "|" + x.getKey(), -1) == n) {
                    on++;
                    // whoever stopped on the way is told again
                    Census.Rec r = x.getValue().get(0);
                    if (away(q.pos, r.x, r.z) > 14 && idle(x.getValue())) send(w, x.getValue(), q.pos);
                }
                while (on < SQUADS) {
                    var best = all.entrySet().stream().filter(x -> !sent.containsKey(p.getUuid() + "|" + x.getKey()) && free(p, x.getValue()) && away(q.pos, x.getValue().get(0).x, x.getValue().get(0).z) < FAR)
                        .min(Comparator.comparingDouble(x -> away(q.pos, x.getValue().get(0).x, x.getValue().get(0).z))).orElse(null);
                    if (best == null) break;
                    sent.put(p.getUuid() + "|" + best.getKey(), n);
                    send(w, best.getValue(), q.pos);
                    on++;
                }
            }
        }
    }

    /** Any order of the player's own ends it. */
    static void drop(List<List<Census.Rec>> l) { for (var q : l) if (!q.isEmpty() && q.get(0).owner != null) sent.remove(q.get(0).owner + "|" + Muster.key(q.get(0))); }

    private static void send(ServerWorld w, List<Census.Rec> q, BlockPos to) {
        int i = 0;
        for (Census.Rec r : q) { double a = i++ * 2.4, d = 1.5 + i * 0.4; int x = (int) (to.getX() + Math.cos(a) * d), z = (int) (to.getZ() + Math.sin(a) * d); Mapped.send(w, r, w.isChunkLoaded(x >> 4, z >> 4) ? DowWorld.surface(w, x, z) : new BlockPos(x, to.getY(), z)); }
    }

    /** A stroll without an order counts as doing nothing. */
    private static boolean idle(List<Census.Rec> q) {
        for (Census.Rec r : q) if (Mapped.marching(r.id) || r.live instanceof net.minecraft.entity.mob.MobEntity m && (!m.getNavigation().isIdle() && !(m instanceof WarriorEntity k && k.orderPos() == null) || m.getTarget() != null && m.getTarget().isAlive())) return false;
        return true;
    }

    /** Nothing to do, on his own feet and in good heart. */
    private static boolean free(ServerPlayerEntity p, List<Census.Rec> q) {
        Census.Rec r = q.get(0);
        if (r.kind != Census.Kind.WARRIOR || !(r.live instanceof WarriorEntity m) || !m.isAlive() || m.hasVehicle() || m.boss()) return false;
        if (gg.dowcraft.apoc.kit.Garrison.holds(r.id) || gg.dowcraft.apoc.kit.Hold.holds(r.id) || gg.dowcraft.apoc.kit.Leaders.joined(r) || Morale.broken(m) || following(m)) return false;
        if (m.getCommandTags().stream().anyMatch(t -> t.startsWith("apoc_") && (t.contains("wait") || t.contains("honour") || t.contains("guard")))) return false;
        return idle(q) && !Orders.busy(q);
    }

    public static boolean following(WarriorEntity m) {
        try {
            if (follows == null) { follows = WarriorEntity.class.getDeclaredField("followMe"); follows.setAccessible(true); }
            return follows.getBoolean(m);
        } catch (ReflectiveOperationException e) { return false; }
    }

    static NbtCompound write() { NbtCompound n = new NbtCompound(); marked.forEach((k, v) -> n.putIntArray(k.toString(), v.stream().mapToInt(i -> i).toArray())); return n; }
    static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) { Set<Integer> l = new TreeSet<>(); for (int i : n.getIntArray(k)) l.add(i); marked.put(UUID.fromString(k), l); } }
}
