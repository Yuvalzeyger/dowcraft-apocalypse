package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import gg.dowcraft.DowData;
import gg.dowcraft.apoc.tech.Tech;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;

/** Units and buildings can also need one of UA's researches. */
@Mixin(value = DowData.class, remap = false)
public abstract class DowDataMixin {
    @WrapMethod(method = "missing")
    private static List<String> apoc$tech(String race, List<String> needs, Set<String> built, int tier, Operation<List<String>> old) {
        List<String> plain = Tech.plain(needs);
        List<String> l = old.call(race, plain, built, tier);
        if (plain == needs) return l;
        l = new ArrayList<>(l);
        l.addAll(Tech.missing(race, needs, built, tier));
        return l;
    }

    /** The mod takes three times every price. The bank counts UA's own numbers now, so the price is the price. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "triple", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private static void apoc$once(java.util.Map<String, Integer> m, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<java.util.Map<String, Integer>> cir) { cir.setReturnValue(m); }
}
