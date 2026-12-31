package gg.dowcraft.apoc.mixin;

import net.minecraft.server.PlayerManager;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No "joined the game" and "left the game" for enemy commanders. */
@Mixin(PlayerManager.class)
public abstract class HushMixin {
    @Inject(method = "broadcast(Lnet/minecraft/text/Text;Z)V", at = @At("HEAD"), cancellable = true)
    private void apoc$hush(Text t, boolean overlay, CallbackInfo ci) {
        if (gg.dowcraft.apoc.ai.Avatar.quiet && t.getContent() instanceof TranslatableTextContent c && c.getKey().startsWith("multiplayer.player.")) ci.cancel();
    }
}
