package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Sizes;
import gg.dowcraft.client.DowModels;
import gg.dowcraft.client.ModelRenderers;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A metre is a block: soldiers and workers. The player's own body stays the size of a player. */
@Mixin(value = ModelRenderers.class, remap = false)
public abstract class ModelRenderersMixin {
    @Inject(method = "drawLiving", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;push()V", shift = At.Shift.AFTER, remap = true))
    private static void apoc$size(LivingEntity e, DowModels.Look look, boolean firing, boolean flying, float delta, MatrixStack m, VertexConsumerProvider v, int light, CallbackInfoReturnable<Boolean> cir) {
        if (!(e instanceof PlayerEntity)) m.scale(Sizes.DRAW, Sizes.DRAW, Sizes.DRAW);
    }

    @Inject(method = "vehicleTop", at = @At("RETURN"), cancellable = true)
    private static void apoc$top(CallbackInfoReturnable<Float> cir) { cir.setReturnValue(cir.getReturnValue() * Sizes.DRAW); }
}
