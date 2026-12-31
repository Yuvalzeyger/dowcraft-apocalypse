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

@Mixin(value = Sheets.RoleRow.class, remap = false)
public abstract class RoleRowMixin {
    @Shadow @Final private String id;
    @Shadow @Final private String ebps;

    @Inject(method = "cost", at = @At("RETURN"), cancellable = true)
    private void apoc$cost(CallbackInfoReturnable<Map<String, Integer>> cir) { Map<String, Integer> c = Costs.of(cir.getReturnValue(), id, ebps); cir.setReturnValue(gg.dowcraft.apoc.world.Match.server() == null || apoc$size(squadStart) == squadStart ? c : apoc$less(c)); }

    @Shadow @Final private int squadStart;

    @org.spongepowered.asm.mixin.Unique
    private static int apoc$size(int n) { double k = gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.SMALL_SQUADS); return k >= 1 ? n : Math.max(1, (int) Math.round(n * k)); }

    @org.spongepowered.asm.mixin.Unique
    private Map<String, Integer> apoc$less(Map<String, Integer> c) {
        Map<String, Integer> m = new java.util.LinkedHashMap<>(c);
        m.replaceAll((k, v) -> Math.max(1, Math.round(v * apoc$size(squadStart) / (float) squadStart)));
        return m;
    }

    /** The rule for smaller squads. */
    @Inject(method = "squadStart", at = @At("RETURN"), cancellable = true)
    private void apoc$fewer(CallbackInfoReturnable<Integer> cir) { if (gg.dowcraft.apoc.world.Match.server() != null) cir.setReturnValue(apoc$size(cir.getReturnValue())); }

    /** Research can make squads bigger. */
    @Inject(method = "squadMax", at = @At("RETURN"), cancellable = true)
    private void apoc$bigger(CallbackInfoReturnable<Integer> cir) {
        if (gg.dowcraft.apoc.world.Match.server() == null) return;
        int f = gg.dowcraft.apoc.files.UaUnits.factionOf(id), n = cir.getReturnValue();
        String ebp = gg.dowcraft.apoc.files.Blueprints.base(ebps);
        double most = n;
        for (String s : gg.dowcraft.apoc.files.Blueprints.squadsOf(ebp)) most = Math.max(most, gg.dowcraft.apoc.rules.Mods.get(f, "max_troopers_squad_modifier", n, s));
        cir.setReturnValue(apoc$size((int) Math.min(24, Math.round(most))));
    }
}
