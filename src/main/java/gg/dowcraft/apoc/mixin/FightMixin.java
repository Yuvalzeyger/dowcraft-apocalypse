package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.dowcraft.apoc.kit.Guns;
import gg.dowcraft.entity.WarriorEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Computer soldiers set up heavy guns, and fire at UA's pace. */
@Mixin(targets = "gg.dowcraft.entity.WarriorEntity$FightGoal")
public abstract class FightMixin {
    @Shadow(remap = false) @Final WarriorEntity this$0;

    @Inject(method = "tick", at = @At("HEAD"))
    private void apoc$setUp(CallbackInfo ci) {
        if (this$0.getTarget() == null) return;
        int n = Guns.hold(this$0, this$0.getTarget());
        if (n > 0 && ((ShotAccess) this$0).apoc$wait() < n) ((ShotAccess) this$0).apoc$wait(n);
    }

    /** UA's own sound of the gun is enough. */
    @com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;playSound(Lnet/minecraft/entity/player/PlayerEntity;DDDLnet/minecraft/sound/SoundEvent;Lnet/minecraft/sound/SoundCategory;FF)V"))
    private boolean apoc$quiet(net.minecraft.world.World w, net.minecraft.entity.player.PlayerEntity p, double x, double y, double z, net.minecraft.sound.SoundEvent s, net.minecraft.sound.SoundCategory c, float v, float h) { return !gg.dowcraft.apoc.files.Flash.loud(this$0); }

    @Inject(method = "tick", at = @At("RETURN"))
    private void apoc$stand(CallbackInfo ci) { if (Guns.stands(this$0)) this$0.getNavigation().stop(); }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Role;shotCooldown()I", remap = false))
    private int apoc$pace(int n) { return Guns.soldier(this$0, n); }

    @ModifyConstant(method = "tick", constant = @Constant(floatValue = 1.6f))
    private float apoc$slow(float n) { return Guns.brisk() ? 1 : n; }
}
