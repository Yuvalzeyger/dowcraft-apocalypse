package gg.dowcraft.apoc.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** One listening post: what its point pays, and UA's upgrades for this post alone. */
final class PostScreen extends Screen {
    private final NbtCompound n;
    private int age;

    PostScreen(NbtCompound n) { super(Text.literal(n.getString("name"))); this.n = n; }

    private NbtList items() { return n.getList("l", NbtElement.COMPOUND_TYPE); }

    @Override
    protected void init() {
        int y = 74;
        for (NbtElement e : items()) {
            NbtCompound o = (NbtCompound) e;
            boolean done = o.getBoolean("done"), busy = o.getInt("left") > 0;
            String stop = o.getString("stop"), name = o.getString("name");
            String s = done ? name + ": done" : busy ? name + ": " + Math.max(0, o.getInt("left") - age / 20) + " s" : name + " (" + o.getInt("req") + " Req, " + o.getInt("pow") + " Power)";
            ButtonWidget b = ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(s, 292)).formatted(done ? Formatting.GREEN : Formatting.WHITE), q -> {
                NbtCompound a = PlanTool.order("post_buy");
                a.putInt("id", n.getInt("id"));
                a.putString("item", o.getString("id"));
                PlanTool.ask(a);
            }).dimensions(width / 2 - 150, y, 300, 20).tooltip(Tooltip.of(Text.literal(stop.isEmpty() || done ? o.getString("tip") : "Needs: " + stop + ". " + o.getString("tip")))).build();
            b.active = !done && !busy && stop.isEmpty() && n.getInt("req") >= o.getInt("req") && n.getInt("pow") >= o.getInt("pow");
            addDrawableChild(b);
            y += 23;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, Math.min(height - 24, y + 8), 100, 20).build());
    }

    @Override public void tick() { if (++age % 20 == 0) clearAndInit(); }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 30, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, "Health " + n.getInt("hp") + " of " + n.getInt("max"), width / 2, 44, 0xE0E0E0);
        d.drawCenteredTextWithShadow(textRenderer, n.getBoolean("gun") ? "Better guns and armour for this one alone" : n.getInt("pays") > 0 ? "Its point pays " + n.getInt("pays") + " Requisition a minute" : "It stands on no point of yours", width / 2, 56, 0xA0E0A0);
    }
}
