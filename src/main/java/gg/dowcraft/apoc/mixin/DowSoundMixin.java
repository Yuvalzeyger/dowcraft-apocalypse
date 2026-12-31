package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.client.MusicBox;
import gg.dowcraft.client.DowCraftClient;
import gg.dowcraft.client.DowSound;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = DowSound.class, remap = false)
public abstract class DowSoundMixin {
    @Shadow private static String musicId;

    /** The mod knows one song per race. We answer with another each time, and with any track a rule asks for by name. */
    @ModifyExpressionValue(method = "music", at = @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets;music(Ljava/lang/String;)Lgg/dowcraft/Sheets$MusicRow;"))
    private static Sheets.MusicRow apoc$song(Sheets.MusicRow row, @Local(argsOnly = true) String id) {
        String f = row == null ? MusicBox.file(id) : MusicBox.pick(id);
        return f == null ? row : new Sheets.MusicRow(id, row == null ? "track" : row.kind(), row == null ? "-" : row.faction(), f);
    }

    @Shadow private static long nextTheme;

    @Inject(method = "music(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private static void apoc$where(String id, CallbackInfo ci) {
        if (id != null && id.endsWith(".theme") && !MusicBox.ours()) ci.cancel();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void apoc$explore(MinecraftClient c, CallbackInfo ci) {
        if (c.world == null || DowCraftClient.myFaction < 0) return;
        MusicBox.look(c);
        if (MusicBox.ours()) { if (musicId == null && nextTheme == Long.MAX_VALUE) nextTheme = System.currentTimeMillis() + 3000; }
        // away from home the song may end by itself; no new one starts
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private static void apoc$battle(MinecraftClient c, CallbackInfo ci) {
        if (DowCraftClient.myFaction < 0 || !MusicBox.startsFight(c)) return;
        if (musicId != null && !musicId.endsWith(".theme")) return;
        DowSound.music(Sheets.FACTIONS.get(DowCraftClient.myFaction).id() + ".theme");
    }

    /** Every unit speaks with the voice UA's file gives it. */
    @ModifyReturnValue(method = "voiceOf", at = @At("RETURN"))
    private static Sheets.VoiceRow apoc$voice(Sheets.VoiceRow row, @Local(argsOnly = true) net.minecraft.entity.Entity e) { return gg.dowcraft.apoc.client.Voice.row(e, row); }

    @ModifyExpressionValue(method = "voice", at = @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets;speech(Ljava/lang/String;)Ljava/lang/String;"))
    private static String apoc$event(String speech, @Local(argsOnly = true) net.minecraft.entity.Entity e, @Local(argsOnly = true) String event) { return gg.dowcraft.apoc.client.Voice.folder(e, event, speech); }

    /** No line for this: the nearest thing UA has. */
    @ModifyExpressionValue(method = "voice", at = @At(value = "INVOKE", target = "Lgg/dowcraft/client/DowSound;files(Ljava/lang/String;)Ljava/util/List;"))
    private static java.util.List<String> apoc$files(java.util.List<String> l, @Local(argsOnly = true) net.minecraft.entity.Entity e, @Local(argsOnly = true) String event) { return l.isEmpty() ? gg.dowcraft.apoc.client.Voice.others(e, event) : l; }
}
