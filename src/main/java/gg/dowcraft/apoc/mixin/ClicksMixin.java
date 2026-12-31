package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.client.PlanTool;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While you plan, clicks mark and draw instead of hitting and placing. */
@Mixin(value = MinecraftClient.class, priority = 500)
public abstract class ClicksMixin {
    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void apoc$use(CallbackInfo ci) { if (PlanTool.use()) ci.cancel(); }

    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void apoc$attack(CallbackInfoReturnable<Boolean> cir) { if (PlanTool.attack()) cir.setReturnValue(false); }

    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void apoc$hold(boolean on, CallbackInfo ci) { if (PlanTool.active()) ci.cancel(); }
}
