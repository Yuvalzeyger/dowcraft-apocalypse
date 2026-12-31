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
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

/** Your workers: what they do, and only what they already know. */
final class WorkerScreen extends Screen {
    private NbtCompound n;
    private int age;

    private WorkerScreen(NbtCompound n) { super(Text.literal("Workers")); this.n = n; }

    static void read(MinecraftClient c, NbtCompound t) {
        if (c.currentScreen instanceof WorkerScreen s) { if (t.getString("said").isEmpty() && s.age < 80) t.putString("said", s.n.getString("said")); else s.age = 0; s.n = t; s.clearAndInit(); return; }
        c.setScreen(new WorkerScreen(t));
    }

    private int left() { return width / 2 - 156; }
    private int[] can() { return n.getIntArray("can"); }
    private NbtList work() { return n.getList("work", NbtElement.COMPOUND_TYPE); }
    private int under() { return 62 + (can().length + work().size()) * 22; }

    private void ask(String work, boolean more) {
        NbtCompound o = PlanTool.order("workers");
        o.putString("work", work);
        o.putBoolean("more", more);
        PlanTool.ask(o);
    }

    private void ask(int job, boolean more) {
        NbtCompound o = PlanTool.order("workers");
        o.putInt("job", job);
        o.putBoolean("more", more);
        PlanTool.ask(o);
    }

    @Override
    protected void init() {
        int[] jobs = n.getIntArray("jobs");
        for (int i = 0; i < can().length; i++) {
            int j = can()[i], y = 58 + i * 22;
            ButtonWidget less = ButtonWidget.builder(Text.literal("-"), b -> ask(j, false)).dimensions(left() + 100, y, 20, 20).tooltip(Tooltip.of(Text.literal("One of them stops and is free to build."))).build();
            less.active = jobs[j] > 0;
            addDrawableChild(less);
            ButtonWidget more = ButtonWidget.builder(Text.literal("+"), b -> ask(j, true)).dimensions(left() + 122, y, 20, 20).tooltip(Tooltip.of(Text.literal("A free worker starts with it."))).build();
            more.active = n.getInt("idle") > 0;
            addDrawableChild(more);
        }
        for (int i = 0; i < work().size(); i++) {
            NbtCompound j = work().getCompound(i);
            String id = j.getString("id");
            int y = 58 + (can().length + i) * 22;
            if (y > height - 80) break;
            ButtonWidget less = ButtonWidget.builder(Text.literal("-"), b -> ask(id, false)).dimensions(left() + 100, y, 20, 20).tooltip(Tooltip.of(Text.literal("One of them stops and is free again."))).build();
            less.active = j.getInt("n") > 0;
            addDrawableChild(less);
            ButtonWidget more = ButtonWidget.builder(Text.literal("+"), b -> ask(id, true)).dimensions(left() + 122, y, 20, 20).tooltip(Tooltip.of(Text.literal(j.getString("help")))).build();
            more.active = n.getInt("idle") > 0;
            addDrawableChild(more);
        }
        NbtList p = n.getList("plans", NbtElement.STRING_TYPE);
        int w = 78, rows = Math.max(1, (height - 58 - 70) / 18);
        for (int i = 0; i < p.size() && i < rows * 2; i++) {
            String[] z = PlanScreen.zone(p.getString(i));
            if (z == null) continue;
            addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(z[1], w - 6)), b -> { PlanTool.area(z[0], z[1]); close(); }).dimensions(left() + 152 + i % 2 * (w + 2), 58 + i / 2 * 18, w, 17).tooltip(Tooltip.of(Text.literal(z[2]))).build());
        }
        if (n.getInt("deeds") > 0) addDrawableChild(ButtonWidget.builder(Text.literal("Powers"), b -> DeedScreen.ask("")).dimensions(width / 2 - 156, height - 24, 100, 20).tooltip(Tooltip.of(Text.literal("What your race can do besides: the experience bank, enchanting, soul powers, the Daemons' trade."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 24, 100, 20).build());
    }

    @Override public void tick() { if (++age % 40 == 0) ask(0, false); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int x = left();
        d.drawCenteredTextWithShadow(textRenderer, Text.literal("Workers" + (n.getBoolean("unfinished") ? " (unfinished)" : "") + ": " + n.getInt("n") + (n.getBoolean("steps") ? ". Upgrades: " + n.getInt("step") + " of 5" : "")), width / 2, 8, 0xFFAA00);
        String where = n.getString("where");
        d.drawCenteredTextWithShadow(textRenderer, n.getInt("n") == 0 ? "Hire some at your Headquarters." : where.isEmpty() ? "None of them is near." : "The nearest is " + where + " of you.", width / 2, 20, 0xC0C0C0);
        d.drawCenteredTextWithShadow(textRenderer, n.getString("said"), width / 2, 32, 0xFFFFFF);
        int[] jobs = n.getIntArray("jobs");
        d.drawTextWithShadow(textRenderer, "Gathering", x, 46, 0xD0D0D0);
        d.drawTextWithShadow(textRenderer, "Mark land for them", x + 152, 46, 0xD0D0D0);
        for (int i = 0; i < can().length; i++) d.drawTextWithShadow(textRenderer, gg.dowcraft.apoc.world.Crew.JOBS[can()[i]] + ": " + jobs[can()[i]], x, 64 + i * 22, 0xFFFFFF);
        for (int i = 0; i < work().size(); i++) { int y = 64 + (can().length + i) * 22; if (y > height - 74) break; NbtCompound j = work().getCompound(i); d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(j.getString("title"), 84) + ": " + j.getInt("n"), x, y, 0xFFFFFF); }
        List<String> l = new ArrayList<>();
        l.add("Free: " + n.getInt("idle"));
        for (NbtElement e : n.getList("busy", NbtElement.STRING_TYPE)) l.add(e.asString());
        int y = under();
        for (String s : l) for (OrderedText o : textRenderer.wrapLines(Text.literal(s), 142)) if (y < height - 58) { d.drawTextWithShadow(textRenderer, o, x, y, 0xC0C0C0); y += 10; }
        String next = n.getString("next");
        int yy = height - 46;
        if (!next.isEmpty()) for (OrderedText o : textRenderer.wrapLines(Text.literal("Next: " + next + ", at the Headquarters (K)."), 312)) { d.drawTextWithShadow(textRenderer, o, x, yy, 0x80FF80); yy += 10; }
        if (mx >= x && mx < x + 90 && my >= 44 && my < under() && !n.getList("brings", NbtElement.STRING_TYPE).isEmpty()) {
            List<Text> tip = new ArrayList<>();
            for (NbtElement e : n.getList("brings", NbtElement.STRING_TYPE)) tip.add(Text.literal(e.asString()));
            List<OrderedText> o = new ArrayList<>();
            for (Text s : tip) o.addAll(textRenderer.wrapLines(s, 260));
            d.drawOrderedTooltip(textRenderer, o, mx, my);
        }
    }
}
