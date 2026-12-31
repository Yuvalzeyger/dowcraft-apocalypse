package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.net.Costs;
import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A new tier also takes blocks of the race. */
@Mixin(value = Sheets.TierRow.class, remap = false)
public abstract class TierRowMixin {
    @Shadow @Final private String faction;
    @Shadow @Final private int tier;

    @Inject(method = "cost", at = @At("RETURN"), cancellable = true)
    private void apoc$cost(CallbackInfoReturnable<Map<String, Integer>> cir) {
        cir.setReturnValue(gg.dowcraft.apoc.net.Prices.withMoney(gg.dowcraft.apoc.net.Prices.tier(faction, tier - 1), cir.getReturnValue()));
        if (!Costs.serving()) return;
        Map<String, Integer> b = Costs.tier(faction, tier);
        if (b.isEmpty()) return;
        Map<String, Integer> m = new HashMap<>(cir.getReturnValue());
        m.keySet().removeIf(k -> !k.startsWith("dowcraft:") && !b.containsKey(k));
        b.forEach(m::put);
        cir.setReturnValue(m);
    }
}
