package gg.dowcraft.apoc.mixin;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Newcomers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DowData.Faction.class, remap = false)
public abstract class FactionMixin {
    @Shadow @Final private Sheets.FactionRow row;

    /** The game's own files have no names for UA's new races. */
    @Inject(method = "name", at = @At("HEAD"), cancellable = true)
    private void apoc$name(CallbackInfoReturnable<String> cir) { String n = Newcomers.name(row.id()); if (n != null) cir.setReturnValue(gg.dowcraft.apoc.files.Twins.second(row.index()) ? n + " II" : n); }

    @Inject(method = "name", at = @At("RETURN"), cancellable = true)
    private void apoc$second(CallbackInfoReturnable<String> cir) { if (gg.dowcraft.apoc.files.Twins.second(row.index())) cir.setReturnValue(cir.getReturnValue() + " II"); }
}
