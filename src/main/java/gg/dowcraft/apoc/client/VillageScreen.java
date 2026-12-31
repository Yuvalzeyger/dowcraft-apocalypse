package gg.dowcraft.apoc.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** The village: from its bell what it thinks of you, from its post what you make of it. */
public final class VillageScreen extends Screen {
    private static final int COL = 184;
    private final NbtCompound n;
    private String sure = "";

    VillageScreen(NbtCompound n) { super(Text.literal("Village")); this.n = n; }

    private int left() { return width / 2 - COL - 6; }
    private int right() { return width / 2 + 6; }
    private int top() { return Math.max(70, height / 2 - 42); }

    private void button(int x, int row, String name, String what, String tip, boolean on, Formatting color) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(name).formatted(color), q -> {
            // the ones without a way back ask twice
            for (NbtElement e : ways()) if (((NbtCompound) e).getString("id").equals(what) && ((NbtCompound) e).getBoolean("last") && !sure.equals(what)) { sure = what; clearAndInit(); return; }
            NbtCompound o = PlanTool.order("village_do");
            o.putInt("number", n.getInt("number"));
            o.putString("what", what);
            PlanTool.ask(o);
        }).dimensions(x, top() + row * 22, COL, 20).tooltip(Tooltip.of(Text.literal(tip))).build();
        b.active = on;
        addDrawableChild(b);
    }

    private NbtList ways() { return n.getList("ways", NbtElement.COMPOUND_TYPE); }
    private NbtCompound now() { for (NbtElement e : ways()) if (((NbtCompound) e).getString("id").equals(n.getString("path"))) return (NbtCompound) e; return null; }

    @Override
    protected void init() {
        boolean mine = n.getInt("state") == 1, ruin = n.getBoolean("ruin"), post = n.getBoolean("post");
        int love = n.getInt("love"), req = n.getInt("req"), pow = n.getInt("pow"), level = n.getInt("level"), row = 0;
        if (!ruin) {
            button(left(), row++, "Send supplies (" + gg.dowcraft.apoc.world.Villages.SUPPLY + " Requisition)", "supply", "10 more goodwill. At 70 a free village joins you without a shot.", req >= gg.dowcraft.apoc.world.Villages.SUPPLY && love < 100, Formatting.WHITE);
            button(left(), row++, "Ask for a worker", "worker", "A villager becomes one of your builders. Needs 50 goodwill and costs 15.", mine && love >= 50, Formatting.WHITE);
            button(left(), row++, "Take a levy (" + gg.dowcraft.apoc.world.Villages.LEVY + " Requisition)", "levy", "Quick money for 25 goodwill.", mine && love >= 10, Formatting.WHITE);
        }
        if (mine && post) {
            int[] p = n.getIntArray("price");
            NbtCompound y = now();
            if (y != null) button(left(), row++, level >= 3 ? "Level 3" : "Level " + (level + 1) + " (" + p[0] + " Req, " + p[1] + " Power)", "level", "Everything " + y.getString("name") + " gives grows by half with each level, and new things come with it.", level < 3 && req >= p[0] && pow >= p[1], Formatting.GOLD);
            if (!ruin) {
                int h = n.getInt("hands"), c = n.getInt("cradle");
                button(left(), row++, h >= 3 ? "Work speed 3 of 3" : "Work speed " + (h + 1) + " (" + p[2] + " Req)", "hands", "Tools and roads: a quarter faster with each step.", h < 3 && req >= p[2], Formatting.GOLD);
                button(left(), row, c >= 3 ? "Births 3 of 3" : "Births " + (c + 1) + " (" + p[3] + " Req)", "cradle", "Homes and midwives: children come half as fast again, and there is room for three more people.", c < 3 && req >= p[3], Formatting.GOLD);
            }
            if (n.getInt("golems") >= 0) button(left(), row == 0 ? 0 : 6, "Iron golem (" + n.getInt("golems") + " of 2)", "golem", "20 iron ingots, 300 Requisition and 100 Power. Guards the village and goes for whoever tries to take it. Takes no place in your army.", n.getInt("golems") < 2 && n.getInt("iron") >= 20 && req >= 300 && pow >= 100, Formatting.GRAY);
            row = 0;
            if (!ruin) for (NbtElement e : ways()) {
                NbtCompound o = (NbtCompound) e;
                boolean is = o.getString("id").equals(n.getString("path"));
                String s = o.getString("name");
                button(right(), row++, is ? s + " (now)" : sure.equals(o.getString("id")) ? "Sure? Click again" : o.getInt("price") > 0 ? s + " (" + o.getInt("price") + " Req)" : s, o.getString("id"), o.getString("tip"), !is && req >= o.getInt("price") && (y == null || !y.getBoolean("last")), o.getBoolean("ends") ? Formatting.RED : is ? Formatting.GREEN : Formatting.WHITE);
            }
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, Math.min(height - 24, top() + 7 * 22), 100, 20).build());
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int x = width / 2, y = top() - 62, love = n.getInt("love"), s = n.getInt("state");
        boolean ruin = n.getBoolean("ruin"), post = n.getBoolean("post");
        NbtCompound w = now();
        d.drawCenteredTextWithShadow(textRenderer, w != null ? w.getString("name") + ", level " + n.getInt("level") : ruin ? "A village that was" : "Village at war's edge", x, y, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, s == 1 ? love >= 60 || ruin ? ruin ? "Yours" : "They stand with you" : "They obey you, no more" : s == 2 ? "Held by " + n.getString("owner") : "Free", x, y + 12, s == 1 ? 0x80FF80 : s == 2 ? 0xFF8060 : 0xE0E0E0);
        if (!ruin) {
            d.fill(x - 110, y + 25, x + 110, y + 32, 0xFF202020);
            d.fill(x - 109, y + 26, x - 109 + 218 * love / 100, y + 31, love >= 60 ? 0xFF50C050 : love >= 30 ? 0xFFD0B040 : 0xFFC04030);
            int wait = n.getInt("wait");
            d.drawCenteredTextWithShadow(textRenderer, "Goodwill " + love + ", " + n.getInt("folk") + " of " + n.getInt("room") + " villagers" + (w != null && wait > 0 ? ", next in " + wait / 60 + ":" + String.format("%02d", wait % 60) : ""), x, y + 36, 0xC0C0C0);
        }
        String help = s != 1 ? "Guard it from monsters and send supplies, or take the point in the middle by force." : !post ? "Build a Listening Post on the point in the middle. It becomes your Village Post, and orders come from there." : ruin ? "" : w == null ? "Choose on the right what this village is for." : "";
        List<net.minecraft.text.OrderedText> l = new ArrayList<>(textRenderer.wrapLines(Text.literal(help), s == 1 && !post ? COL : 380));
        for (int i = 0; i < l.size(); i++) if (s == 1 && !post) d.drawTextWithShadow(textRenderer, l.get(i), right(), top() + 4 + i * 11, 0xFFD080); else d.drawCenteredTextWithShadow(textRenderer, l.get(i), x, y + 48 + i * 10, 0x909090);
    }
}
