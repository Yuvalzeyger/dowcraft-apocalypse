package gg.dowcraft.apoc.ai;

import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * Minecraft only looks for a way as far as a mob can see, so an army that wants to go 200 blocks walks into the first
 * hillside and stays there. This gives computer soldiers their way in short legs, round whatever is in between.
 */
public final class Marcher {
    private static final class Way {
        BlockPos goal, leg;
        double x, z;
        int fails, since, climb;
        double cx, cz;
    }

    private static final Map<UUID, Way> ways = new HashMap<>();
    private static final double[] TURNS = {0, 0.45, -0.45, 0.9, -0.9, 1.4, -1.4, 2, -2};
    private static int beat;

    private Marcher() {}

    public static void clear() { ways.clear(); climbing.clear(); }

    private static BlockPos want(PathAwareEntity e) { return e instanceof WarriorEntity s ? s.objective() : ((VehicleEntity) e).orderPos(); }
    private static void set(PathAwareEntity e, BlockPos p) { if (e instanceof WarriorEntity s) s.setObjective(p); else ((VehicleEntity) e).order(p, null); }

    /** Already on its way there, in legs. */
    public static boolean heading(UUID u, BlockPos p) { Way y = ways.get(u); return y != null && p.equals(y.goal) && y.leg != null; }

    public static String why(UUID u) { Way y = ways.get(u); return y == null ? "none" : "fails " + y.fails + " since " + y.since; }

    public static void tick(ServerWorld w) {
        beat++;
        if (beat % 4 == 0) swim(w);
        if (beat % 2 == 0) scramble(w);
        if (beat % 5 != 0) return;
        if (beat % 1200 == 0) ways.keySet().removeIf(u -> Census.get(u) == null);
        int looked = 0;
        for (Census.Rec r : Census.all()) {
            if (r.owner != null && !(r.live instanceof VehicleEntity) || !(r.live instanceof WarriorEntity || r.live instanceof VehicleEntity v && v.row() != null && gg.dowcraft.Sheets.FLIGHT.stream().noneMatch(x -> x.kind().equals(v.row().kind())) && !Heavy.superheavy(v.row().ebps()) && !v.hasControllingPassenger()) || !(r.live instanceof PathAwareEntity s) || s.getWorld() != w || s.isRemoved() || s.hasVehicle() || (s.getId() + beat / 5) % 5 != 0) continue;
            BlockPos want = want(s);
            if (want == null) { ways.remove(r.id); continue; }
            Way y = ways.get(r.id);
            if (y == null) ways.put(r.id, y = new Way());
            if (y.goal == null || !want.equals(y.leg) && !want.equals(y.goal)) { y.goal = want; y.leg = null; y.fails = 0; y.since = 0; y.x = s.getX(); y.z = s.getZ(); }
            if (s.getTarget() != null && s.getTarget().isAlive()) { y.x = s.getX(); y.z = s.getZ(); y.since = 0; continue; }
            if (y.climb > 0) continue;
            double d = Math.hypot(y.goal.getX() + 0.5 - s.getX(), y.goal.getZ() + 0.5 - s.getZ());
            if (d < 24 && y.fails == 0) { if (!want.equals(y.goal)) set(s, y.goal); y.leg = y.goal; }
            y.since++;
            boolean there = y.leg == null || Math.hypot(y.leg.getX() - s.getX(), y.leg.getZ() - s.getZ()) < 5;
            if (!there && y.since >= 3) {
                if (Math.hypot(s.getX() - y.x, s.getZ() - y.z) < 2.5) y.fails++; else if (y.since > 8) y.fails = 0;
                y.x = s.getX(); y.z = s.getZ(); y.since = 0;
                there = y.fails > 0;
            }
            if (!there || d < 4 || looked >= 24) continue;
            looked++;
            leg(w, s, y, d);
        }
    }

