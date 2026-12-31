package gg.dowcraft.apoc.client;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/** Your soldier's abilities beside the hotbar, with their keys and the seconds until they are ready. */
final class KitHud {
    static Identifier icon(String i) { return Identifier.of("dowcraft", "textures/dow/tech/" + i.replaceAll("[^a-z0-9/._-]", "_") + ".png"); }

    private record Slot(String name, String icon, String need, int left, int full, boolean on) {}

    private static final int[] KEYS = {GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_N};
    private static final KeyBinding[] keys = new KeyBinding[3];
    private static List<Slot> slots = List.of();
    private static long heard;

    private KitHud() {}

    static void register() {
        for (int i = 0; i < 3; i++) keys[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.dowcraft_apocalypse.kit" + (i + 1), KEYS[i], "key.categories.dowcraft_apocalypse"));
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            for (int i = 0; i < 3; i++) while (keys[i].wasPressed()) if (c.player != null && c.currentScreen == null) {
                NbtCompound o = PlanTool.order("kit_use");
                o.putInt("n", i + 1 + (page(c) ? 4 : 0));
                PlanTool.ask(o);
            }
        });
        HudRenderCallback.EVENT.register((d, t) -> draw(d));
    }

    private static boolean page(MinecraftClient c) { return slots.size() > 4 && c.player.isSneaking(); }

    static void read(NbtCompound n) {
        List<Slot> l = new ArrayList<>();
        for (NbtElement e : n.getList("l", NbtElement.COMPOUND_TYPE)) { NbtCompound s = (NbtCompound) e; l.add(new Slot(s.getString("name"), s.getString("icon"), s.getString("wait"), s.getInt("left"), s.getInt("full"), s.getBoolean("on"))); }
        slots = l;
        heard = System.currentTimeMillis();
    }

    private static String key(int i, MinecraftClient c) {
        KeyBinding k = null;
        if (i > 0) k = keys[i - 1]; else for (KeyBinding x : c.options.allKeys) if (x.getTranslationKey().equals("key.dowcraft.ability")) k = x;
        String s = k == null ? "" : k.getBoundKeyLocalizedText().getString();
        return s.length() > 3 ? s.substring(0, 3) : s;
    }

    private static void draw(DrawContext d) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (slots.isEmpty() || c.player == null || c.options.hudHidden || c.player.isSpectator() || c.currentScreen != null && !(c.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)) return;
        int from = page(c) ? 4 : 0, n = Math.min(4, slots.size() - from), w = d.getScaledWindowWidth(), h = d.getScaledWindowHeight();
        int x = Math.max(2, w / 2 - 91 - 32 - n * 24), y = h - 23;
        int gone = (int) ((System.currentTimeMillis() - heard) / 1000);
        for (int i = 0; i < n; i++, x += 24) {
            Slot s = slots.get(from + i);
            int left = Math.max(0, s.left() - gone);
            boolean off = !s.need().isEmpty();
            d.fill(x, y, x + 22, y + 22, 0xA0000000);
            if (!s.icon().equals("-")) { if (off) d.setShaderColor(0.35f, 0.35f, 0.35f, 1); d.drawTexture(Identifier.of("dowcraft", "textures/dow/tech/" + s.icon().replaceAll("[^a-z0-9/._-]", "_") + ".png"), x + 1, y + 1, 0, 0, 20, 20, 20, 20); d.setShaderColor(1, 1, 1, 1); }
            else d.drawTextWithShadow(c.textRenderer, c.textRenderer.trimToWidth(s.name(), 20), x + 2, y + 7, 0xFFFFFF);
            if (left > 0) {
                int up = Math.min(20, 20 * left / Math.max(1, Math.max(left, s.full())));
                d.fill(x + 1, y + 21 - up, x + 21, y + 21, 0xB0000000);
                String t = left > 99 ? left / 60 + "m" : String.valueOf(left);
                d.drawTextWithShadow(c.textRenderer, t, x + 11 - c.textRenderer.getWidth(t) / 2, y + 7, 0xFFFFFF);
            }
            d.drawBorder(x, y, 22, 22, s.on() ? 0xFF60E060 : off ? 0xFF505050 : left > 0 ? 0xFF806030 : 0xFFD9A441);
            String k = (from > 0 ? "\u21E7" : "") + key(i, c);
            d.getMatrices().push();
            d.getMatrices().translate(0, 0, 200);
            d.drawTextWithShadow(c.textRenderer, k, x + 1, y - 8, off ? 0x707070 : 0xFFE0A0);
            d.getMatrices().pop();
        }
        if (slots.size() > 4 && from == 0) d.drawTextWithShadow(c.textRenderer, "+", x - 1, y + 7, 0xFFE0A0);
    }
}
