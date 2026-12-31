package gg.dowcraft.apoc.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

/** Hold the key, move the mouse to an order, let go. It is for the squads picked in the army panel, or for all who are near you. */
final class WheelScreen extends Screen {
    private static final String[][] ALL = {{"Go where I look", "look"}, {"Attack", "attack"}, {"Take point", "point"}, {"Scatter", "scatter"}, {"To base", "base"}, {"Get in", "board"}, {"Hold here", "hold"}, {"Follow me", "follow"}};
    private final KeyBinding key;

    WheelScreen(KeyBinding key) { super(Text.literal("Orders")); this.key = key; }

    @Override public boolean shouldPause() { return false; }
    @Override public void renderBackground(DrawContext d, int mx, int my, float t) {}
    @Override protected void applyBlur(float t) {}

    private int at(double mx, double my) {
        double x = mx - width / 2.0, y = my - height / 2.0;
        return Math.hypot(x, y) < 18 ? -1 : Math.floorMod((int) Math.round((Math.toDegrees(Math.atan2(y, x)) + 90) / 45), 8);
    }

    private static boolean held(KeyBinding k) {
        InputUtil.Key c = net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.getBoundKeyOf(k);
        long w = MinecraftClient.getInstance().getWindow().getHandle();
        return c.getCategory() == InputUtil.Type.MOUSE ? org.lwjgl.glfw.GLFW.glfwGetMouseButton(w, c.getCode()) == 1 : InputUtil.isKeyPressed(w, c.getCode());
    }

    private void go() {
        double s = client.getWindow().getScaleFactor();
        int i = at(client.mouse.getX() / s, client.mouse.getY() / s);
        close();
        if (i >= 0) ArmyScreen.quick(ALL[i][1]);
    }

    @Override public void tick() { if (!Boolean.getBoolean("apoc.shots") && !held(key)) go(); }
    @Override public boolean keyReleased(int k, int s, int m) { if (key.matchesKey(k, s)) { go(); return true; } return super.keyReleased(k, s, m); }
    @Override public boolean mouseClicked(double x, double y, int b) { go(); return true; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        int cx = width / 2, cy = height / 2, on = at(mx, my), r = Math.min(80, height / 2 - 30);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45 - 90);
            int w = 92, h = 18, x = cx + (int) (Math.cos(a) * (r + 34)) - w / 2, y = cy + (int) (Math.sin(a) * r) - h / 2;
            d.fill(x, y, x + w, y + h, i == on ? 0xE0905010 : 0xB0181818);
            d.drawBorder(x, y, w, h, i == on ? 0xFFFFD040 : 0xFF505050);
            d.drawCenteredTextWithShadow(textRenderer, ALL[i][0], x + w / 2, y + 5, i == on ? 0xFFFFFF : 0xC0C0C0);
        }
        d.drawCenteredTextWithShadow(textRenderer, ArmyScreen.many(), cx, cy - 4, 0xFFFFFF);
    }

}
