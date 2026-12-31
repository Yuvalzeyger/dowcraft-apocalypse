package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.dowcraft.entity.VehicleEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Guns that shoot far (40 blocks and more) reach further from above and less far from below. */
@Mixin(targets = "gg.dowcraft.entity.VehicleEntity$FightGoal", remap = false)
public abstract class ArtilleryMixin {
    @Shadow @Final VehicleEntity this$0;

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Vehicle;shotRange()F", remap = false), remap = true)
    private float apoc$height(float range) { return gg.dowcraft.apoc.world.Elements.reach(this$0, range); }
}
