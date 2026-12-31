package gg.dowcraft.apoc.mixin;

import gg.dowcraft.DowCraft;
import gg.dowcraft.apoc.client.ApocClient;
import gg.dowcraft.client.BankHud;
import gg.dowcraft.client.DowCraftClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Necrons know no Requisition: their corner of the screen shows Power alone. */
@Mixin(value = BankHud.class, remap = false)
public abstract class BankHudMixin {
    @Inject(method = "draw", at = @At("HEAD"), cancellable = true)
    private static void apoc$bones(DrawContext d, RenderTickCounter t, CallbackInfo ci) {
        if (!ApocClient.bones()) return;
        ci.cancel();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null || c.options.hudHidden || DowCraftClient.bankReq < 0 || c.getDebugHud().shouldShowDebugHud()) return;
        String p = String.valueOf(DowCraftClient.bankPow);
        int w = d.getScaledWindowWidth(), x = w - 28 - c.textRenderer.getWidth(p);
        d.fill(x - 3, 2, w - 2, 22, 0x88000000);
        d.drawItem(new ItemStack(DowCraft.POWER), x, 4);
        d.drawTextWithShadow(c.textRenderer, p, x + 18, 9, 0x80D0FF);
    }
}
