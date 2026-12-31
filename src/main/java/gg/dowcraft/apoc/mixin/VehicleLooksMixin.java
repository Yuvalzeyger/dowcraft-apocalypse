package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Sizes;
import gg.dowcraft.entity.VehicleEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "gg.dowcraft.client.ModelRenderers$Vehicle")
public abstract class VehicleLooksMixin {
    @Inject(method = "render(Lgg/dowcraft/entity/VehicleEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;push()V", ordinal = 0, shift = At.Shift.AFTER))
    private void apoc$size(VehicleEntity e, float yaw, float delta, MatrixStack m, VertexConsumerProvider v, int light, CallbackInfo ci) { m.scale(Sizes.DRAW, Sizes.DRAW, Sizes.DRAW); }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lgg/dowcraft/entity/VehicleEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
        at = @At(value = "INVOKE", target = "Lgg/dowcraft/client/DowModels;draw(Lgg/dowcraft/client/DowModels$Look;Lgg/dowcraft/dow/Whm$Anim;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;II)Z", remap = true))
    private boolean apoc$steps(gg.dowcraft.client.DowModels.Look look, gg.dowcraft.dow.Whm.Anim a, float t, MatrixStack m, VertexConsumerProvider v, int light, int over, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> op,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) VehicleEntity e, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 1) float delta) {
        a = gg.dowcraft.apoc.client.Stride.clip(e, look, a);
        return op.call(look, a, gg.dowcraft.apoc.client.Stride.phase(e, look, a, delta, t), m, v, light, over);
    }
}
