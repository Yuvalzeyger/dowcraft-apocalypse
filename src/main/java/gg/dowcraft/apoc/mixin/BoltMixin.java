package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Heat;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.entity.BoltEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shots from big guns take blocks out of what they hit. */
@Mixin(BoltEntity.class)
public abstract class BoltMixin {
    @Unique private Heat.Shot apoc$shot;

    @Unique private Heat.Shot apoc$heat() {
        if (apoc$shot == null) apoc$shot = Heat.of(((BoltEntity) (Object) this).getOwner());
        return apoc$shot;
    }

    @Inject(method = "spawn", at = @At("RETURN"), remap = false)
    private static void apoc$flash(net.minecraft.world.World w, net.minecraft.util.math.Vec3d at, net.minecraft.util.math.Vec3d dir, float damage, float range, int colour, net.minecraft.entity.Entity owner, int faction, CallbackInfo ci) {
        if (w instanceof ServerWorld s) gg.dowcraft.apoc.files.Flash.fired(s, at, dir, owner);
    }

    @Unique private int apoc$family = -1;

    /** 0 bolts and bullets, 1 las and other beams, 2 plasma, 3 missiles, 4 cannon shells, 5 shuriken and needles. */
    @Unique private static int apoc$familyOf(String weapon) {
        String n = weapon == null ? "" : weapon.toLowerCase(java.util.Locale.ROOT);
        if (n.matches(".*(missile|rocket|rokkit|launcher|krak|hunter_killer|torpedo).*")) return 3;
        if (n.matches(".*(plasma|blaster|starcannon|sunfury|burst_cannon|ion_|fusion).*")) return 2;
        if (n.matches(".*(las|lance|pulse|gauss|tesla|rail|beam|laser|prism|pulsar|volkite).*") && !n.contains("blast")) return 1;
        if (n.matches(".*(battle_cannon|earthshaker|mortar|basilisk|demolisher|lobba|kannon|vanquisher|shell|howitzer|artillery|siege).*")) return 4;
        if (n.matches(".*(shuriken|needle|splinter|sniper|flechette).*")) return 5;
        return 0;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void apoc$family(CallbackInfo ci) {
        BoltEntity b = (BoltEntity) (Object) this;
        if (!(b.getWorld() instanceof ServerWorld w) || !gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.WEAPON_FEEL)) return;
        if (apoc$family < 0) {
            apoc$family = apoc$familyOf(gg.dowcraft.apoc.world.Siege.weaponOf(b.getOwner()));
            double k = switch (apoc$family) { case 1 -> 2.2; case 2 -> 0.7; case 3 -> 0.55; case 4 -> 0.8; case 5 -> 1.4; default -> 1; };
            if (k != 1) { b.setVelocity(b.getVelocity().multiply(k)); b.velocityModified = true; }
        }
        switch (apoc$family) {
            case 1 -> w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, b.getX(), b.getY(), b.getZ(), 1, 0.02, 0.02, 0.02, 0);
            case 2 -> w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, b.getX(), b.getY(), b.getZ(), 2, 0.08, 0.08, 0.08, 0.005);
            case 3 -> { w.spawnParticles(ParticleTypes.SMOKE, b.getX(), b.getY(), b.getZ(), 3, 0.06, 0.06, 0.06, 0.01); w.spawnParticles(ParticleTypes.SMALL_FLAME, b.getX(), b.getY(), b.getZ(), 1, 0.02, 0.02, 0.02, 0); }
            case 4 -> w.spawnParticles(ParticleTypes.SMOKE, b.getX(), b.getY(), b.getZ(), 1, 0.05, 0.05, 0.05, 0.005);
            default -> {}
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void apoc$glow(CallbackInfo ci) {
        BoltEntity b = (BoltEntity) (Object) this;
        if (b.getWorld() instanceof ServerWorld w && apoc$heat().any()) w.spawnParticles(apoc$shot.flame() ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, b.getX(), b.getY(), b.getZ(), apoc$shot.flame() ? 6 : 2, 0.25, 0.2, 0.25, 0.03);
    }

    @Inject(method = "onCollision", at = @At("RETURN"))
    private void apoc$hit(HitResult hit, CallbackInfo ci) {
        BoltEntity b = (BoltEntity) (Object) this;
        if (!(b.getWorld() instanceof ServerWorld w)) return;
        // UA's own picture and sound of this weapon landing
        if (hit.getType() != HitResult.Type.MISS) gg.dowcraft.apoc.files.Impacts.landed(w, hit.getPos(), gg.dowcraft.apoc.world.Siege.weaponOf(b.getOwner()), hit instanceof net.minecraft.util.hit.EntityHitResult eh ? eh.getEntity() : null);
        if (hit.getType() != HitResult.Type.MISS && apoc$family == 2) w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, hit.getPos().x, hit.getPos().y, hit.getPos().z, 14, 0.3, 0.3, 0.3, 0.06);
        if (hit.getType() != HitResult.Type.MISS && apoc$family == 3) w.spawnParticles(ParticleTypes.EXPLOSION, hit.getPos().x, hit.getPos().y, hit.getPos().z, 2, 0.3, 0.3, 0.3, 0);
        if (hit.getType() != HitResult.Type.MISS) Siege.spark(w, hit.getPos(), b.getOwner(), hit instanceof net.minecraft.util.hit.EntityHitResult z ? z.getEntity() : null);
        gg.dowcraft.apoc.world.Scale.blast(w, hit.getPos(), b, hit instanceof net.minecraft.util.hit.EntityHitResult e ? e.getEntity() : null);
        if (apoc$heat().any() && Heat.hit(w, hit, b.getOwner(), apoc$shot)) return;
        Siege.Gun g = Siege.gunOf(b.getOwner());
        if (hit instanceof BlockHitResult h && hit.getType() == HitResult.Type.BLOCK) Siege.impact(w, h.getPos().offset(h.getSide(), -0.1), b.getOwner());
        else if (g.radius() > 0) Siege.impact(w, hit.getPos(), b.getOwner());
    }
}
