package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Vehicles that teleport, by UA's squad_jump_ext: Monoliths, Obelisks, Pylons. Necron infantry marked "teleport_summon" can step out beside a Restored Monolith. */
public final class Warp {
    /** far in blocks (a metre is a block), setup and land in seconds, again: seconds until the charge is back, need: share of health it takes. */
    public record Leap(double far, double setup, double land, double again, double need, double low, double high, double radius, boolean summon) {}
    private static final class Run { LivingEntity who; BlockPos to, goal; int left, still; Leap l; boolean gone; }

    private static final Leap NONE = new Leap(0, 0, 0, 0, 0, 0, 0, 0, false);
    private static final Map<String, Leap> leaps = new ConcurrentHashMap<>();
    private static final Map<String, Long> ready = new HashMap<>();
    private static final List<Run> runs = new ArrayList<>();

    private Warp() {}

    public static void clear() { ready.clear(); runs.clear(); }

    /** What UA's file says, or null when this unit can't teleport. */
    public static Leap of(String ebps) {
        if (ebps == null) return null;
        Leap l = leaps.computeIfAbsent(ebps, k -> {
            Leap best = NONE;
            for (String q : Blueprints.squadsOf(Blueprints.base(k))) {
                if (q.matches(".*(_sp|dxp3|illusion).*")) continue;
                byte[] b = null;
                for (String f : UaFiles.list("attrib/sbps/races/")) if (f.endsWith("/" + q + ".rgd")) { b = UaFiles.read(f); break; }
                if (b == null) continue;
                Rgd r = Rgd.parse(b);
                String e = "squad_jump_ext", a = "screaming_jets_area_effect";
                double cost = r.num(0, e, "charge_jump_cost_max");
                if (!r.bool(e, "teleport") || cost <= 0 || r.num(0, e, "jump_distance_max") <= best.far) continue;
                best = new Leap(r.num(0, e, "jump_distance_max"), r.num(0, e, "setup_time"), r.num(0, e, "breakdown_time"), cost / Math.max(0.1, r.num(1, e, "charge_regeneration")), r.num(0, e, "required_health_fraction"),
                    r.num(0, e, a, "weapon_damage", "armour_damage", "min_damage"), r.num(0, e, a, "weapon_damage", "armour_damage", "max_damage"), r.num(0, e, a, "area_effect_information", "radius"), r.bool(e, "teleport_summon"));
            }
            return best;
        });
        return l == NONE ? null : l;
    }

    public static Leap of(LivingEntity x) {
        if (x instanceof VehicleEntity v) return v.row() == null || v.row().kind().equals("air") ? null : of(v.row().ebps());
        return x instanceof WarriorEntity w && w.baseRole() != null ? of(w.baseRole().row().ebps()) : null;
    }

    private static String key(LivingEntity x) { return Hold.team(x); }
    public static boolean busy(LivingEntity x) { return runs.stream().anyMatch(r -> r.who == x); }

    /** Why it can't go now, or null. */
    private static String stops(LivingEntity x, Leap l) {
        if (busy(x)) return "It is on its way already.";
        if (x.getHealth() < x.getMaxHealth() * l.need) return "Too damaged to teleport: it takes " + Math.round(l.need * 100) + "% of its health.";
        long wait = ready.getOrDefault(key(x), 0L) - x.getWorld().getTime();
        return wait > 0 ? "It can teleport again in " + (wait / 20 + 1) + " s." : null;
    }

    /** Null when it goes, or the reason why not. */
    public static String start(LivingEntity x, BlockPos to) {
        Leap l = of(x);
        if (l == null) return "These can't teleport.";
        if (!(x.getWorld() instanceof ServerWorld w)) return "";
        String no = stops(x, l);
        if (no != null) return no;
        if (Math.hypot(to.getX() - x.getX(), to.getZ() - x.getZ()) > l.far + 1) return "Too far: " + (int) l.far + " blocks at most.";
        if (!w.isChunkLoaded(to)) return "That land is not in reach.";
        if (x instanceof VehicleEntity && blocked(w, to, x)) return "A building stands there.";
        begin(x, l, to);
        ready.put(key(x), w.getTime() + (long) (l.again * 20));
        return null;
    }

