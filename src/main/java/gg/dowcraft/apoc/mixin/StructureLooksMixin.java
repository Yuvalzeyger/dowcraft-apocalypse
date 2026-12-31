package gg.dowcraft.apoc.mixin;

import gg.dowcraft.entity.StructureEntity;
import net.minecraft.client.render.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A Monolith whose fortress is out there isn't drawn. */
@Mixin(targets = "gg.dowcraft.client.ModelRenderers$Structure")
public abstract class StructureLooksMixin {
    @Inject(method = "shouldRender(Lgg/dowcraft/entity/StructureEntity;Lnet/minecraft/client/render/Frustum;DDD)Z", at = @At("HEAD"), cancellable = true)
    private void apoc$asleep(StructureEntity s, Frustum f, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) { if (gg.dowcraft.apoc.kit.Fortress.asleep(s)) cir.setReturnValue(false); }
}
