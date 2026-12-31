package gg.dowcraft.apoc.mixin;

import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An empty hand showed the arm of your Minecraft skin, whoever you play. */
@Mixin(HeldItemRenderer.class)
public abstract class ArmMixin {
    @Inject(method = "renderArmHoldingItem", at = @At("HEAD"), cancellable = true)
    private void apoc$noArm(MatrixStack m, VertexConsumerProvider v, int light, float equip, float swing, Arm arm, CallbackInfo ci) { if (gg.dowcraft.client.DowCraftClient.myFaction >= 0) ci.cancel(); }
}