    private static boolean blocked(ServerWorld w, BlockPos to, LivingEntity x) {
        double r = x.getWidth() / 2;
        return !w.getEntitiesByClass(StructureEntity.class, new Box(to).expand(30, 12, 30), s -> s.isAlive() && !Fortress.asleep(s) && Math.abs(s.getX() - to.getX()) < s.footprint() / 2 + r && Math.abs(s.getZ() - to.getZ()) < s.footprint() / 2 + r).isEmpty();
    }

    private static void begin(LivingEntity x, Leap l, BlockPos to) {
        Run r = new Run();
        r.who = x; r.l = l; r.to = to; r.left = Math.max(1, (int) (l.setup * 20)); r.still = (int) (l.land * 20);
        if (x instanceof VehicleEntity v) { r.goal = v.orderPos(); v.order(null, null); }
        runs.add(r);
        x.getWorld().playSound(null, x.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.NEUTRAL, 1.6f, 0.6f);
    }

    /** Necron squads step out beside the fortress closest to them. */
    static String call(List<Census.Rec> squad, VehicleEntity fort) {
        LivingEntity first = squad.stream().map(r -> r.live).filter(e -> e instanceof WarriorEntity).findFirst().orElse(null);
        if (first == null) return "They are too far away.";
        Leap l = of(first);
        if (l == null || !l.summon) return "These can't teleport.";
        String no = stops(first, l);
        if (no != null) return no;
        if (first.distanceTo(fort) > l.far) return "Too far: " + (int) l.far + " blocks at most.";
        int i = 0;
        for (Census.Rec r : squad) if (r.live instanceof WarriorEntity m) begin(m, l, Fortress.beside((ServerWorld) fort.getWorld(), fort, i++));
        ready.put(key(first), first.getWorld().getTime() + (long) (l.again * 20));
        return null;
    }

    /** The army panel: vehicles go where you look, Necron infantry comes out beside the fortress nearest to that spot. */
    public static String order(ServerPlayerEntity p, List<List<Census.Rec>> picked) {
        HitResult h = p.raycast(192, 1, false);
        Vec3d at = h.getType() == HitResult.Type.MISS ? p.getPos() : h.getPos();
        VehicleEntity fort = Fortress.nearest(p, at.x, at.z);
        int ok = 0, k = 0;
        String why = "None of these can teleport.";
        for (var q : picked) {
            LivingEntity x = q.get(0).live;
            Leap l = x == null ? null : of(x);
            if (l == null) continue;
            String no;
            if (x instanceof VehicleEntity) no = h.getType() == HitResult.Type.MISS ? "Look at the ground where they should land." : start(x, BlockPos.ofFloored(at.x + k++ * 9, at.y, at.z));
            else if (!l.summon) continue;
            else no = fort == null ? "They need a Restored Monolith to come out at." : call(q, fort);
            if (no == null) ok++; else why = no;
        }
        return ok == 0 ? why : ok + (ok == 1 ? " squad is" : " squads are") + " teleporting.";
    }

    /** The driver's X key. */
    public static boolean drive(ServerPlayerEntity p) {
        if (!(p.getVehicle() instanceof VehicleEntity v) || of(v) == null) return false;
        HitResult h = p.raycast(of(v).far + 10, 1, false);
        String no = "Aim at the ground where it should land, up to " + (int) of(v).far + " blocks away.";
        if (h.getType() != HitResult.Type.MISS) no = start(v, BlockPos.ofFloored(h.getPos()));
        p.sendMessage(Text.literal(no == null ? "Teleporting..." : no).formatted(no == null ? Formatting.GREEN : Formatting.YELLOW), true);
        return true;
    }

