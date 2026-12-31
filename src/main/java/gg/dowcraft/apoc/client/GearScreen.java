package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.tech.Gear;
import gg.dowcraft.apoc.tech.Tech;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Your commanders: a ladder of levels at the top, wargear below. */
final class GearScreen extends Screen {
    private static final int ROW = 26, TOP = 92;
    private static NbtCompound n = new NbtCompound();
    private static String unit = "";
    private static long heard;
    private int scroll;
    private final List<NbtCompound> levels = new ArrayList<>(), gear = new ArrayList<>();

    private GearScreen() { super(Text.literal("Commanders")); }

    static void read(MinecraftClient c, NbtCompound t) {
        n = t;
        heard = System.currentTimeMillis();
        GearScreen s = new GearScreen();
        if (c.currentScreen instanceof GearScreen o) s.scroll = o.scroll;
        c.setScreen(s);
    }

    private static NbtList heroes() { return n.getList("l", NbtElement.COMPOUND_TYPE); }
    private static NbtCompound hero() { for (NbtElement e : heroes()) if (((NbtCompound) e).getString("unit").equals(unit)) return (NbtCompound) e; return heroes().isEmpty() ? new NbtCompound() : heroes().getCompound(0); }
    private static String name(String unit) { for (Sheets.RoleRow r : Sheets.ROLES) if (Blueprints.base(r.ebps()).equals(unit)) return DowData.faction(gg.dowcraft.apoc.files.UaUnits.factionOf(r.id())).role(DowData.localSlot(r)).name(); return unit; }
    private int left() { return Math.max(8, width / 2 - 190); }
    private int wide() { return Math.min(380, width - 16); }
    private int fits() { return Math.max(1, (height - TOP - 32) / ROW); }

    private void order(NbtCompound q, boolean honour) {
        NbtCompound o = PlanTool.order("gear");
        o.putString("unit", hero().getString("unit"));
        o.putString("item", q.getString("id"));
        o.putBoolean("honour", honour);
        PlanTool.ask(o);
    }

    private static boolean open(NbtCompound q) { return !q.getBoolean("have") && q.getLong("left") == 0 && q.getList("stop", NbtElement.STRING_TYPE).isEmpty(); }

