package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import gg.dowcraft.item.Ammo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Ammo.class, remap = false)
public abstract class AmmoMixin {
    @ModifyReturnValue(method = "spec(Lgg/dowcraft/Sheets$RoleRow;I)Lgg/dowcraft/item/Ammo$Spec;", at = @At("RETURN"))
    private static Ammo.Spec apoc$more(Ammo.Spec s, gg.dowcraft.Sheets.RoleRow row, int up) { return gg.dowcraft.apoc.kit.Guns.magazine(s, row, up); }
}
