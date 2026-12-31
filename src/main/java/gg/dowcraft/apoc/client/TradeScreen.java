package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.world.Trade;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** Yours on the left, theirs on the right. Click to put things on the table, and the scale shows whether they agree. */
public final class TradeScreen extends Screen {
    private static final int W = 380, CELL = 20, COLS = 8;
    private static NbtCompound n = new NbtCompound();
    private static int pick;
    private static final int[] money = new int[4];
    private static final Map<Item, Integer> give = new LinkedHashMap<>(), want = new LinkedHashMap<>();

    private TradeScreen() { super(Text.literal("Trade with allies")); }

    static void open() { PlanTool.ask(PlanTool.order("trade")); }

    static void read(MinecraftClient c, NbtCompound t) {
        n = t;
        if (t.getString("said").startsWith("Deal") || t.getString("said").contains("your offer")) empty();
        c.setScreen(new TradeScreen());
    }

    private static void empty() { java.util.Arrays.fill(money, 0); give.clear(); want.clear(); }

    private static NbtList allies() { return n.getList("allies", NbtElement.COMPOUND_TYPE); }
    private static NbtCompound ally() { return allies().isEmpty() ? new NbtCompound() : allies().getCompound(Math.min(pick, allies().size() - 1)); }
    private int left() { return width / 2 - W / 2; }
    private int top() { return Math.max(24, height / 2 - 108); }

    private void money(int i, int x, int y, String name, int max) {
        int[] steps = {-10, 10};
        for (int k = 0; k < 2; k++) {
            int s = steps[k];
            addDrawableChild(ButtonWidget.builder(Text.literal(s < 0 ? "-" : "+"), b -> { int q = hasShiftDown() ? s * 10 : hasControlDown() ? s / 10 : s; money[i] = Math.max(0, Math.min(max, money[i] + q)); }).dimensions(x + (k == 0 ? 0 : 160), y, 18, 16).build());
        }
    }