    @Override
    protected void init() {
        levels.clear();
        gear.clear();
        int x = left(), k = 0;
        for (NbtElement e : heroes()) {
            String u = ((NbtCompound) e).getString("unit");
            ButtonWidget b = ButtonWidget.builder(Text.literal(textRenderer.trimToWidth((((NbtCompound) e).getBoolean("you") ? "You: " : "") + name(u), 118)), q -> { unit = u; scroll = 0; clearAndInit(); }).dimensions(x + k % 3 * 126, 28 + k / 3 * 22, 124, 20).build();
            b.active = !u.equals(hero().getString("unit"));
            addDrawableChild(b);
            if (++k == 3) break;
        }
        for (NbtElement e : hero().getList("items", NbtElement.COMPOUND_TYPE)) ((((NbtCompound) e).getString("id").contains("commander_level")) ? levels : gear).add((NbtCompound) e);
        levels.sort(java.util.Comparator.comparing(q -> q.getString("id")));
        scroll = Math.max(0, Math.min(scroll, gear.size() - fits()));
        boolean honour = n.getInt("honours") > 0, busy = hero().getBoolean("busy");
        NbtCompound next = levels.stream().filter(q -> !q.getBoolean("have")).findFirst().orElse(null);
        if (next != null) buttons(next, 62, honour, busy);
        for (int i = 0; i < fits() && scroll + i < gear.size(); i++) buttons(gear.get(scroll + i), TOP + i * ROW + 2, honour, busy);
        if (hero().getInt("lost") > 0) addDrawableChild(ButtonWidget.builder(Text.literal("Take up " + hero().getInt("lost") + " lost pieces (" + hero().getInt("rearm") + " Req)").formatted(Formatting.GOLD), b -> { NbtCompound o = PlanTool.order("gear"); o.putString("unit", hero().getString("unit")); o.putBoolean("rearm", true); PlanTool.ask(o); }).dimensions(width / 2 + 56, height - 26, 180, 20).build());
        if (!hero().getString("unit").isEmpty() && !hero().getBoolean("you")) addDrawableChild(ButtonWidget.builder(Text.literal("Orders and powers"), b -> { NbtCompound o = PlanTool.order("hero"); o.putString("unit", hero().getString("unit")); PlanTool.ask(o); }).dimensions(left() + wide() - 130, height - 26, 126, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }

    private void buttons(NbtCompound q, int y, boolean honour, boolean busy) {
        Tech.Item i = Tech.get(q.getString("id"));
        if (i == null || q.getBoolean("have")) return;
        ButtonWidget b = ButtonWidget.builder(Text.literal(q.getLong("left") != 0 ? "Working" : "Buy"), w -> order(q, false)).dimensions(left() + wide() - 130, y, 62, 20).build();
        b.active = open(q) && !busy && Math.round(i.req() * n.getFloat("cost")) <= n.getInt("req") && Math.round(i.power() * n.getFloat("cost")) <= n.getInt("pow");
        addDrawableChild(b);
        ButtonWidget h = ButtonWidget.builder(Text.literal("Free").formatted(Formatting.GOLD), w -> order(q, true)).dimensions(left() + wide() - 66, y, 62, 20).build();
        h.active = open(q) && honour;
        addDrawableChild(h);
    }

    @Override public boolean shouldPause() { return false; }
    @Override public boolean mouseScrolled(double mx, double my, double h, double v) { scroll = Math.max(0, Math.min(gear.size() - fits(), scroll - (int) Math.signum(v))); clearAndInit(); return true; }

    private String price(NbtCompound q, Tech.Item i) {
        if (q.getBoolean("have")) return "Yours";
        long w = q.getLong("left");
        if (w != 0) return Math.max(0, (w >> 32) - (System.currentTimeMillis() - heard) / 1000) + " s left";
        int r = Math.round(i.req() * n.getFloat("cost")), p = Math.round(i.power() * n.getFloat("cost")), k = Gear.RELICS.getOrDefault(i.id(), 0);
        return (r > 0 ? r + " req  " : "") + (p > 0 ? p + " power  " : "") + (k > 0 ? k + " relics" : "");
    }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int x = left();
        d.drawCenteredTextWithShadow(textRenderer, "Commanders and wargear", width / 2, 6, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, (n.getInt("honours") > 0 ? n.getInt("honours") + " free to choose, " : "") + n.getInt("req") + " Requisition, " + n.getInt("pow") + " Power", width / 2, 17, 0xC0C0C0);
        if (heroes().isEmpty()) { d.drawCenteredTextWithShadow(textRenderer, "Play a commander, or train one, to give him levels and wargear.", width / 2, height / 2, 0xB0B0B0); return; }
        Tech.Item over = null;
        NbtCompound at = null;
        for (int i = 0; i < levels.size(); i++) {
            boolean have = levels.get(i).getBoolean("have");
            d.fill(x + i * 26, 56, x + i * 26 + 24, 80, have ? 0xFFB08020 : 0xFF303030);
            d.drawBorder(x + i * 26, 56, 24, 24, have ? 0xFFFFD966 : 0xFF606060);
            d.drawCenteredTextWithShadow(textRenderer, "" + (i + 1), x + i * 26 + 12, 64, have ? 0xFFFFFF : 0x909090);
            if (mx >= x + i * 26 && mx < x + i * 26 + 24 && my >= 56 && my < 80) { over = Tech.get(levels.get(i).getString("id")); at = levels.get(i); }
        }
        NbtCompound next = levels.stream().filter(q -> !q.getBoolean("have")).findFirst().orElse(null);
        if (next != null && Tech.get(next.getString("id")) != null) d.drawTextWithShadow(textRenderer, "Next level: " + price(next, Tech.get(next.getString("id"))), x, 82, 0xA0A0A0);
        for (int i = 0; i < fits() && scroll + i < gear.size(); i++) {
            NbtCompound q = gear.get(scroll + i);
            Tech.Item it = Tech.get(q.getString("id"));
            if (it == null) continue;
            int y = TOP + i * ROW;
            boolean have = q.getBoolean("have"), can = open(q);
            d.fill(x, y, x + wide(), y + ROW - 2, have ? 0x50207020 : can ? 0x60404040 : 0x50101010);
            if (!it.icon().equals("-")) d.drawTexture(Identifier.of("dowcraft", "textures/dow/tech/" + it.icon().replaceAll("[^a-z0-9/._-]", "_") + ".png"), x + 2, y + 1, 0, 0, 22, 22, 22, 22);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(it.name(), wide() - 164), x + 28, y + 3, have ? 0x88FF88 : can ? 0xFFFFFF : 0x909090);
            NbtList stop = q.getList("stop", NbtElement.STRING_TYPE);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(!have && !stop.isEmpty() ? "Needs " + stop.getString(0) : price(q, it), wide() - 164), x + 28, y + 13, !have && !stop.isEmpty() ? 0xC08080 : 0xA0A0A0);
            if (mx >= x && mx < x + wide() - 132 && my >= y && my < y + ROW - 2) { over = it; at = q; }
        }
        String said = n.getString("said");
        if (!said.isEmpty()) d.drawCenteredTextWithShadow(textRenderer, said, width / 2, height - 36, 0xFFFFFF);
        if (over != null) {
            List<OrderedText> l = new ArrayList<>(textRenderer.wrapLines(Text.literal(over.name()).formatted(Formatting.GOLD), 240));
            for (String h : over.help()) l.addAll(textRenderer.wrapLines(Text.literal(h).formatted(Formatting.GRAY), 240));
            for (NbtElement e : at.getList("stop", NbtElement.STRING_TYPE)) l.addAll(textRenderer.wrapLines(Text.literal("Needs " + e.asString()).formatted(Formatting.RED), 240));
            d.drawOrderedTooltip(textRenderer, l, mx, my);
        }
    }
}