    /** Every tick. */
    public static void tick() {
        for (Run r : new ArrayList<>(runs)) {
            LivingEntity x = r.who;
            if (x.isRemoved() || !x.isAlive() || !(x.getWorld() instanceof ServerWorld w)) { runs.remove(r); continue; }
            x.setVelocity(0, Math.min(0, x.getVelocity().y), 0);
            if (x instanceof net.minecraft.entity.mob.MobEntity m) m.getNavigation().stop();
            if (!r.gone) {
                double a = w.getTime() * 0.4, d = x.getWidth() / 2 + 0.6;
                if (w.getTime() % 2 == 0) for (int i = 0; i < (x instanceof VehicleEntity ? 6 : 1); i++) {
                    double t = a + i * Math.PI / 3, up = w.random.nextDouble() * x.getHeight();
                    w.spawnParticles(ParticleTypes.HAPPY_VILLAGER, x.getX() + Math.cos(t) * d, x.getY() + up, x.getZ() + Math.sin(t) * d, 1, 0, 0, 0, 0);
                    if (x instanceof VehicleEntity) w.spawnParticles(ParticleTypes.END_ROD, r.to.getX() + 0.5 + Math.cos(t) * d, r.to.getY() + 0.3 + up, r.to.getZ() + 0.5 + Math.sin(t) * d, 1, 0, 0, 0, 0.01);
                }
                if (--r.left > 0) continue;
                r.gone = true;
                w.spawnParticles(ParticleTypes.FLASH, x.getX(), x.getY() + x.getHeight() / 2, x.getZ(), 1, 0, 0, 0, 0);
                BlockPos at = x instanceof VehicleEntity ? DowWorld.surface(w, r.to.getX(), r.to.getZ()) : r.to;
                // under a roof or a cliff the surface is the wrong floor
                if (Math.abs(at.getY() - r.to.getY()) > 6) at = r.to;
                x.requestTeleport(at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5);
                x.fallDistance = 0;
                Mapped.halt(x.getUuid());
                w.spawnParticles(ParticleTypes.FLASH, x.getX(), x.getY() + x.getHeight() / 2, x.getZ(), 1, 0, 0, 0, 0);
                w.playSound(null, x.getBlockPos(), SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE, SoundCategory.NEUTRAL, 3, 0.5f);
                if (x instanceof WarriorEntity m && m.owner() != null) { m.clearFollow(); m.order(at, null); m.setHome(at); }
                if (r.l.high > 0) blast(w, x, x.getPos(), r.l.radius, r.l.low, r.l.high, 35);
                continue;
            }
            if (--r.still > 0) continue;
            runs.remove(r);
            // what it was told to do before still counts
            if (x instanceof VehicleEntity v && r.goal != null && v.orderPos() == null) v.order(r.goal, null);
        }
    }

    /** Hurts and throws back everybody around who isn't a friend. */
    static void blast(ServerWorld w, LivingEntity by, Vec3d at, double radius, double low, double high, double force) {
        int side = Siege.side(by);
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, Box.of(at, radius * 2, Math.min(20, radius * 2), radius * 2), e -> e != by && e.isAlive() && !e.isSpectator() && e.getRootVehicle() != by && !e.isInvulnerable())) {
            int f = Siege.side(e);
            if (f == side || f >= 0 && Teams.allied(f, side) || e.squaredDistanceTo(at) > radius * radius) continue;
            float d = Scale.ability(low + w.random.nextDouble() * Math.max(0, high - low)) / Math.max(1, Scale.toughness(e));
            e.timeUntilRegen = 0;
            if (d > 0.05f) e.damage(w.getDamageSources().indirectMagic(by, by), d);
            if (e instanceof StructureEntity || e instanceof VehicleEntity) continue;
            Vec3d away = e.getPos().subtract(at).multiply(1, 0, 1);
            away = away.lengthSquared() < 0.01 ? new Vec3d(1, 0, 0) : away.normalize();
            e.addVelocity(away.x * force / 45, 0.3 + force / 120, away.z * force / 45);
            e.velocityModified = true;
        }
    }

    /** Once a second: computer armies jump as UA's Monolith tactic does, above 80% health and with more than 50 metres to go. */
    public static void think() {
        for (Census.Rec c : Census.all()) {
            if (c.kind != Census.Kind.VEHICLE || c.owner != null || !(c.live instanceof VehicleEntity v) || !v.isAlive() || v.orderPos() == null) continue;
            Leap l = of(v);
            if (l == null || v.getHealth() < v.getMaxHealth() * Math.max(0.8, l.need) || stops(v, l) != null) continue;
            BlockPos g = v.orderPos();
            double dx = g.getX() - v.getX(), dz = g.getZ() - v.getZ(), d = Math.hypot(dx, dz);
            if (d < 50) continue;
            double k = Math.min(l.far - 2, d - 6) / d;
            int x = (int) (v.getX() + dx * k) + v.getRandom().nextInt(15) - 7, z = (int) (v.getZ() + dz * k) + v.getRandom().nextInt(15) - 7;
            ServerWorld w = (ServerWorld) v.getWorld();
            if (Math.hypot(x - v.getX(), z - v.getZ()) > l.far || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
            start(v, DowWorld.surface(w, x, z));
        }
    }
}
