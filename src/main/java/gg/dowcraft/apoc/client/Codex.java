package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.kit.Traits;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.client.DowCraftClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Everything about every race, straight from the UA folder: units, vehicles, buildings, research. And a few pages on how the war works. */
public final class Codex extends Screen {
    private record Page(String name, Identifier icon, java.util.function.Supplier<List<String>> text) {}

    private static final String[] TABS = {"Guide", "Units", "Vehicles", "Buildings", "Research"};
    private static int tab, race = -1;
    private static String find = "";
    private final List<Page> pages = new ArrayList<>();
    private List<OrderedText> lines = List.of();
    private int pick, scroll, down;

    public Codex() { super(Text.literal("Codex")); }

    private int side() { return Math.min(170, width * 2 / 5); }
    private int rows() { return Math.max(3, (height - 92) / 18); }

    @Override protected void init() {
        List<DowData.Faction> l = DowData.factions();
        if (race < 0 || race >= l.size()) race = Math.max(0, Math.min(l.size() - 1, DowCraftClient.myFaction));
        int w = Math.min(78, (width - 24) / TABS.length - 2);
        for (int i = 0; i < TABS.length; i++) { int n = i; ButtonWidget b = add(TABS[i], 12 + i * (w + 2), 22, w, () -> { tab = n; pick = scroll = down = 0; clearAndInit(); }); b.active = n != tab; }
        if (tab > 0 && !l.isEmpty()) {
            add("<", 12, 44, 16, () -> { race = (race + l.size() - 1) % l.size(); pick = scroll = down = 0; clearAndInit(); });
            add(l.get(race).name(), 30, 44, side() - 36, () -> { race = (race + 1) % l.size(); pick = scroll = down = 0; clearAndInit(); });
            add(">", 12 + side() - 16, 44, 16, () -> { race = (race + 1) % l.size(); pick = scroll = down = 0; clearAndInit(); });
            TextFieldWidget f = new TextFieldWidget(textRenderer, side() + 24, 45, Math.min(150, width - side() - 40), 18, Text.literal("Search"));
            f.setPlaceholder(Text.literal("Search").formatted(Formatting.DARK_GRAY));
            f.setText(find);
            f.setChangedListener(s -> { find = s; pick = scroll = down = 0; fill(); });
            addDrawableChild(f);
        }
        add("Close", width - 72, height - 24, 60, this::close);
        fill();
    }

    private ButtonWidget add(String s, int x, int y, int w, Runnable r) { return addDrawableChild(ButtonWidget.builder(Text.literal(s), b -> r.run()).dimensions(x, y, w, 20).build()); }

    private static String price(Map<String, Integer> m) {
        List<String> l = new ArrayList<>();
        List<Map.Entry<String, Integer>> all = new ArrayList<>(m.entrySet());
        all.sort(java.util.Comparator.comparing(e -> e.getKey().endsWith("requisition") ? "0" : e.getKey().endsWith("power") ? "1" : e.getKey()));
        for (var e : all) if (e.getValue() > 0) l.add(e.getValue() + " " + (e.getKey().endsWith("requisition") ? "Requisition" : e.getKey().endsWith("power") ? "Power" : e.getKey().replaceAll("^.*:", "").replace('_', ' ')));
        return l.isEmpty() ? "free" : String.join(", ", l);
    }

    private static String needs(String race, List<String> needs) {
        List<String> l = new ArrayList<>();
        for (String n : needs) { String s = Tech.name(race, n); if (s != null && !s.isBlank() && !l.contains(s)) l.add(s); }
        return String.join(", ", l);
    }

