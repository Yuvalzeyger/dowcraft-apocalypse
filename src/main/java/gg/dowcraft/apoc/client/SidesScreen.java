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

/** Every army in the war with the team it is on. Click a team to move it to the next one. */
final class SidesScreen extends Screen {
    private static final String[] TEAM = {"On its own", "Team A", "Team B", "Team C", "Team D", "Team E", "Team F"};
    private static final int[] COLOR = {0xFFA0A0A0, 0xFF60C060, 0xFF6090F0, 0xFFE07050, 0xFFE0C040, 0xFFC070E0, 0xFF50C8C8};
    private static NbtCompound n = new NbtCompound();

    private SidesScreen() { super(Text.literal("Alliances")); }

    static void read(MinecraftClient c, NbtCompound t) { n = t; c.setScreen(new SidesScreen()); }

    private static NbtList list() { return n.getList("l", NbtElement.COMPOUND_TYPE); }
    private int cols() { return list().size() > 9 ? 2 : 1; }
    private int rows() { return Math.max(1, (list().size() + cols() - 1) / cols()); }
    private int step() { return Math.min(22, (height - 74) / rows()); }
    private int x(int i) { return width / 2 - cols() * 105 + i / rows() * 210; }
    private int y(int i) { return 40 + i % rows() * step(); }

    @Override
    protected void init() {
        for (int i = 0; i < list().size(); i++) {
            NbtCompound a = list().getCompound(i);
            int t = a.getInt("team"), f = a.getInt("f");
            addDrawableChild(ButtonWidget.builder(Text.literal(TEAM[t % TEAM.length]).withColor(COLOR[t % COLOR.length] & 0xFFFFFF), b -> {
                NbtCompound o = PlanTool.order("sides");
                o.putInt("f", f);
                o.putInt("team", (t + (hasShiftDown() ? TEAM.length - 1 : 1)) % TEAM.length);
                PlanTool.ask(o);
            }).dimensions(x(i) + 132, y(i), 70, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("Click for the next team, Shift and click for the one before. Armies on one team never fight each other and can trade."))).build());
            if (a.getBoolean("friend")) for (int k = 0; k < 2; k++) {
                boolean hit = k == 0;
                addDrawableChild(ButtonWidget.builder(Text.literal(hit ? "A" : "D"), b -> { NbtCompound o = PlanTool.order("favour"); o.putInt("f", f); o.putBoolean("attack", hit); PlanTool.ask(o); close(); })
                    .dimensions(x(i) + 98 + k * 17, y(i), 16, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal(hit ? "Attack together: they march on the enemy base nearest to you, unless it is too strong for both of you." : "Defend me: they send troops to your Headquarters."))).build());
            }
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 28, 100, 20).build());
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 12, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, "Armies on one team fight side by side. Any race can stand with any other.", width / 2, 24, 0xB0B0B0);
        for (int i = 0; i < list().size(); i++) {
            NbtCompound a = list().getCompound(i);
            int team = a.getInt("team") % COLOR.length;
            boolean me = a.getInt("f") == n.getInt("mine");
            d.fill(x(i), y(i), x(i) + 3, y(i) + Math.min(20, step() - 1), COLOR[team]);
            String s = me ? "You: " + a.getString("name") : a.getString("name") + (a.getBoolean("player") ? " (player)" : "");
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s, 124), x(i) + 7, y(i) + 1, me ? 0x80FF80 : 0xFFFFFF);
            if (step() >= 20) d.drawTextWithShadow(textRenderer, a.getBoolean("truce") ? "Truce with you for now" : me ? "" : "Strength " + a.getInt("power"), x(i) + 7, y(i) + 10, a.getBoolean("truce") ? 0x80C0FF : 0x909090);
        }
    }
}
