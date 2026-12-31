package gg.dowcraft.apoc.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A commander can have hundreds of health. Rows of hearts would fill the screen, so past three rows it becomes one bar with a number. */
@Mixin(InGameHud.class)
public abstract class HeartsMixin {
    private static final float MANY = 60;

    @Inject(method = "renderHealthBar", at = @At("HEAD"), cancellable = true)
    private void apoc$bar(DrawContext d, PlayerEntity p, int x, int y, int lines, int regen, float max, int last, int health, int absorb, boolean blink, CallbackInfo ci) {
        if (max <= MANY) return;
        float h = Math.max(0, p.getHealth()), a = p.getAbsorptionAmount();
        d.fill(x, y, x + 81, y + 9, 0xFF000000);
        d.fill(x + 1, y + 1, x + 80, y + 8, blink ? 0xFF6A2020 : 0xFF3A1010);
        int w = Math.round(79 * Math.min(1, h / max));
        d.fill(x + 1, y + 1, x + 1 + w, y + 8, 0xFFD01818);
        d.fill(x + 1, y + 1, x + 1 + w, y + 3, 0xFFFF5A5A);
        String s = (int) Math.ceil(h) + (a > 0 ? "+" + (int) Math.ceil(a) : "") + " / " + (int) Math.ceil(max);
        var t = MinecraftClient.getInstance().textRenderer;
        d.drawTextWithShadow(t, s, x + 41 - t.getWidth(s) / 2, y + 1, 0xFFFFFF);
        ci.cancel();
    }

    @ModifyVariable(method = "renderArmor", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private static int apoc$low(int rows, DrawContext d, PlayerEntity p) { return p.getMaxHealth() > MANY ? 1 : rows; }
}