    private static List<String> made(String race, String id) {
        List<String> l = new ArrayList<>();
        for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(race) && p.trains().contains(id)) { String n = UaUnits.nameOf(p.ebps()); if (!l.contains(n)) l.add(n); }
        return l;
    }

    private void fill() {
        pages.clear();
        if (tab == 0) guide();
        else if (!DowData.factions().isEmpty()) {
            DowData.Faction f = DowData.factions().get(race);
            String id = f.row().id();
            if (tab == 1) for (DowData.Role r : f.roles()) pages.add(new Page(r.name() + (gg.dowcraft.apoc.world.Trees.unfinished(id, gg.dowcraft.apoc.world.Trees.unit(id, r.row().id())) ? " (unfinished)" : ""), Identifier.of("dowcraft", "textures/dow/role/" + id + "/" + r.row().slot() + ".png"), () -> {
                List<String> l = new ArrayList<>(UaUnits.help(r.row().ebps()));
                List<String> at = made(id, r.row().id());
                l.add("");
                l.add("\u00a7eCosts:\u00a7r " + price(r.row().cost()) + (r.row().squadStart() > 1 ? " for " + r.row().squadStart() + " soldiers, up to " + r.row().squadMax() : ""));
                if (!at.isEmpty()) l.add("\u00a7eTrained in:\u00a7r " + String.join(", ", at));
                String n = needs(id, r.row().needs());
                if (!n.isEmpty()) l.add("\u00a7eNeeds:\u00a7r " + n);
                l.add("\u00a7eHealth:\u00a7r " + Math.round(gg.dowcraft.apoc.world.Scale.health(r.row().ebps())));
                if (r.ranged() != null) l.add("\u00a7eGun:\u00a7r " + r.rangedName());
                if (r.melee() != null) l.add("\u00a7eClose combat:\u00a7r " + r.meleeName());
                for (String q : Traits.words(r.row())) l.add("- " + q);
                for (String q : gg.dowcraft.apoc.world.Trees.page(id, r.row().id())) l.add("- " + q);
                abilities(r.row().ebps(), l);
                return l;
            }));
            if (tab == 2) for (Sheets.VehicleRow v : Sheets.VEHICLES) if (v.faction().equals(id)) pages.add(new Page(UaUnits.nameOf(v.ebps()), null, () -> {
                List<String> l = new ArrayList<>(UaUnits.help(v.ebps()));
                List<String> at = made(id, v.id());
                l.add("");
                l.add("\u00a7eCosts:\u00a7r " + price(v.cost()));
                if (!at.isEmpty()) l.add("\u00a7eBuilt in:\u00a7r " + String.join(", ", at));
                String n = needs(id, v.needs());
                if (!n.isEmpty()) l.add("\u00a7eNeeds:\u00a7r " + n);
                l.add("\u00a7eHealth:\u00a7r " + Math.round(gg.dowcraft.apoc.world.Scale.health(v.ebps())));
                if (Sheets.FLIGHT.stream().noneMatch(x -> x.kind().equals(v.kind()))) l.add("\u00a7eWater:\u00a7r " + gg.dowcraft.apoc.world.Heavy.words(v.ebps()));
                abilities(v.ebps(), l);
                return l;
            }));
            if (tab == 3) for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(id) && !p.id().contains(".dc_")) pages.add(new Page(UaUnits.nameOf(p.ebps()), null, () -> {
                List<String> l = new ArrayList<>(UaUnits.help(p.ebps()));
                l.add("");
                l.add("\u00a7eCosts:\u00a7r " + price(p.cost()));
                String n = needs(id, p.needs());
                if (!n.isEmpty()) l.add("\u00a7eNeeds:\u00a7r " + n);
                double[] e = UaUnits.earns(p.ebps());
                if (e != null) l.add("\u00a7eEarns:\u00a7r " + (e[0] > 0 ? Math.round(e[0] * 60) + " Requisition " : "") + (e[1] > 0 ? Math.round(e[1] * 60) + " Power " : "") + "a minute at UA's pace");
                List<String> t = new ArrayList<>();
                for (String x : p.trains()) { var r = DowData.roleRow(x); var v = DowData.vehicleRow(x); String s = r != null ? UaUnits.nameOf(r.ebps()) : v != null ? UaUnits.nameOf(v.ebps()) : x.equals("worker") ? "Workers" : ""; if (!s.isEmpty() && !t.contains(s)) t.add(s); }
                if (!t.isEmpty()) l.add("\u00a7eTrains:\u00a7r " + String.join(", ", t));
                List<String> q = new ArrayList<>();
                for (Tech.Item i : Tech.of(id)) if (i.at().contains(p.id()) && !q.contains(i.name())) q.add(i.name());
                if (!q.isEmpty()) l.add("\u00a7eResearch here:\u00a7r " + String.join(", ", q));
                return l;
            }));
            if (tab == 4) for (Tech.Item i : Tech.of(id)) pages.add(new Page(i.name(), i.icon().equals("-") ? null : Identifier.of("dowcraft", "textures/dow/tech/" + i.icon().replaceAll("[^a-z0-9/._-]", "_") + ".png"), () -> {
                List<String> l = new ArrayList<>(i.help());
                l.add("");
                l.add("\u00a7eCosts:\u00a7r " + i.req() + " Requisition, " + i.power() + " Power");
                List<String> at = new ArrayList<>();
                for (Sheets.PartRow p : Sheets.PARTS) if (i.at().contains(p.id())) at.add(UaUnits.nameOf(p.ebps()));
                if (!at.isEmpty()) l.add("\u00a7eResearched in:\u00a7r " + String.join(", ", at));
                String n = needs(id, i.needs());
                if (!n.isEmpty()) l.add("\u00a7eNeeds:\u00a7r " + n);
                return l;
            }));
            String q = find.strip().toLowerCase();
            pages.removeIf(p -> p.name().isBlank() || !q.isEmpty() && !p.name().toLowerCase().contains(q));
            var seen = new java.util.HashSet<String>();
            pages.removeIf(p -> !seen.add(p.name()));
        }
        pick = Math.max(0, Math.min(pick, pages.size() - 1));
        open();
    }

    private static void abilities(String ebps, List<String> l) {
        var seen = new java.util.HashSet<String>();
        for (Ability a : Ability.of(ebps)) if (!a.name().isBlank() && !a.help().isEmpty() && seen.add(a.name())) { l.add(""); l.add((a.passive() ? "\u00a7bAlways on: " : "\u00a76Ability: ") + a.name()); String need = gg.dowcraft.apoc.kit.Cast.fresh(a); if (need != null && !need.isEmpty()) l.add("\u00a77Needs " + need); l.addAll(a.help()); }
    }

    private void open() {
        List<OrderedText> l = new ArrayList<>();
        if (!pages.isEmpty()) for (String s : pages.get(pick).text().get()) { if (s.isEmpty()) l.add(OrderedText.EMPTY); else l.addAll(textRenderer.wrapLines(Text.literal(s), width - side() - 40)); }
        lines = l;
        down = 0;
    }

    private void page(String name, String... text) { pages.add(new Page(name, null, () -> List.of(text))); }

    private void guide() {
        page("Money", "You buy everything with Requisition and Power. Both go straight into your bank, and the panel at the top right shows what you earn a minute.", "", "Requisition comes from your Headquarters and from points you hold. Power comes from generators.", "", "Points and generators slowly run dry, as in UA. New ones pay in full again.", "", "Necrons have no Requisition, only Power. Orks have no squad limit: they count their boyz.");
        page("Tiers", "A new base has no tier. You climb from tier I to V at your Headquarters.", "", "Each step needs certain buildings and costs more than the last. Tier V also needs a captured critical point, and those only lie in the End.");
        page("Points", "Strategic points give Requisition. Take one by standing on it.", "", "A listening post on a point protects it and gives you land to build on.", "", "Relic points lie at rare places. Relics pay for titans and the strongest units, and you start with none.", "", "Slag deposits are the only ground for the big thermo generators.");
        page("Building", "You can only build inside the bubble around your Headquarters and listening posts.", "", "Press B for plans: flat ground, roads, houses, farms, walls, or your own blueprint. Workers bring what they dig up to your store and fill holes from it.");
        page("Workers", "Hire them at your Headquarters: each Headquarters supports 4. The Worker Remote (craft it from redstone, an iron ingot and a stick; you get one with your first Headquarters) opens their screen: what they do, and buttons for every job they know.", "At first they only bring wood. Each tier lets you research a worker upgrade at the Headquarters (K): stone, then coal, iron, gold, diamonds, and faster work each time, like better tools.", "Workers who gather don't build. They also patch walls and fix damaged buildings by themselves.");
        page("Leading your army", "J opens your army: every squad with its health and orders.", "Y sends the picked squads to where you look.", "N opens the map.", "K opens research.", "H travels between your bases.", "O makes you the soldier in front of you. The one you were fights on. If you die near your men, you carry on as the next one.");
        page("Your own soldier", "You play one soldier. His speed, health, weapons and abilities come from UA.", "", "Abilities sit on R, X, C and N, and the bar shows when they are ready.", "", "Heavy guns have to be set up: stand still until it is ready, then fire until you move.", "", "Killing champions gives your commander levels and wargear.");
        page("Enemy armies", "Every enemy army has its own base, money and research. It takes points, attacks, defends and expands like you do.", "", "Some commanders walk the land themselves. Write @ and a name in chat to talk to one: truces, tribute and threats all work.");
        page("Villages", "A village is worth holding. Win its people over, or take the point in its middle and build a Listening Post on it: that is your Village Post.", "", "Then you decide what the village is for. Every race has its own ways.");
        page("Nether and End", "The Nether has points rich in Power and strongholds full of daemons.", "", "Critical points and the two C'tan are in the End.");
    }

    @Override public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, Text.literal("Codex").formatted(Formatting.GOLD, Formatting.BOLD), width / 2, 7, 0xFFFFFF);
        int y0 = tab == 0 ? 48 : 70;
        for (int i = scroll; i < Math.min(pages.size(), scroll + rows()); i++) {
            int y = y0 + (i - scroll) * 18;
            boolean on = mx >= 12 && mx < 12 + side() && my >= y && my < y + 17;
            d.fill(12, y, 12 + side(), y + 17, i == pick ? 0xC0604818 : on ? 0xA0404040 : 0x80000000);
            Page p = pages.get(i);
            int x = 16;
            if (p.icon() != null) { ApocClient.picture(d, p.icon(), 14, y + 1, 15); x = 33; }
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(p.name(), side() - x + 8), x, y + 5, i == pick ? 0xFFE080 : 0xE0E0E0);
        }
        if (pages.size() > scroll + rows()) d.drawTextWithShadow(textRenderer, "Scroll for " + (pages.size() - scroll - rows()) + " more", 14, y0 + rows() * 18 + 2, 0x909090);
        if (pages.isEmpty()) { d.drawTextWithShadow(textRenderer, "Nothing found.", 16, y0 + 4, 0xB0B0B0); return; }
        int x = side() + 24, fit = (height - y0 - 48) / 11;
        d.fill(x - 6, y0, width - 12, height - 30, 0x90000000);
        d.drawTextWithShadow(textRenderer, Text.literal(pages.get(pick).name()).formatted(Formatting.WHITE, Formatting.BOLD), x, y0 + 5, 0xFFFFFF);
        for (int i = down; i < Math.min(lines.size(), down + fit); i++) d.drawTextWithShadow(textRenderer, lines.get(i), x, y0 + 20 + (i - down) * 11, 0xD8D8D8);
        if (lines.size() > down + fit) d.drawTextWithShadow(textRenderer, "\u25bc", width - 24, height - 41, 0xFFE080);
    }

    @Override public boolean mouseClicked(double mx, double my, int b) {
        if (super.mouseClicked(mx, my, b)) return true;
        int i = scroll + (int) Math.floor((my - (tab == 0 ? 48 : 70)) / 18);
        if (mx < 12 || mx > 12 + side() || i < scroll || i >= Math.min(pages.size(), scroll + rows())) return false;
        pick = i;
        open();
        return true;
    }

    @Override public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (mx < side() + 16) scroll = (int) Math.max(0, Math.min(Math.max(0, pages.size() - rows()), scroll - v * 3));
        else down = (int) Math.max(0, Math.min(Math.max(0, lines.size() - (height - (tab == 0 ? 48 : 70) - 48) / 11), down - v * 3));
        return true;
    }

    @Override public boolean shouldPause() { return false; }
}
