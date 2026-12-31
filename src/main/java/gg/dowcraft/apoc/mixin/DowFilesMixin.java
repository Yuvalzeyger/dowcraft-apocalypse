package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.files.ApocConfig;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.dow.DowFiles;
import java.util.Locale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** UA's own files, laid over Dawn of War's the way the game itself does it. */
@Mixin(value = DowFiles.class, remap = false)
public abstract class DowFilesMixin {
    /** UA's file wins. Models only when the unit came from UA, because the mod's own rows describe the game's version. */
    @Unique
    private static boolean apoc$first(String p) {
        if (!ApocConfig.uaUnits) return false;
        return p.startsWith("attrib/ebps/") || p.startsWith("attrib/weapon/") || p.startsWith("sound/speech/") || p.startsWith("art/") && (!p.endsWith(".whm") || UaUnits.ours(p));
    }

    @Inject(method = "read", at = @At("HEAD"), cancellable = true)
    private static void apoc$ua(String path, CallbackInfoReturnable<byte[]> cir) {
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!apoc$first(p)) return;
        byte[] b = UaFiles.own(p);
        if (b == null && p.endsWith(".rtx")) b = UaFiles.own(p.substring(0, p.length() - 4) + ".rsh");
        if (b != null) cir.setReturnValue(b);
    }

    @Inject(method = "read", at = @At("RETURN"), cancellable = true)
    private static void apoc$rest(String path, CallbackInfoReturnable<byte[]> cir) {
        if (cir.getReturnValue() != null) return;
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (p.startsWith("sound/music/") || p.startsWith("art/")) cir.setReturnValue(UaFiles.own(p));
    }

    @Inject(method = "exists", at = @At("RETURN"), cancellable = true)
    private static void apoc$exists(String path, CallbackInfoReturnable<Boolean> cir) {
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!cir.getReturnValue() && ApocConfig.uaUnits && (p.startsWith("attrib/") || p.startsWith("art/")) && UaFiles.has(p)) cir.setReturnValue(true);
    }

    @Inject(method = "text", at = @At("RETURN"), cancellable = true)
    private static void apoc$text(String id, CallbackInfoReturnable<String> cir) {
        if (id == null || !id.startsWith("$") || cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) return;
        String t = UaFiles.ownText(id);
        if (t != null) cir.setReturnValue(t);
    }

    /** The colours of UA's new races lie loose in its folder. */
    @Inject(method = "list", at = @At("RETURN"), cancellable = true)
    private static void apoc$list(String path, CallbackInfoReturnable<java.util.List<String>> cir) {
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (ApocConfig.uaUnits && p.startsWith("sound/speech/")) {
            // UA adds its lines to the game's own
            java.util.Set<String> all = new java.util.TreeSet<>(UaFiles.folder(p));
            if (cir.getReturnValue() != null) for (String x : cir.getReturnValue()) all.add(x.replace('\\', '/').toLowerCase(Locale.ROOT));
            all.removeIf(x -> !x.endsWith(".fda"));
            cir.setReturnValue(new java.util.ArrayList<>(all));
            return;
        }
        if (!ApocConfig.uaUnits || !p.startsWith("art/team_colours/") || cir.getReturnValue() != null && !cir.getReturnValue().isEmpty()) return;
        cir.setReturnValue(UaFiles.folder(p));
    }
}
