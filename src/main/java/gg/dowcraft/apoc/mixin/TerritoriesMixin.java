package gg.dowcraft.apoc.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The mod makes everything dearer for an army with little land. UA has one price for everybody. */
@Mixin(targets = "gg.dowcraft.world.Territories", remap = false)
public abstract class TerritoriesMixin {
    @Inject(method = "priceFactor", at = @At("HEAD"), cancellable = true)
    private static void apoc$one(CallbackInfoReturnable<Float> cir) { cir.setReturnValue(1f); }
}
