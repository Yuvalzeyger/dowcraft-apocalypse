package gg.dowcraft.apoc.mixin;

import gg.dowcraft.dow.DowTex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** A few of UA's icon names are written with a backslash or end twice in .tga. */
@Mixin(value = DowTex.class, remap = false)
public abstract class DowTexMixin {
    @ModifyVariable(method = "icon", at = @At("HEAD"), argsOnly = true)
    private static String apoc$path(String p) { return p == null ? null : p.replace('\\', '/').replace(".tga.tga", ".tga"); }
}
