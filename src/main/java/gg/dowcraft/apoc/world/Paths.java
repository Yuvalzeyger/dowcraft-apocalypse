package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;

/** Where troops will not walk (lava, fire: T49), and how they follow you through a portal (T48). */
public final class Paths {
    /** Where each player stood a second ago, and in which world: the place he left when he steps through a portal. */
    private static final Map<UUID, Vec3d> stood = new HashMap<>();
    private static final Map<UUID, ServerWorld> in = new HashMap<>();
    private record Trip(ServerPlayerEntity p, List<Entity> who, long at) {}
    private static final List<Trip> trips = new ArrayList<>();

    private Paths() {}

    public static void clear() { stood.clear(); in.clear(); trips.clear(); }

    /** An entity comes into the world: soldiers, workers and ground vehicles learn that lava and fire are no way. */
    public static void fit(Entity e) {
        if (!(e instanceof MobEntity m) || !(e instanceof WarriorEntity || e instanceof WorkerEntity || e instanceof VehicleEntity)) return;
        int f = e instanceof WarriorEntity w ? w.faction() : e instanceof WorkerEntity k ? k.faction() : ((VehicleEntity) e).faction();
        // Daemons don't burn; skimmers fly over
        if (f >= 0 && f < Sheets.FACTIONS.size() && Sheets.FACTIONS.get(f).id().equals("daemons")) return;
        if (e instanceof VehicleEntity v && v.row() != null && Heavy.water(v.row().ebps()) == 2) return;
        m.setPathfindingPenalty(PathNodeType.LAVA, -1);
        m.setPathfindingPenalty(PathNodeType.DAMAGE_FIRE, -1);
        m.setPathfindingPenalty(PathNodeType.DANGER_FIRE, 16);
        m.setPathfindingPenalty(PathNodeType.DAMAGE_OTHER, -1);
        m.setPathfindingPenalty(PathNodeType.DANGER_OTHER, 8);
        m.setPathfindingPenalty(PathNodeType.POWDER_SNOW, -1);
    }

