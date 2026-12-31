package gg.dowcraft.apoc.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** One squad: its men on the left, everything you can do for it on the right. */
final class SquadScreen extends Screen {
    private NbtCompound n;
    private int age, scroll;

    private SquadScreen(NbtCompound n) { super(Text.literal(n.getString("name"))); this.n = n; }

    static void read(MinecraftClient c, NbtCompound t) {
        SquadScreen s = new SquadScreen(t);
        if (c.currentScreen instanceof SquadScreen o) { s.scroll = o.scroll; if (t.getString("said").isEmpty() && o.age < 80) t.putString("said", o.n.getString("said")); }
        c.setScreen(s);
    }

    private NbtList men() { return n.getList("l", NbtElement.COMPOUND_TYPE); }
    private NbtList can() { return n.getList("can", NbtElement.COMPOUND_TYPE); }
    private int left() { return Math.max(6, width / 2 - 190); }
    private int wide() { return Math.min(380, width - 12); }
    private int fits() { return Math.max(1, (height - 46 - 42) / 22); }

    private static void ask(int id, String what, String arg) {
        NbtCompound o = PlanTool.order("squad");
        o.putInt("id", id);
        o.putString("what", what);
        o.putString("arg", arg);
        PlanTool.ask(o);
    }

    @Override
    protected void init() {
        scroll = Math.max(0, Math.min(can().size() - fits(), scroll));
        int x = left() + 136, w = wide() - 136;
        for (int i = scroll; i < can().size() && i < scroll + fits(); i++) {
            NbtCompound o = can().getCompound(i);
            int r = o.getInt("req"), p = o.getInt("pow");
            String cost = r > 0 && p > 0 ? " (" + r + " Req, " + p + " Pow)" : r > 0 ? " (" + r + " Req)" : p > 0 ? " (" + p + " Pow)" : "";
            String name = textRenderer.trimToWidth(o.getString("name"), w - 12 - textRenderer.getWidth(cost));
            ButtonWidget b = ButtonWidget.builder(Text.literal(name).append(Text.literal(cost).formatted(Formatting.GOLD)), q -> { ask(n.getInt("id"), o.getString("what"), o.getString("arg")); if (o.getString("what").equals("become")) close(); }).dimensions(x, 46 + (i - scroll) * 22, w, 20).tooltip(Tooltip.of(Text.literal(o.getString("tip")))).build();
            b.active = o.getBoolean("on") && r <= n.getInt("req") && p <= n.getInt("pow");
            addDrawableChild(b);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 24, 100, 20).build());
    }

    @Override public boolean mouseScrolled(double x, double y, double h, double v) { scroll -= (int) Math.signum(v); clearAndInit(); return true; }
    @Override public void tick() { if (++age % 40 == 0) ask(n.getInt("id"), "", ""); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, "Men " + n.getInt("men") + " of " + n.getInt("most") + (n.getInt("coming") > 0 ? ", " + n.getInt("coming") + " on the way" : "") + ". " + (n.getBoolean("broken") ? "Morale broken" : "Morale " + Math.round(n.getFloat("morale") * 100) + "%"), width / 2, 20, n.getBoolean("broken") ? 0xFF7060 : 0xC0C0C0);
        d.drawCenteredTextWithShadow(textRenderer, n.getString("said"), width / 2, 32, 0xFFFFFF);
        int x = left(), y = 46, rows = Math.max(1, (height - 46 - 30) / 14);
        List<NbtCompound> l = new ArrayList<>();
        for (NbtElement e : men()) l.add((NbtCompound) e);
        l.sort(java.util.Comparator.comparing(o -> !o.getBoolean("lead")));
        for (int i = 0; i < l.size() && i < rows; i++, y += 14) {
            NbtCompound o = l.get(i);
            float hp = o.getFloat("hp");
            d.fill(x, y, x + 128, y + 12, 0xA0181818);
            d.fill(x, y + 10, x + (int) (128 * Math.min(1, hp)), y + 12, hp > 0.6 ? 0xFF50C050 : hp > 0.3 ? 0xFFD0B040 : 0xFFC04030);
            String s = o.getString("name");
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s.isEmpty() ? "Soldier" : s, 124), x + 2, y + 1, o.getBoolean("lead") ? 0xFFD860 : s.isEmpty() ? 0xA0A0A0 : 0xE0E0E0);
        }
        if (can().size() > fits()) d.drawTextWithShadow(textRenderer, "Scroll for more", left() + 136, height - 38, 0x909090);
    }
}