    private static void leg(ServerWorld w, PathAwareEntity s, Way y, double d) {
        double a = Math.atan2(y.goal.getZ() + 0.5 - s.getZ(), y.goal.getX() + 0.5 - s.getX()), far = Math.min(d, y.fails > 3 ? 12 : 20);
        BlockPos wet = null;
        for (int i = Math.min(y.fails / 2, 4); i < TURNS.length; i++) {
            double b = a + TURNS[i] * ((s.getId() & 1) == 0 ? 1 : -1);
            int x = (int) Math.floor(s.getX() + Math.cos(b) * far), z = (int) Math.floor(s.getZ() + Math.sin(b) * far);
            if (!w.isChunkLoaded(new BlockPos(x, 64, z))) continue;
            BlockPos p = DowWorld.surface(w, x, z);
            if (!w.getFluidState(p).isEmpty() || !w.getFluidState(p.down()).isEmpty()) { if (wet == null) wet = p; if (!s.isTouchingWater() && !(s instanceof VehicleEntity v && Heavy.glides(v))) continue; }
            Path q = s.getNavigation().findPathTo(p, 1);
            if (q == null || q.getEnd() == null || q.getLength() < 2) continue;
            BlockPos e = q.getEnd().getBlockPos();
            if (!q.reachesTarget() && Math.hypot(e.getX() - s.getX(), e.getZ() - s.getZ()) < far * 0.45) continue;
            go(s, y, q.reachesTarget() ? p : e, q);
            return;
        }
        y.fails++;
        if (y.fails >= 4 && y.fails < 14 && s instanceof WarriorEntity) { y.climb = 100; y.cx = s.getX(); y.cz = s.getZ(); climbing.add(s.getUuid()); return; }
        if (s instanceof VehicleEntity && y.fails >= 3 && y.fails % 3 != 0) { y.since = 0; s.getNavigation().stop(); s.getMoveControl().moveTo(y.goal.getX() + 0.5, s.getY(), y.goal.getZ() + 0.5, 1); return; }
        if (wet != null) { go(s, y, wet, null); if (y.fails < 14) return; }
        // truly walled in and nobody looks: a few blocks on
        if (y.fails > 8 && w.getPlayers().stream().noneMatch(p -> p.squaredDistanceTo(s) < 28 * 28)) {
            BlockPos p = DowWorld.surface(w, (int) Math.floor(s.getX() + Math.cos(a) * Math.min(d, 9)), (int) Math.floor(s.getZ() + Math.sin(a) * Math.min(d, 9)));
            s.requestTeleport(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            y.leg = null;
            y.fails = 0;
        }
    }

    /** In armour through water at a walking pace, instead of Minecraft's crawl. */
    private static void swim(ServerWorld w) {
        for (Map.Entry<UUID, Way> e : ways.entrySet()) {
            Way y = e.getValue();
            if (y.climb > 0 || !(w.getEntity(e.getKey()) instanceof WarriorEntity s) || !s.isTouchingWater() || s.hasVehicle()) continue;
            double x, z;
            if (s.getTarget() != null) { if (s.distanceTo(s.getTarget()) < 14) continue; x = s.getTarget().getX(); z = s.getTarget().getZ(); }
            else if (y.leg != null) { x = y.leg.getX() + 0.5; z = y.leg.getZ() + 0.5; } else continue;
            double dx = x - s.getX(), dz = z - s.getZ(), d = Math.hypot(dx, dz);
            if (d < 2) continue;
            // the swarm is at home in any water
            double v = gg.dowcraft.apoc.tech.Stock.race(s.faction()).equals("tyranids") ? 0.32 : 0.17;
            if (v > 0.2) s.setAir(s.getMaxAir());
            s.setVelocity(dx / d * v, s.horizontalCollision ? 0.32 : Math.max(s.getVelocity().y, 0.02), dz / d * v);
            s.velocityModified = true;
        }
    }

    private static final java.util.Set<UUID> climbing = new java.util.HashSet<>();

    /** Up and down steep hillsides by hand, straight on. Only on natural ground: nobody climbs over your walls. */
    private static void scramble(ServerWorld w) {
        for (var it = climbing.iterator(); it.hasNext(); ) {
            UUID id = it.next();
            Way y = ways.get(id);
            if (y == null || !(w.getEntity(id) instanceof WarriorEntity s) || !s.isAlive() || s.hasVehicle() || y.climb <= 0) { if (y != null) y.climb = 0; it.remove(); continue; }
            y.climb--;
            double dx = y.goal.getX() + 0.5 - s.getX(), dz = y.goal.getZ() + 0.5 - s.getZ(), d = Math.max(0.1, Math.hypot(dx, dz));
            boolean far = Math.hypot(s.getX() - y.cx, s.getZ() - y.cz) > 14 && s.isOnGround();
            if (d < 4 || far || s.getTarget() != null || y.climb == 0) { if (far) y.fails = 0; y.climb = 0; y.leg = null; y.since = 0; y.x = s.getX(); y.z = s.getZ(); it.remove(); continue; }
            dx /= d; dz /= d;
            s.getNavigation().stop();
            s.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
            double r = s.getWidth() / 2 + 0.45, up = s.getVelocity().y;
            BlockPos at = BlockPos.ofFloored(s.getX() + dx * r, s.getY() + 0.1, s.getZ() + dz * r), head = at.up(), top = at.up(2);
            boolean wall = !w.getBlockState(at).getCollisionShape(w, at).isEmpty() || !w.getBlockState(head).getCollisionShape(w, head).isEmpty() || s.horizontalCollision;
            if (wall) {
                if (!natural(w, at) || !natural(w, head) || !natural(w, top)) { y.climb = 0; y.fails = 14; it.remove(); continue; }
                up = 0.3;
            } else if (s.isTouchingWater()) up = 0.1;
            s.setVelocity(dx * 0.22, Math.max(-0.35, up), dz * 0.22);
            s.velocityModified = true;
            s.fallDistance = 0;
        }
    }

    private static boolean natural(ServerWorld w, BlockPos p) {
        var b = w.getBlockState(p);
        return b.getCollisionShape(w, p).isEmpty() || b.isIn(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || b.isIn(BlockTags.LOGS) || b.isIn(BlockTags.LEAVES) || b.isIn(BlockTags.SNOW) || b.isIn(BlockTags.ICE) || b.isIn(BlockTags.BASE_STONE_NETHER) || b.isIn(BlockTags.COAL_ORES) || b.isIn(BlockTags.IRON_ORES);
    }

    private static void go(PathAwareEntity s, Way y, BlockPos p, Path q) {
        y.leg = p;
        y.x = s.getX(); y.z = s.getZ(); y.since = 0;
        set(s, p);
        s.getNavigation().stop();
        if (q != null) s.getNavigation().startMovingAlong(q, 1.1); else s.getNavigation().startMovingTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.1);
    }
}