    @Override
    protected void init() {
        int x = left(), y = top(), k = 0;
        for (NbtElement e : allies()) {
            int i = k;
            ButtonWidget b = ButtonWidget.builder(Text.literal(((NbtCompound) e).getString("name")), q -> { pick = i; empty(); clearAndInit(); }).dimensions(x + k % 4 * 96, y + k / 4 * 18, 92, 16).build();
            b.active = i != Math.min(pick, allies().size() - 1);
            addDrawableChild(b);
            if (++k >= 8) break;
        }
        if (allies().isEmpty()) return;
        NbtCompound a = ally();
        money(0, x, y + 52, "Requisition", n.getInt("req"));
        money(1, x, y + 70, "Power", n.getInt("pow"));
        money(2, x + 200, y + 52, "Requisition", a.getInt("req"));
        money(3, x + 200, y + 70, "Power", a.getInt("pow"));
        addDrawableChild(ButtonWidget.builder(Text.literal("Send the offer"), b -> send()).dimensions(width / 2 - 104, y + 214, 130, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Clear"), b -> empty()).dimensions(width / 2 + 30, y + 214, 74, 20).build());
    }

    private static NbtList list(Map<Item, Integer> m) { NbtList l = new NbtList(); m.forEach((i, k) -> { NbtCompound c = new NbtCompound(); c.putString("i", Registries.ITEM.getId(i).toString()); c.putInt("n", k); l.add(c); }); return l; }

    private void send() {
        NbtCompound o = PlanTool.order("trade"), a = ally();
        o.putInt("f", a.getInt("f"));
        if (a.containsUuid("who")) o.putUuid("who", a.getUuid("who"));
        o.putInt("gr", money[0]); o.putInt("gp", money[1]); o.putInt("wr", money[2]); o.putInt("wp", money[3]);
        o.put("give", list(give));
        o.put("want", list(want));
        PlanTool.ask(o);
    }

    private static Item item(NbtCompound c) { return Registries.ITEM.get(Identifier.of(c.getString("i"))); }

    private static double worth(Map<Item, Integer> m) { double d = 0; for (var e : m.entrySet()) d += Trade.worth(e.getKey()) * e.getValue(); return d; }

    /** Left click one more, right click one less; with Shift a stack. */
    private boolean click(NbtList l, Map<Item, Integer> m, int x, int y, double mx, double my, int button) {
        int c = (int) Math.floor((mx - x) / CELL), r = (int) Math.floor((my - y) / CELL), i = r * COLS + c;
        if (c < 0 || c >= COLS || r < 0 || i >= Math.min(l.size(), COLS * 4)) return false;
        NbtCompound e = l.getCompound(i);
        Item t = item(e);
        int k = Math.max(0, Math.min(e.getInt("n"), m.getOrDefault(t, 0) + (hasShiftDown() ? 64 : 1) * (button == 1 ? -1 : 1)));
        if (k == 0) m.remove(t); else m.put(t, k);
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        return !allies().isEmpty() && (click(n.getList("mine", NbtElement.COMPOUND_TYPE), give, left(), top() + 92, mx, my, button) || click(ally().getList("goods", NbtElement.COMPOUND_TYPE), want, left() + 200, top() + 92, mx, my, button));
    }

    private void cells(DrawContext d, NbtList l, Map<Item, Integer> m, int x, int y, int mx, int my) {
        for (int i = 0; i < Math.min(l.size(), COLS * 4); i++) {
            NbtCompound e = l.getCompound(i);
            Item t = item(e);
            int cx = x + i % COLS * CELL, cy = y + i / COLS * CELL, k = m.getOrDefault(t, 0);
            d.fill(cx, cy, cx + 18, cy + 18, k > 0 ? 0xFF7A5A20 : 0xFF282828);
            ItemStack s = new ItemStack(t);
            d.drawItem(s, cx + 1, cy + 1);
            d.drawItemInSlot(textRenderer, s, cx + 1, cy + 1, k > 0 ? "" + k : "");
            if (mx >= cx && mx < cx + 18 && my >= cy && my < cy + 18) d.drawTooltip(textRenderer, java.util.List.of(t.getName(), Text.literal(k + " of " + e.getInt("n") + " on the table"), Text.literal("Worth " + e.getDouble("w") + " Requisition each"), Text.literal("Click: one more. Right click: one less. Shift: 64")), mx, my);
        }
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int x = left(), y = top();
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, y - 14, 0xFFAA00);
        if (allies().isEmpty()) {
            d.drawCenteredTextWithShadow(textRenderer, "Nobody has a truce with you right now.", width / 2, height / 2 - 10, 0xC0C0C0);
            d.drawCenteredTextWithShadow(textRenderer, "Armies ally with you when another one grows too strong. See the alliance setting in the rules.", width / 2, height / 2 + 4, 0x909090);
            return;
        }
        NbtCompound a = ally();
        d.drawTextWithShadow(textRenderer, "You give", x, y + 40, 0x80FF80);
        d.drawTextWithShadow(textRenderer, "You get from " + a.getString("name"), x + 200, y + 40, 0x80C0FF);
        String[] names = {"Requisition", "Power", "Requisition", "Power"};
        int[] have = {n.getInt("req"), n.getInt("pow"), a.getInt("req"), a.getInt("pow")};
        for (int i = 0; i < 4; i++) d.drawCenteredTextWithShadow(textRenderer, names[i] + " " + money[i] + " / " + have[i], x + i / 2 * 200 + 89, y + 56 + i % 2 * 18, 0xE0E0E0);
        NbtList mine = n.getList("mine", NbtElement.COMPOUND_TYPE), theirs = a.getList("goods", NbtElement.COMPOUND_TYPE);
        if (mine.isEmpty()) d.drawTextWithShadow(textRenderer, "Nothing in your pockets to trade.", x, y + 98, 0x808080);
        if (theirs.isEmpty()) d.drawTextWithShadow(textRenderer, "Items: let them offer.", x + 200, y + 98, 0x808080);
        double in = money[0] + money[1] * Trade.POWER + worth(give), out = (money[2] + money[3] * Trade.POWER + worth(want)) * (a.contains("greed") ? a.getDouble("greed") : 0);
        boolean ok = in + 0.01 >= out && in + money[2] + money[3] + worth(want) > 0;
        int by = y + 180;
        d.fill(x, by, x + W, by + 8, 0xFF202020);
        double share = in + out <= 0 ? 0.5 : in / (in + out);
        d.fill(x + 1, by + 1, x + 1 + (int) ((W - 2) * share), by + 7, ok ? 0xFF50C050 : 0xFFC04030);
        d.fill(width / 2 - 1, by - 2, width / 2 + 1, by + 10, 0xFFE0E0E0);
        String say = n.getString("said");
        d.drawCenteredTextWithShadow(textRenderer, a.containsUuid("who") ? "They decide themselves." : in + out <= 0 ? "Put something on the table." : ok ? "They agree to this." : "They want about " + (int) Math.ceil(out - in) + " Requisition's worth more.", width / 2, by + 12, ok ? 0x80FF80 : 0xFFC080);
        if (!say.isEmpty()) d.drawCenteredTextWithShadow(textRenderer, say, width / 2, by + 23, 0xFFFFFF);
        else if (!a.getString("wants").isEmpty()) d.drawCenteredTextWithShadow(textRenderer, textRenderer.trimToWidth(a.getString("wants"), width - 16), width / 2, by + 23, 0xC0C0C0);
        cells(d, theirs, want, x + 200, y + 92, mx, my);
        cells(d, mine, give, x, y + 92, mx, my);
    }
}
