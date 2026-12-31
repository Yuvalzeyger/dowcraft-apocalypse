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

/** What your race can do on the Minecraft side: the bank, enchanting, soul powers, the Daemons' trade. Opened from the worker screen. */
final class DeedScreen extends Screen {
    private NbtCompound n;
    private int age, page;

    private DeedScreen(NbtCompound n) { super(Text.literal("Powers")); this.n = n; }

    static void read(MinecraftClient c, NbtCompound t) {
        if (c.currentScreen instanceof DeedScreen s) { s.n = t; s.age = 0; s.clearAndInit(); return; }
        c.setScreen(new DeedScreen(t));
    }

    static void ask(String deed) {
        NbtCompound o = PlanTool.order("workers");
        o.putString("deed", deed);
        PlanTool.ask(o);
    }

    private int rows() { return Math.max(1, (height - 46 - 30) / 22); }

    @Override
    protected void init() {
        NbtList l = n.getList("list", NbtElement.COMPOUND_TYPE);
        int per = rows() * 2, w = 154;
        if (page * per >= l.size()) page = 0;
        for (int i = page * per; i < l.size() && i < (page + 1) * per; i++) {
            NbtCompound d = l.getCompound(i);
            String id = d.getString("id");
            int k = i - page * per;
            ButtonWidget b = ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(d.getString("title"), w - 8)), x -> ask(id)).dimensions(width / 2 - w - 2 + k % 2 * (w + 4), 46 + k / 2 * 22, w, 20).tooltip(Tooltip.of(Text.literal(d.getString("help")))).build();
            b.active = d.getBoolean("on");
            addDrawableChild(b);
        }
        if (l.size() > per) addDrawableChild(ButtonWidget.builder(Text.literal("More"), b -> { page++; clearAndInit(); }).dimensions(width / 2 - 156, height - 24, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 24, 100, 20).build());
    }

    @Override public void tick() { if (++age % 40 == 0) ask(""); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, Text.literal("Powers"), width / 2, 8, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, n.getString("head"), width / 2, 20, 0xC0C0C0);
        d.drawCenteredTextWithShadow(textRenderer, textRenderer.trimToWidth(n.getString("said"), width - 20), width / 2, 32, 0xFFFFFF);
    }
}