    /** Once a second: who stands in lava walks out the nearest way. */
    public static void lava(LivingEntity e) {
        if (!e.isInLava() || !(e instanceof MobEntity m) || !(e.getWorld() instanceof ServerWorld w)) return;
        BlockPos at = e.getBlockPos(), best = null;
        for (BlockPos p : BlockPos.iterateOutwards(at, 8, 3, 8)) {
            if (!w.getFluidState(p).isEmpty() || !w.getBlockState(p).isAir() || !w.getBlockState(p.down()).isOpaque() || w.getFluidState(p.down()).isIn(FluidTags.LAVA)) continue;
            best = p.toImmutable();
            break;
        }
        // no path starts in lava: he wades straight for the bank
        if (best == null) return;
        // no path starts in lava and wading is too slow: he scrambles for the bank
        Vec3d go = Vec3d.ofBottomCenter(best).subtract(e.getPos());
        double far = Math.max(0.1, go.horizontalLength());
        e.setVelocity(go.x / far * 0.45, 0.42, go.z / far * 0.45);
        e.velocityModified = true;
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) { stood.put(p.getUuid(), p.getPos()); in.put(p.getUuid(), p.getServerWorld()); detect(p); }
        long now = s.getTicks();
        for (Trip t : new ArrayList<>(trips)) {
            if (now < t.at) continue;
            trips.remove(t);
            if (!t.p.isAlive() || t.p.isRemoved()) continue;
            ServerWorld to = t.p.getServerWorld();
            int n = 0;
            for (Entity e : t.who) {
                if (!e.isAlive() || e.getWorld() == to) continue;
                BlockPos spot = free(to, t.p.getBlockPos(), n);
                e.teleportTo(new TeleportTarget(to, Vec3d.ofBottomCenter(spot), Vec3d.ZERO, e.getYaw(), e.getPitch(), TeleportTarget.NO_OP));
                n++;
            }
            if (n > 0) t.p.sendMessage(Text.literal(n + (n == 1 ? " of yours" : " of yours") + " followed you through.").formatted(Formatting.GREEN), false);
        }
    }

    /** T50: a shimmer only he sees, on enemy mines and hidden enemy units within his detection range; his own side's mines within 32 blocks. */
    private static void detect(ServerPlayerEntity p) {
        double far = Match.settings().get(WorldOption.DETECT);
        int f = gg.dowcraft.world.DowWorld.playerFaction(p);
        if (far <= 0 || f < 0 || p.isSpectator()) return;
        if (Match.mul(f, "keen_sight_radius_modifier", "", null) > 1) far *= 1.5;
        ServerWorld w = p.getServerWorld();
        for (var e : gg.dowcraft.apoc.ai.Architect.minesNear(p.getBlockPos(), 32).entrySet()) {
            boolean ours = e.getValue() == f || Teams.allied(e.getValue(), f);
            BlockPos q = e.getKey();
            if (!ours && !q.isWithinDistance(p.getBlockPos(), far)) continue;
            w.spawnParticles(p, new net.minecraft.particle.DustParticleEffect(ours ? new org.joml.Vector3f(0.2f, 1f, 0.2f) : new org.joml.Vector3f(1f, 0.15f, 0.1f), 1.2f), true, q.getX() + 0.5, q.getY() + 0.15, q.getZ() + 0.5, 3, 0.15, 0.02, 0.15, 0);
        }
        double r = far;
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, p.getBoundingBox().expand(r), x -> x.isAlive() && x != p && (x.isInvisible() || gg.dowcraft.apoc.kit.Buffs.hidden(x.getUuid())))) {
            Census.Rec rec = Census.get(e.getUuid());
            int g = rec != null ? rec.faction : e instanceof ServerPlayerEntity q ? gg.dowcraft.world.DowWorld.playerFaction(q) : -1;
            if (g < 0 || g == f || Teams.allied(g, f)) continue;
            w.spawnParticles(p, ParticleTypes_WITCH, true, e.getX(), e.getY() + e.getHeight() * 0.5, e.getZ(), 4, e.getWidth() * 0.3, e.getHeight() * 0.3, e.getWidth() * 0.3, 0);
        }
    }

    private static final net.minecraft.particle.SimpleParticleType ParticleTypes_WITCH = net.minecraft.particle.ParticleTypes.WITCH;

    /** A free place two high beside him. */
    private static BlockPos free(ServerWorld w, BlockPos at, int n) {
        int i = 0;
        for (BlockPos p : BlockPos.iterateOutwards(at, 6, 2, 6)) {
            if (p.equals(at) || !w.getBlockState(p).isAir() || !w.getBlockState(p.up()).isAir() || !w.getBlockState(p.down()).isOpaque()) continue;
            if (i++ >= n) return p.toImmutable();
        }
        return at;
    }

    /** He stepped into another world: his own soldiers, workers and vehicles that stood within 24 blocks of him come along three seconds later. */
    public static void crossed(ServerPlayerEntity p, ServerWorld from, ServerWorld to) {
        if (Match.server() == null || !Match.settings().on(WorldOption.PORTAL_FOLLOW)) return;
        Vec3d was = stood.get(p.getUuid());
        if (was == null || in.get(p.getUuid()) != from) return;
        boolean tanks = Match.settings().on(WorldOption.PORTAL_TANKS);
        List<Entity> who = new ArrayList<>();
        for (Census.Rec r : Census.all()) {
            if (r.live == null || !p.getUuid().equals(r.owner) || r.kind == Census.Kind.BUILDING || r.live.getWorld() != from || r.live.squaredDistanceTo(was) > 24 * 24) continue;
            if (!tanks && (r.live.getWidth() > 2 || r.live.getHeight() > 3)) continue;
            who.add(r.live);
        }
        if (!who.isEmpty()) trips.add(new Trip(p, who, p.getServer().getTicks() + 60));
    }
}
