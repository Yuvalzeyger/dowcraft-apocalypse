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

    @Inject(method = "tick", at = @At("HEAD"))
    private void apoc$glow(CallbackInfo ci) {
        BoltEntity b = (BoltEntity) (Object) this;
        if (b.getWorld() instanceof ServerWorld w && apoc$heat().any()) w.spawnParticles(apoc$shot.flame() ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, b.getX(), b.getY(), b.getZ(), apoc$shot.flame() ? 6 : 2, 0.25, 0.2, 0.25, 0.03);
    }

    @Inject(method = "onCollision", at = @At("RETURN"))
    private void apoc$hit(HitResult hit, CallbackInfo ci) {
        BoltEntity b = (BoltEntity) (Object) this;
        if (!(b.getWorld() instanceof ServerWorld w)) return;
        if (hit.getType() != HitResult.Type.MISS) Siege.spark(w, hit.getPos(), b.getOwner(), hit instanceof net.minecraft.util.hit.EntityHitResult z ? z.getEntity() : null);
        gg.dowcraft.apoc.world.Scale.blast(w, hit.getPos(), b, hit instanceof net.minecraft.util.hit.EntityHitResult e ? e.getEntity() : null);
        if (apoc$heat().any() && Heat.hit(w, hit, b.getOwner(), apoc$shot)) return;
        Siege.Gun g = Siege.gunOf(b.getOwner());
        if (hit instanceof BlockHitResult h && hit.getType() == HitResult.Type.BLOCK) Siege.impact(w, h.getPos().offset(h.getSide(), -0.1), b.getOwner());
        else if (g.radius() > 0) Siege.impact(w, hit.getPos(), b.getOwner());
    }
}
