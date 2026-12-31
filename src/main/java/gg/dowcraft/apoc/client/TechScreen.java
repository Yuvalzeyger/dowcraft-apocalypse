package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.tech.Tech;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** UA's researches and add-ons for your race, by tier. Hover one to read what it does and what it still needs. */
public final class TechScreen extends Screen {
    private static final int ROW = 26, TOP = 58;
    private static final String[] ROMAN = {"", "Start", "Tier I", "Tier II", "Tier III", "Tier IV", "Tier V"};

    // the last news from the server
    private static Set<String> built = Set.of();
    private static final Map<String, long[]> work = new HashMap<>();
    private static long heard;
    private static int tier = 1, faction = -1, req, pow;
    private static float cost = 1;
    private static double slow = 1;

    private static String where = "";
    private static int scroll;
    private static boolean todo;
    private final Screen back;
    private final List<Object> rows = new ArrayList<>();

    TechScreen(Screen back, String building) {
        super(Text.literal("Research"));
        this.back = back;
        if (building != null) { where = building; scroll = 0; }
    }

    static void open(MinecraftClient c, String building) {
        c.setScreen(new TechScreen(c.currentScreen, building));
        PlanTool.ask(PlanTool.order("tech_news"));
    }

    static void news(NbtCompound n) {
        Set<String> d = new HashSet<>(), b = new HashSet<>();
        for (var e : n.getList("done", 8)) d.add(e.asString());
        for (var e : n.getList("built", 8)) b.add(e.asString());
        java.util.Set<String> own = new java.util.HashSet<>();
        for (var e : n.getList("own", 8)) own.add(e.asString());
        gg.dowcraft.apoc.tech.Tech.mineOwn = own;
        Tech.mine = d;
        built = b;
        tier = n.getInt("tier");
        faction = n.getInt("faction");
        req = n.getInt("req");
        pow = n.getInt("pow");
        cost = n.getFloat("cost");
        slow = n.getDouble("slow");
        work.clear();
        NbtCompound w = n.getCompound("work");
        for (String k : w.getKeys()) work.put(k, new long[] {w.getLong(k) >> 32, w.getLong(k) & 0xffffffffL});
        heard = System.currentTimeMillis();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.currentScreen instanceof TechScreen s) s.clearAndInit();
    }

    private String race() { return faction < 0 || faction >= Sheets.FACTIONS.size() ? "" : Sheets.FACTIONS.get(faction).id(); }
    private int left() { return Math.max(8, width / 2 - 190); }
    private int wide() { return Math.min(380, width - 16); }
    private int fits() { return Math.max(1, (height - TOP - 34) / ROW); }

    @Override
    protected void init() {
        rows.clear();
        String race = race();
        Map<String, String> places = new LinkedHashMap<>();
        places.put("", "All buildings");
        for (Tech.Item i : Tech.of(race)) for (String a : i.at()) places.putIfAbsent(a, Tech.name(race, a));
        if (!places.containsKey(where)) where = "";
        List<Tech.Item> l = new ArrayList<>();
        for (Tech.Item i : Tech.of(race)) {
            if (!where.isEmpty() && !i.at().contains(where)) continue;
            if (todo && !can(i)) continue;
            l.add(i);
        }
        l.sort(java.util.Comparator.comparingInt(Tech.Item::tier).thenComparing(Tech.Item::name));
        int t = 0;
        for (Tech.Item i : l) { if (i.tier() != t) { t = i.tier(); rows.add(ROMAN[Math.min(6, t)]); } rows.add(i); }
        scroll = Math.max(0, Math.min(scroll, rows.size() - fits()));
        List<String> keys = new ArrayList<>(places.keySet());
        addDrawableChild(ButtonWidget.builder(Text.literal(places.get(where)), b -> { where = keys.get((keys.indexOf(where) + 1) % keys.size()); scroll = 0; clearAndInit(); }).dimensions(left() + 24, 32, wide() - 190, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> { where = keys.get((keys.indexOf(where) + keys.size() - 1) % keys.size()); scroll = 0; clearAndInit(); }).dimensions(left(), 32, 20, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(todo ? "Showing: ready now" : "Showing: everything"), b -> { todo = !todo; scroll = 0; clearAndInit(); }).dimensions(left() + wide() - 160, 32, 160, 20).build());
        for (int k = 0; k < fits() && scroll + k < rows.size(); k++) if (rows.get(scroll + k) instanceof Tech.Item i) {
            boolean have = Tech.mine.contains(i.id()), busy = work.containsKey(i.id());
            ButtonWidget b = ButtonWidget.builder(Text.literal(have ? "Done" : busy ? "Working" : can(i) ? "Research" : "Locked"), q -> {
                NbtCompound n = PlanTool.order("tech_start");
                n.putString("item", i.id());
                PlanTool.ask(n);
            }).dimensions(left() + wide() - 66, TOP + k * ROW + 2, 62, 20).build();
            b.active = !have && !busy && can(i);
            addDrawableChild(b);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal(back == null ? "Close" : "Back"), b -> close()).dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }

    private static boolean can(Tech.Item i) { return !Tech.mine.contains(i.id()) && Tech.blocked(i, Tech.mine) == null && Tech.stops(i, Tech.mine, built, tier).isEmpty() && i.at().stream().anyMatch(built::contains); }

    private static double remaining(String id) { long[] w = work.get(id); return w == null ? 0 : Math.max(0, w[0] - (System.currentTimeMillis() - heard) / 1000.0); }

    private static String time(double s) { return s >= 90 ? Math.round(s / 60) + " min" : Math.round(s) + " s"; }

    @Override public void close() { client.setScreen(back); }
    @Override public boolean shouldPause() { return false; }
    @Override public boolean mouseScrolled(double mx, double my, double h, double v) { scroll = Math.max(0, Math.min(rows.size() - fits(), scroll - (int) Math.signum(v) * 2)); clearAndInit(); return true; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        DowData.Faction f = DowData.faction(faction);
        int n = 0;
        for (Tech.Item i : Tech.of(race())) if (Tech.mine.contains(i.id())) n++;
        d.drawCenteredTextWithShadow(textRenderer, faction < 0 ? "Choose a race first" : "Research: " + n + " of " + Tech.of(race()).size() + " done", width / 2, 8, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, req + " requisition, " + pow + " power in the bank", width / 2, 20, 0xC0C0C0);
        Tech.Item over = null;
        for (int k = 0; k < fits() && scroll + k < rows.size(); k++) {
            int y = TOP + k * ROW;
            Object o = rows.get(scroll + k);
            if (o instanceof String s) { d.drawTextWithShadow(textRenderer, s, left() + 2, y + 12, 0xFFD966); d.fill(left(), y + 23, left() + wide(), y + 24, 0x60FFD966); continue; }
            Tech.Item i = (Tech.Item) o;
            boolean have = Tech.mine.contains(i.id()), can = can(i), busy = work.containsKey(i.id());
            d.fill(left(), y, left() + wide(), y + ROW - 2, have ? 0x50207020 : can ? 0x60404040 : 0x50101010);
            if (busy) { long[] w = work.get(i.id()); d.fill(left(), y + ROW - 4, left() + (int) (wide() * (1 - remaining(i.id()) / Math.max(1, w[1]))), y + ROW - 2, 0xFF55FF55); }
            if (!i.icon().equals("-")) d.drawTexture(Identifier.of("dowcraft", "textures/dow/tech/" + i.icon().replaceAll("[^a-z0-9/._-]", "_") + ".png"), left() + 2, y + 1, 0, 0, 22, 22, 22, 22);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(i.name(), wide() - 100), left() + 28, y + 3, have ? 0x88FF88 : can ? 0xFFFFFF : 0x909090);
            int r = Math.round(i.req() * cost), p = Math.round(i.power() * cost);
            String sub = busy ? time(remaining(i.id())) + " left" : (r > 0 ? r + " req  " : "") + (p > 0 ? p + " power  " : "") + time(i.seconds() * Math.max(0, slow)) + (i.addon() ? "  add-on" : "");
            d.drawTextWithShadow(textRenderer, sub, left() + 28, y + 13, r > req || p > pow ? 0xD08080 : 0xA0A0A0);
            if (mx >= left() && mx < left() + wide() - 68 && my >= y && my < y + ROW - 2) over = i;
        }
        if (rows.isEmpty()) d.drawCenteredTextWithShadow(textRenderer, faction < 0 ? "" : todo ? "Nothing is ready right now. Show everything to see what it takes." : "Nothing here", width / 2, TOP + 20, 0xA0A0A0);
        if (over != null) d.drawOrderedTooltip(textRenderer, tip(over), mx, my);
    }

    private List<OrderedText> tip(Tech.Item i) {
        List<OrderedText> l = new ArrayList<>();
        wrap(l, i.name(), Formatting.GOLD);
        for (String h : i.help()) wrap(l, h, Formatting.GRAY);
        wrap(l, "In: " + String.join(" or ", i.at().stream().map(a -> Tech.name(i.race(), a)).toList()), i.at().stream().anyMatch(built::contains) ? Formatting.DARK_GREEN : Formatting.RED);
        var blocks = gg.dowcraft.apoc.net.Costs.research(i);
        if (!blocks.isEmpty()) wrap(l, "Also takes " + gg.dowcraft.apoc.net.Costs.words(blocks), Formatting.YELLOW);
        List<String> stop = Tech.stops(i, Tech.mine, built, tier);
        if (!stop.isEmpty() && !Tech.mine.contains(i.id())) wrap(l, "Still needs: " + String.join(", ", stop), Formatting.RED);
        Tech.Item no = Tech.blocked(i, Tech.mine);
        if (no != null) wrap(l, "You chose " + no.name() + " instead", Formatting.RED);
        else if (!i.not().isEmpty()) wrap(l, "Rules out: " + String.join(", ", i.not().stream().map(x -> Tech.name(i.race(), "tech:" + x)).toList()), Formatting.YELLOW);
        return l;
    }

    private void wrap(List<OrderedText> l, String s, Formatting f) { l.addAll(textRenderer.wrapLines(Text.literal(s).formatted(f), 240)); }
}
