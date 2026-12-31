package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Titans and other superheavies use all their weapons (T57). The base mod fires one gun of a vehicle; UA gives a titan several.
 * Once a second every further ranged weapon of UA's file fires at its own target (the nearest enemies, one each), and its feet
 * or fists hit what stands under it. Rule TITAN_GUNS.
 */
public final class Titans {
    private Titans() {}

    private static final java.util.Map<java.util.UUID, Long> loaded = new java.util.HashMap<>();
    private static final java.util.Map<String, float[]> shells = new java.util.concurrent.ConcurrentHashMap<>();

    /** {seconds to reload, nearest it can hit} of a UA weapon. */
    private static float[] shell(String weapon) {
        return shells.computeIfAbsent(weapon, k -> {
            try { byte[] b = gg.dowcraft.apoc.files.UaFiles.read("attrib/weapon/" + k + ".rgd"); if (b != null) { var r = gg.dowcraft.dow.Rgd.parse(b); return new float[] {Math.max(1, r.num(6, "reload_time")), Math.max(0, r.num(10, "min_range"))}; } } catch (RuntimeException ignored) {}
            return new float[] {6, 10};
        });
    }

    /**
     * Buildings that are guns in UA (the Basilisk Magnus) and are not turrets here. UA's own numbers: the reload time between shells
     * (6.9 s for the Magnus; one a minute when the pace of the war is slowed), the damage of that many seconds of fire, the blast radius,
     * the nearest it can hit. Reach: the rule "Longest gun range". The shell digs a crater under the rule BLAST_BLOCKS.
     */
    private static void emplacements(MinecraftServer s) {
        if (!Scale.on()) return;
        long now = s.getOverworld().getTime();
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.BUILDING || !(r.live instanceof StructureEntity b) || !b.isAlive() || !b.built() || b.isWall() || b.row() == null || b.row().kind().equals("turret") || !(b.getWorld() instanceof ServerWorld w)) continue;
            if (loaded.getOrDefault(b.getUuid(), 0L) > now) continue;
            Scale.Arm arm = null;
            for (Scale.Arm a : Scale.all(b.row().ebps())) if (!a.melee() && a.perSecond() > 0 && a.range() >= 20 && (arm == null || a.range() > arm.range())) arm = a;
            if (arm == null) continue;
            float[] k = shell(arm.name());
            // its add-ons, bought under Research in its menu: Apocalypse Rounds = three times the damage (UA's number);
            // the Built In Location Device = the gun's whole reach (without it the crew only finds targets at half of it: my reading, UA gives it a targeting ability)
            float rounds = 1;
            boolean locator = false;
            if (b.owner() != null) { java.util.Set<String> have = gg.dowcraft.apoc.tech.Tech.of(b.owner()); for (var i : gg.dowcraft.apoc.tech.Tech.every(b.row().faction())) if (i.addon() && i.at().contains(b.row().id()) && have.contains(i.id())) { String n = i.name().toLowerCase(java.util.Locale.ROOT); if (n.contains("round")) rounds = 3; if (n.contains("locat")) locator = true; } }
            double far = Math.max(24, Scale.reach(b.row().ebps(), 24) * (locator || b.owner() == null ? 1 : 0.5)), least = Math.max(k[1], b.getWidth() / 2 + 6);
            LivingEntity foe = null;
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, Box.of(b.getPos(), far * 2, 160, far * 2), e -> e.isAlive() && e != b && b.isEnemy(e) && !gg.dowcraft.apoc.world.Stealth.unseen(e.getUuid()))) {
                double d = e.squaredDistanceTo(b);
                if (d < least * least || d > far * far) continue;
                if (foe == null || d < foe.squaredDistanceTo(b)) foe = e;
            }
            if (foe == null) continue;
            double reload = Match.settings().pace() > 1 ? 60 : k[0];
            loaded.put(b.getUuid(), now + (long) (reload * 20));
            Vec3d at = foe.getPos();
            double blast = Math.max(2, Math.min(gg.dowcraft.apoc.kit.Cast.blastReach(), arm.blast()));
            w.playSound(null, b.getBlockPos(), SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.HOSTILE, 4f, 0.5f);
            w.spawnParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, b.getX(), b.getY() + b.getHeight(), b.getZ(), 20, 0.6, 0.6, 0.6, 0.05);
            w.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 1, at.z, (int) Math.max(2, blast / 2), blast / 3, 1, blast / 3, 0);
            w.playSound(null, BlockPos.ofFloored(at), SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.HOSTILE, 6f, 0.6f);
            for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, Box.of(at, blast * 2, blast * 2, blast * 2), e -> e.isAlive() && b.isEnemy(e) && e.squaredDistanceTo(at) <= blast * blast)) {
                // UA: the edge of the blast still does 30%
                float n = Scale.one(arm, e) * k[0] * rounds * (float) Math.max(0.3, 1 - 0.7 * Math.sqrt(e.squaredDistanceTo(at)) / blast);
                if (n <= 0) continue;
                e.timeUntilRegen = 0;
                Scale.fixed = n;
                try { e.damage(w.getDamageSources().mobAttack(b), n); } finally { Scale.fixed = -1; }
            }
            gg.dowcraft.apoc.world.Craters.blow(w, at, blast);
        }
    }

    public static void tick(MinecraftServer s) {
        emplacements(s);
        if (!Match.settings().on(WorldOption.TITAN_GUNS)) return;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (!(r.live instanceof VehicleEntity v) || !v.isAlive() || v.row() == null || !(v.getWorld() instanceof ServerWorld w)) continue;
            int step = step(v);
            boolean big = Heavy.superheavy(v.row().ebps());
            if (!big && step == 0) continue;
            List<Scale.Arm> arms = Scale.armsAt(v.row().ebps(), step), plain = Scale.all(v.row().ebps());
            if (arms.size() < 2 && step == 0) continue;
            List<LivingEntity> foes = w.getEntitiesByClass(LivingEntity.class, Box.of(v.getPos(), 128, 60, 128), e -> e.isAlive() && e != v && v.isEnemy(e));
            if (foes.isEmpty()) continue;
            foes.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(v)));
            boolean first = true;
            int fired = 0, next = 1;
            for (Scale.Arm arm : arms) {
                if (arm.perSecond() <= 0) continue;
                if (arm.melee()) {
                    // what stands under it
                    for (LivingEntity e : foes) if (!(e instanceof StructureEntity) && e.squaredDistanceTo(v) < Math.pow(v.getWidth() / 2 + 3, 2)) { hit(w, v, e, arm); e.takeKnockback(1.2, v.getX() - e.getX(), v.getZ() - e.getZ()); }
                    continue;
                }
                // the first gun is the one the vehicle fires itself; once upgraded, what the better gun does on top is added here
                float share = 1;
                if (first) { first = false; if (step == 0 || plain.isEmpty() || arm.perSecond() <= plain.get(0).perSecond()) continue; share = 1 - plain.get(0).perSecond() / arm.perSecond(); }
                // an ordinary vehicle only fires what its upgrades added
                if (!big && share == 1 && plain.stream().anyMatch(x -> x.name().equals(arm.name()))) continue;
                if (fired >= 4) break;
                double far = Math.min(60, Math.max(20, arm.range() * 0.85));
                LivingEntity foe = null;
                for (int i = 0; i < foes.size() && foe == null; i++) { LivingEntity e = foes.get((next + i) % foes.size()); if (e.squaredDistanceTo(v) < far * far) { foe = e; next = (next + i + 1) % foes.size(); } }
                if (foe == null) continue;
                hit(w, v, foe, arm, share);
                // every gun of a titan knocks blocks out where it lands (slider DESTROY_TITAN)
                gg.dowcraft.apoc.world.Siege.impact(w, foe.getPos().add(0, 0.5, 0), new gg.dowcraft.apoc.world.Siege.Gun(Math.min(900, 40 + arm.perSecond() * 0.4f), Math.max(1.5f, Math.min(6, arm.blast()))), v.faction(), big ? Match.settings().get(WorldOption.DESTROY_TITAN) : Match.settings().get(WorldOption.DESTROY_SHELLS));
                Vec3d a = v.getPos().add(0, v.getHeight() * 0.7, 0), b = foe.getPos().add(0, foe.getHeight() * 0.6, 0), d = b.subtract(a).normalize();
                for (double i = 2; i < a.distanceTo(b); i += 2) w.spawnParticles(ParticleTypes.CRIT, a.x + d.x * i, a.y + d.y * i, a.z + d.z * i, 1, 0, 0, 0, 0);
                fired++;
            }
            if (fired > 0 && w.getTime() % 40 < 20) w.playSound(null, v.getBlockPos(), SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.HOSTILE, 1.2f, 0.6f);
        }
    }

    /** Squad spaces of this vehicle that hold a dropper (kept on the vehicle itself). */
    public static int droppers(VehicleEntity v) { for (String s : v.getCommandTags()) if (s.startsWith("apoc_drop_")) try { return Integer.parseInt(s.substring(10)); } catch (NumberFormatException e) { return 0; } return 0; }
    public static void droppers(VehicleEntity v, int n) { v.getCommandTags().removeIf(s -> s.startsWith("apoc_drop_")); if (n > 0) v.addCommandTag("apoc_drop_" + n); }

    /** How many times this vehicle's weapons were upgraded (kept on the vehicle itself). */
    public static int step(VehicleEntity v) { for (String t : v.getCommandTags()) if (t.startsWith("apoc_guns_")) try { return Integer.parseInt(t.substring(10)); } catch (NumberFormatException e) { return 0; } return 0; }

    /** The next weapon upgrade of a titan or relic vehicle, at UA's price. */
    public static String upgrade(net.minecraft.server.network.ServerPlayerEntity p, VehicleEntity v) {
        if (v.row() == null) return "It has no weapon upgrades.";
        int now = step(v), most = Scale.steps(v.row().ebps());
        if (now >= most) return most == 0 ? "It has no weapon upgrades in UA." : "It carries its best weapons already.";
        double[] c = Scale.upgradePrice(v.row().ebps(), now + 1);
        gg.dowcraft.world.DowState st = gg.dowcraft.world.DowWorld.state(p.getServer());
        gg.dowcraft.world.DowState.Choice ch = st.choices.get(p.getUuid());
        if (!p.isCreative()) {
            if (ch == null || ch.bankReq < c[0] || ch.bankPow < c[1]) return "The next weapons cost " + (int) c[0] + " Requisition and " + (int) c[1] + " Power.";
            ch.bankReq -= (int) c[0]; ch.bankPow -= (int) c[1]; st.markDirty();
        }
        v.getCommandTags().removeIf(t -> t.startsWith("apoc_guns_"));
        v.addCommandTag("apoc_guns_" + (now + 1));
        StringBuilder b = new StringBuilder();
        for (Scale.Arm a : Scale.armsAt(v.row().ebps(), now + 1)) b.append(a.name().replace('_', ' ')).append(", ");
        return "Upgrade " + (now + 1) + " of " + most + ". It now carries: " + b.substring(0, Math.max(0, b.length() - 2)) + ".";
    }

    private static final java.util.Map<String, Long> ready = new java.util.HashMap<>();

    private static int picked(VehicleEntity v) { for (String t : v.getCommandTags()) if (t.startsWith("apoc_sel_")) try { return Integer.parseInt(t.substring(9)); } catch (NumberFormatException e) { return 0; } return 0; }

    /** The driver's other guns: everything after the main gun. "next" picks the next one, "fire" shoots the picked one where he looks. */
    public static void second(net.minecraft.server.network.ServerPlayerEntity p, VehicleEntity v, boolean fire) {
        if (v.row() == null || !(v.getWorld() instanceof ServerWorld w)) return;
        List<Scale.Arm> guns = new ArrayList<>();
        for (Scale.Arm a : Scale.armsAt(v.row().ebps(), step(v))) if (!a.melee() && a.perSecond() > 0) guns.add(a);
        if (guns.size() < 2) { if (!fire) p.sendMessage(net.minecraft.text.Text.literal("It has one gun: click to fire it."), true); return; }
        guns.remove(0);
        int at = Math.floorMod(picked(v), guns.size());
        if (!fire) {
            at = (at + 1) % guns.size();
            v.getCommandTags().removeIf(t -> t.startsWith("apoc_sel_"));
            v.addCommandTag("apoc_sel_" + at);
            p.sendMessage(net.minecraft.text.Text.literal("Second weapon: " + guns.get(at).name().replace('_', ' ') + " (" + (at + 1) + " of " + guns.size() + "). Right-click fires it.").formatted(net.minecraft.util.Formatting.GOLD), true);
            return;
        }
        Scale.Arm arm = guns.get(at);
        String key = v.getUuid() + "|" + at;
        long now = w.getTime(), free = ready.getOrDefault(key, 0L);
        if (free > now) { p.sendMessage(net.minecraft.text.Text.literal(arm.name().replace('_', ' ') + ": loading, " + String.format(java.util.Locale.ROOT, "%.1f", (free - now) / 20.0) + " s").formatted(net.minecraft.util.Formatting.YELLOW), true); return; }
        float reload = shell(arm.name())[0];
        double far = Math.max(16, Math.min(Match.settings().get(WorldOption.ARTILLERY), arm.range() * 0.85));
        Vec3d eye = p.getEyePos(), dir = p.getRotationVec(1), end = eye.add(dir.multiply(far));
        net.minecraft.util.hit.HitResult block = w.raycast(new net.minecraft.world.RaycastContext(eye, end, net.minecraft.world.RaycastContext.ShapeType.COLLIDER, net.minecraft.world.RaycastContext.FluidHandling.NONE, p));
        Vec3d stop = block.getType() == net.minecraft.util.hit.HitResult.Type.MISS ? end : block.getPos();
        net.minecraft.util.hit.EntityHitResult eh = net.minecraft.entity.projectile.ProjectileUtil.raycast(p, eye, stop, new Box(eye, stop).expand(1.5), e -> e instanceof LivingEntity && e.isAlive() && e != v && e != p && !v.hasPassenger(e), eye.squaredDistanceTo(stop));
        Vec3d at2 = eh != null ? eh.getPos() : stop;
        ready.put(key, now + (long) (reload * 20));
        Vec3d from = v.getPos().add(0, v.getHeight() * 0.7, 0), way = at2.subtract(from).normalize();
        for (double i = 2; i < from.distanceTo(at2); i += 1.5) w.spawnParticles(ParticleTypes.CRIT, from.x + way.x * i, from.y + way.y * i, from.z + way.z * i, 1, 0, 0, 0, 0);
        w.playSound(null, v.getBlockPos(), SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.4f, 0.7f);
        gg.dowcraft.apoc.files.Flash.fired(w, from, way, v);
        double blast = Math.min(8, arm.blast());
        if (blast >= 1.2) { for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, Box.of(at2, blast * 2, blast * 2, blast * 2), e -> e.isAlive() && e != v && e != p && e.squaredDistanceTo(at2) <= blast * blast && (v.isEnemy(e) || Match.settings().on(WorldOption.FRIENDLY_FIRE)))) hit(w, v, e, arm, reload * (float) Math.max(0.3, 1 - 0.7 * Math.sqrt(e.squaredDistanceTo(at2)) / blast)); w.spawnParticles(ParticleTypes.EXPLOSION, at2.x, at2.y + 0.5, at2.z, 3, blast / 3, 0.3, blast / 3, 0); }
        else if (eh != null && eh.getEntity() instanceof LivingEntity foe) hit(w, v, foe, arm, reload);
        gg.dowcraft.apoc.world.Siege.impact(w, at2, new gg.dowcraft.apoc.world.Siege.Gun(Math.min(900, 40 + arm.perSecond() * 0.4f), Math.max(1.5f, Math.min(6, arm.blast()))), v.faction(), gg.dowcraft.apoc.world.Siege.times(v));
        gg.dowcraft.apoc.files.Impacts.landed(w, at2, arm.name(), eh == null ? null : eh.getEntity());
        p.sendMessage(net.minecraft.text.Text.literal(arm.name().replace('_', ' ') + " fired. Loaded again in " + String.format(java.util.Locale.ROOT, "%.1f", reload) + " s").formatted(net.minecraft.util.Formatting.GREEN), true);
    }

    private static void hit(ServerWorld w, VehicleEntity v, LivingEntity foe, Scale.Arm arm) { hit(w, v, foe, arm, 1); }

    private static void hit(ServerWorld w, VehicleEntity v, LivingEntity foe, Scale.Arm arm, float share) {
        float n = Scale.one(arm, foe) * share;
        if (n <= 0) return;
        foe.timeUntilRegen = 0;
        Scale.fixed = n;
        try { foe.damage(w.getDamageSources().mobAttack(v), n); } finally { Scale.fixed = -1; }
    }
}
