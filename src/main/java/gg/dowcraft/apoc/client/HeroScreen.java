package gg.dowcraft.apoc.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;

/** One commander of yours who isn't you: where he goes, and his powers on what you look at. */
final class HeroScreen extends Screen {
    private final NbtCompound n;
    private int age, scroll;

    private HeroScreen(NbtCompound n) { super(Text.literal(n.getString("name"))); this.n = n; }

    static void read(MinecraftClient c, NbtCompound t) {
        HeroScreen s = new HeroScreen(t);
        if (c.currentScreen instanceof HeroScreen o) { s.scroll = o.scroll; if (t.getString("said").isEmpty() && o.age < 80) t.putString("said", o.n.getString("said")); }
        c.setScreen(s);
    }

    private NbtList powers() { return n.getList("l", NbtElement.COMPOUND_TYPE); }
    private int fits() { return Math.max(1, (height - 122 - 28) / 22); }

    private void ask(String what, String arg) {
        NbtCompound o = PlanTool.order("hero");
        o.putString("unit", n.getString("unit"));
        o.putString("what", what);
        o.putString("arg", arg);
        PlanTool.ask(o);
    }

    private void give(int col, int row, String name, String what, String tip) {
        addDrawableChild(ButtonWidget.builder(Text.literal(name), b -> { ask(what, ""); if (what.equals("become")) close(); }).dimensions(width / 2 - 156 + col * 105, 46 + row * 22, 102, 20).tooltip(Tooltip.of(Text.literal(tip))).build());
    }

    @Override
    protected void init() {
        give(0, 0, "Follow me", "follow", "He stays with you.");
        give(1, 0, "Hold here", "hold", "He guards the spot where he stands.");
        give(2, 0, "Go where I look", "look", "He goes to the spot in the middle of your screen.");
        if (n.getBoolean("with")) give(0, 1, "Leave squad", "leave", "He goes his own way again."); else give(0, 1, "Join a squad", "join", "He joins the nearest squad that can take him.");
        give(1, 1, n.getBoolean("rear") ? "At the front" : "Behind his men", "rear", n.getBoolean("rear") ? "He fights in the first line again." : "In a fight he keeps eight blocks behind the squad he is with.");
        give(2, 1, "Become him", "become", "You step into his boots. The one you were fights on.");
        scroll = Math.max(0, Math.min(powers().size() - fits(), scroll));
        for (int i = scroll; i < powers().size() && i < scroll + fits(); i++) {
            NbtCompound o = powers().getCompound(i);
            int left = o.getInt("left"), r = o.getInt("req"), p = o.getInt("pow");
            String s = o.getString("name") + (left > 0 ? ": " + Math.max(1, left - age / 20) + " s" : "") + (r > 0 ? ", " + r + " Req" : "") + (p > 0 ? ", " + p + " Pow" : "");
            ButtonWidget b = ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(s, 300)), q -> ask("cast", o.getString("id"))).dimensions(width / 2 - 156, 122 + (i - scroll) * 22, 312, 20).tooltip(Tooltip.of(Text.literal(o.getBoolean("aim") ? "On what you look at, if he is close enough to it." : "Works on himself or around him."))).build();
            b.active = left <= 0;
            addDrawableChild(b);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 24, 100, 20).build());
    }

    @Override public boolean mouseScrolled(double x, double y, double h, double v) { scroll -= (int) Math.signum(v); clearAndInit(); return true; }
    @Override public void tick() { if (++age % 40 == 0) ask("", ""); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, "Health " + n.getInt("hp") + " of " + n.getInt("max") + ", " + n.getInt("away") + " blocks away", width / 2, 20, 0xC0C0C0);
        d.drawCenteredTextWithShadow(textRenderer, n.getString("said"), width / 2, 32, 0xFFFFFF);
        d.drawTextWithShadow(textRenderer, powers().isEmpty() ? "He has no powers yet. Levels and wargear bring them." : "His powers:", width / 2 - 156, 108, 0xD0D0D0);
    }
}
