package gg.dowcraft.apoc.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.Text;

/** The command link: your base from anywhere. */
final class LinkScreen extends Screen {
    private final NbtCompound n;

    LinkScreen(NbtCompound n) { super(Text.literal("Command link")); this.n = n; }

    @Override
    protected void init() {
        boolean away = n.getBoolean("away");
        int w = Math.min(190, width / 2 - 12), l = width / 2 - w - 5, r = width / 2 + 5, y = 62, z = 62, low = height - 54;
        for (NbtElement e : n.getList("houses", NbtElement.COMPOUND_TYPE)) {
            if (y > low) break;
            NbtCompound o = (NbtCompound) e;
            addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(o.getString("name"), w - 8)), b -> { NbtCompound a = PlanTool.order("link_house"); a.putString("id", o.getString("id")); PlanTool.ask(a); })
                .dimensions(l, y, w, 20).tooltip(Tooltip.of(Text.literal(o.getBoolean("hq") ? "Hire builders, train troops, order buildings, go up a tier." : "Upgrade this post."))).build()).active = !away;
            y += 22;
        }
        for (NbtElement e : n.getList("parts", NbtElement.COMPOUND_TYPE)) {
            if (z > low) break;
            NbtCompound o = (NbtCompound) e;
            addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth("Place: " + o.getString("name"), w - 8)), b -> WarMap.place(client, o.getInt("slot"), o.getString("name"), home()[0], home()[1]))
                .dimensions(r, z, w, 20).tooltip(Tooltip.of(Text.literal("Click on the map where it goes. Your builders do the rest."))).build()).active = !away;
            z += 22;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Army (J)"), b -> PlanTool.ask(PlanTool.order("army"))).dimensions(width / 2 - 155, height - 28, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("War map"), b -> WarMap.open(client)).dimensions(width / 2 - 50, height - 28, 100, 20).tooltip(Tooltip.of(Text.literal("Click a squad, then right-click where it goes."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 + 55, height - 28, 100, 20).build());
    }

    private double[] home() {
        for (NbtElement e : n.getList("houses", NbtElement.COMPOUND_TYPE)) { String[] s = ((NbtCompound) e).getString("name").replaceAll(".*x ", "").split(" z "); return new double[] {Double.parseDouble(s[0]), Double.parseDouble(s[1])}; }
        return new double[] {client.player.getX(), client.player.getZ()};
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int reach = n.getInt("reach");
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, n.getBoolean("away") ? "No signal here. It only works in the Overworld." : (reach > 100000 ? "Reaches everywhere" : "Reaches " + reach + " blocks from your start") + ". Bank: " + n.getInt("req") + " Requisition, " + n.getInt("pow") + " Power", width / 2, 28, 0xE0E0E0);
        d.drawTextWithShadow(textRenderer, "Your base", width / 2 - Math.min(190, width / 2 - 12) - 5, 48, 0xFFE080);
        d.drawTextWithShadow(textRenderer, n.getList("parts", NbtElement.COMPOUND_TYPE).isEmpty() ? "Order buildings at the Headquarters first" : "Buildings you carry", width / 2 + 5, 48, 0xFFE080);
    }
}
