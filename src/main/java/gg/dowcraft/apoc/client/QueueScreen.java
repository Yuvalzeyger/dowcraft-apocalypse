package gg.dowcraft.apoc.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;

/** Everything your buildings are making. Cancel gives back what it cost. */
final class QueueScreen extends Screen {
    private static final int H = 24;
    private static NbtList l = new NbtList();
    private static long heard;
    private int age, scroll;

    private QueueScreen() { super(Text.literal("Production")); }

    static void read(MinecraftClient c, NbtCompound n) {
        boolean same = l.size() == n.getList("l", NbtElement.COMPOUND_TYPE).size();
        l = n.getList("l", NbtElement.COMPOUND_TYPE);
        heard = System.currentTimeMillis();
        if (c.currentScreen instanceof QueueScreen q) { if (!same) q.clearAndInit(); } else if (n.getBoolean("open")) c.setScreen(new QueueScreen());
    }

    private int wide() { return Math.min(320, width - 20); }
    private int fits() { return Math.max(1, (height - 40 - 38) / H); }

    @Override
    protected void init() {
        scroll = Math.max(0, Math.min(l.size() - fits(), scroll));
        for (int i = scroll; i < l.size() && i < scroll + fits(); i++) {
            int id = l.getCompound(i).getInt("id");
            addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), b -> { NbtCompound o = PlanTool.order("queue"); o.putInt("cancel", id); PlanTool.ask(o); }).dimensions(width / 2 + wide() / 2 - 56, 40 + (i - scroll) * H, 54, 18).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }

    @Override public boolean mouseScrolled(double x, double y, double h, double v) { scroll -= (int) Math.signum(v); clearAndInit(); return true; }
    @Override public void tick() { if (++age % 20 == 0) PlanTool.ask(PlanTool.order("queue")); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, l.isEmpty() ? "Nothing is being trained or built in your buildings." : "Cancel gives back everything it cost.", width / 2, 23, 0xC0C0C0);
        int x = width / 2 - wide() / 2;
        for (int i = scroll; i < l.size() && i < scroll + fits(); i++) {
            NbtCompound o = l.getCompound(i);
            int y = 40 + (i - scroll) * H, all = Math.max(1, o.getInt("all")), bar = wide() - 64;
            boolean first = true;
            for (int k = 0; k < i; k++) first &= !l.getCompound(k).getString("at").equals(o.getString("at"));
            float left = Math.max(0, o.getInt("left") - (first ? (System.currentTimeMillis() - heard) / 1000f : 0));
            d.fill(x, y - 2, x + wide(), y + H - 4, 0x90181818);
            String s = first ? (int) Math.ceil(left) + " s" : "waits";
            int sw = textRenderer.getWidth(s);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(o.getString("name") + " (" + o.getString("at") + ")", bar - sw - 8), x + 4, y + 1, 0xFFFFFF);
            d.drawTextWithShadow(textRenderer, s, x + bar - sw, y + 1, 0xA0D8FF);
            d.fill(x + 4, y + 13, x + bar, y + 16, 0xFF303030);
            d.fill(x + 4, y + 13, x + 4 + (int) ((bar - 4) * Math.max(0, Math.min(1, 1 - left / all))), y + 16, 0xFF60A8E0);
        }
    }
}
