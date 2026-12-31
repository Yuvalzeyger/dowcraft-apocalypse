package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.world.Scale;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Soldiers get UA's health, on the scale where a marine is an enderman. */
@Mixin(value = DowData.Role.class, remap = false)
public abstract class ScaleMixin {
    @Shadow @Final private Sheets.RoleRow row;

    @ModifyReturnValue(method = "mcHealth", at = @At("RETURN"))
    private float apoc$health(float old) { float n = Scale.health(row.ebps()); return n > 0 ? n : old; }

    /** UA's own models show the weapons its animation files say. */
    @ModifyReturnValue(method = "visLayers", at = @At("RETURN"))
    private String apoc$layers(String old, int up, int blade) {
        return row.visLayers().equals("ua") ? gg.dowcraft.apoc.files.UaUnits.look(row.ebps(), up, blade, row.upgrades()).vis() : old;
    }
}
