package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.entity.VehicleEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Skimmers glide over water and amphibious hulls swim on it. */
@Mixin(LivingEntity.class)
public abstract class WaterMixin {
    @Inject(method = "canWalkOnFluid", at = @At("HEAD"), cancellable = true)
    private void apoc$glide(FluidState f, CallbackInfoReturnable<Boolean> cir) { if ((Object) this instanceof VehicleEntity v && f.isIn(FluidTags.WATER) && Heavy.glides(v)) cir.setReturnValue(true); }

    @Inject(method = "tick", at = @At("TAIL"))
    private void apoc$float(CallbackInfo ci) { if ((Object) this instanceof VehicleEntity v) Heavy.afloat(v); }
}
