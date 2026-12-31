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

@Mixin(value = Sheets.PartRow.class, remap = false)
public abstract class PartRowMixin {
    @Shadow @Final private String id;
    @Shadow @Final private String ebps;

    @Inject(method = "cost", at = @At("RETURN"), cancellable = true)
    private void apoc$cost(CallbackInfoReturnable<Map<String, Integer>> cir) { cir.setReturnValue(Costs.of(cir.getReturnValue(), id, ebps)); }

    @Inject(method = "trains", at = @At("RETURN"), cancellable = true)
    private void apoc$trains(CallbackInfoReturnable<java.util.List<String>> cir) { cir.setReturnValue(gg.dowcraft.apoc.files.UaUnits.trains(id, cir.getReturnValue())); }

    @Inject(method = "model", at = @At("RETURN"), cancellable = true)
    private void apoc$model(CallbackInfoReturnable<Sheets.PartModel> cir) {
        Sheets.PartModel m = cir.getReturnValue();
        if (m == null || !m.visLayers().equals("ua")) return;
        var l = gg.dowcraft.apoc.files.UaUnits.look(ebps, -1, -1, java.util.List.of());
        cir.setReturnValue(new Sheets.PartModel(m.model(), l.vis(), l.idle() == null ? "-" : l.idle(), m.hide()));
    }
}
