package gg.dowcraft.apoc.mixin;

import gg.dowcraft.client.DowPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Items an army has no picture of its own for (an Ork turret, a Necron barracks) get that army's closest one instead of a purple square. */
@Mixin(value = DowPack.class, remap = false)
public abstract class DowPackMixin {
    @Shadow private static byte[] make(String path) { throw new AssertionError(); }

    /** Pictures of UA's researches: "dow/tech/" and then where the icon is. */
    @Inject(method = "make", at = @At("HEAD"), cancellable = true)
    private static void apoc$tech(String path, CallbackInfoReturnable<byte[]> cir) {
        if (!path.startsWith("dow/tech/")) return;
        gg.dowcraft.dow.Img i = gg.dowcraft.dow.DowTex.icon("art/ui/ingame/" + path.substring(9) + ".tga");
        cir.setReturnValue(i == null ? null : i.png());
    }

    @Inject(method = "make", at = @At("RETURN"), cancellable = true)
    private static void apoc$closest(String path, CallbackInfoReturnable<byte[]> cir) {
        if (cir.getReturnValue() != null) return;
        String[] s = path.split("/");
        if (s.length != 4 || !s[0].equals("dow")) return;
        String at = "dow/" + s[1] + "/" + s[2] + "/";
        String other = s[1].equals("grenade") && s[3].equals("1") ? "0"
                : !s[1].equals("part") ? null
                : s[3].equals("turret") ? "listening_post" : s[3].equals("listening_post") || s[3].equals("barracks") || s[3].equals("generator") ? "hq" : null;
        if (other != null) cir.setReturnValue(make(at + other));
    }
}
