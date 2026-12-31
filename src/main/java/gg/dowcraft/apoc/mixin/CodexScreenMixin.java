package gg.dowcraft.apoc.mixin;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mod's own codex describes its old rules. Ours reads UA's files. */
@Mixin(targets = "gg.dowcraft.client.CodexScreen")
public abstract class CodexScreenMixin {
    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private void apoc$ours(CallbackInfo ci) { ci.cancel(); MinecraftClient c = MinecraftClient.getInstance(); c.send(() -> c.setScreen(new gg.dowcraft.apoc.client.Codex())); }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void apoc$blank(net.minecraft.client.gui.DrawContext d, int x, int y, float t, CallbackInfo ci) { ci.cancel(); }
}
