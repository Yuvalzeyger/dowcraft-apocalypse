package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.world.Scale;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = DowData.Vehicle.class, remap = false)
public abstract class ScaleVehicleMixin {
    @Shadow @Final private Sheets.VehicleRow row;

    @ModifyReturnValue(method = "mcHealth", at = @At("RETURN"))
    private float apoc$health(float old) { float n = Scale.health(row.ebps()); return n > 0 ? n : old; }

    @ModifyReturnValue(method = "shotRange", at = @At("RETURN"))
    private float apoc$reach(float old) { return Scale.reach(row.ebps(), old); }
}
