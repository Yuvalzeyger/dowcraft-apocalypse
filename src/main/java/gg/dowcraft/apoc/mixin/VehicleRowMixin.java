package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.net.Costs;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Sheets.VehicleRow.class, remap = false)
public abstract class VehicleRowMixin {
    @Shadow @Final private String id;
    @Shadow @Final private String ebps;

    @Inject(method = "cost", at = @At("RETURN"), cancellable = true)
    private void apoc$cost(CallbackInfoReturnable<Map<String, Integer>> cir) { cir.setReturnValue(Costs.of(cir.getReturnValue(), id, ebps)); }

    @Inject(method = "visLayers", at = @At("RETURN"), cancellable = true)
    private void apoc$layers(CallbackInfoReturnable<String> cir) {
        if ("ua".equals(cir.getReturnValue())) cir.setReturnValue(gg.dowcraft.apoc.files.UaUnits.look(ebps, -1, -1, java.util.List.of()).vis());
    }
}
