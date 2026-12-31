package gg.dowcraft.apoc.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.RuleCatalog;
import gg.dowcraft.apoc.rules.WorldOption;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Match rules: UA's own on seven tabs, and the Minecraft ones on the first. */
public class RulesScreen extends Screen {
    private static final int ROW = 22;
    private final Screen parent;
    private final MatchSettings set;
    private final boolean newWorld;
    /** -1 = World, otherwise a rule kind. */
    private static int tab = -1;
    private int scroll;
    private RuleCatalog.Rule shownRule;
    private WorldOption shownOption;
    private boolean dragging;

    public RulesScreen(Screen parent, MatchSettings set, boolean newWorld) {
        super(Text.literal("Match rules"));
        this.parent = parent;
        this.set = set;
        this.newWorld = newWorld;
    }

    void tab(int n) { tab = n - 1; scroll = 0; clearAndInit(); }

    private boolean edit() { return newWorld || ApocClient.mayEdit; }
    private int left() { return Math.max(6, width / 2 - 230); }
    private int listWide() { return Math.min(268, (width - 12) * 58 / 100); }
    private int top() { return 48; }
    private int bottom() { return height - 34; }
    private int rows() { return Math.max(1, (bottom() - top()) / ROW); }

    private List<RuleCatalog.Rule> rules() {
        List<RuleCatalog.Rule> l = new ArrayList<>();
        if (tab >= 0) for (RuleCatalog.Rule r : RuleCatalog.all().values()) if (r.kind().ordinal() == tab && !r.alwaysOn() && !RuleCatalog.hidden(r.id())) l.add(r);
        return l;
    }

    private List<WorldOption> options() {
        List<WorldOption> l = new ArrayList<>();
        for (Object o : lines()) if (o instanceof WorldOption w) l.add(w);
        return l;
    }

    /** Headings and options, in the order of the launcher. */
    private List<Object> lines() {
        List<Object> l = new ArrayList<>();
        WorldOption.GROUPS.forEach((k, v) -> {
            List<WorldOption> in = v.stream().filter(o -> newWorld || !o.newOnly).toList();
            if (!in.isEmpty()) { l.add(k); l.addAll(in); }
        });
        return l;
    }

    @Override
    protected void init() {
        int x = left();
        List<String> names = new ArrayList<>(List.of("World"));
        for (RuleCatalog.Kind k : RuleCatalog.Kind.values()) names.add(k.title);
        int total = 0;
        for (String n : names) total += textRenderer.getWidth(n) + 10;
        double squeeze = Math.min(1, (width - 12.0) / total);
        int tx = Math.max(6, (int) (width / 2 - total * squeeze / 2));
        for (int i = 0; i < names.size(); i++) {
            int k = i - 1, w = (int) ((textRenderer.getWidth(names.get(i)) + 10) * squeeze);
            ButtonWidget b = ButtonWidget.builder(Text.literal(names.get(i)), q -> { tab = k; scroll = 0; shownRule = null; shownOption = null; clearAndInit(); }).dimensions(tx, 22, w - 1, 18).build();
            b.active = tab != k;
            addDrawableChild(b);
            tx += w;
        }
        int count = tab < 0 ? lines().size() + 1 : rules().size();
        scroll = Math.max(0, Math.min(scroll, count - rows()));
        if (tab < 0) world(x);
        else {
            List<RuleCatalog.Rule> l = rules();
            for (int i = 0; i < rows() && scroll + i < l.size(); i++) {
                RuleCatalog.Rule r = l.get(scroll + i);
                boolean on = set.rules.contains(r.id());
                String name = textRenderer.trimToWidth(r.title(), listWide() - 34);
                ButtonWidget b = ButtonWidget.builder(Text.literal((on ? "\u2611 " : "\u2610 ") + name).formatted(on ? Formatting.GOLD : Formatting.WHITE), q -> { toggle(r); clearAndInit(); })
                        .dimensions(x, top() + i * ROW, listWide() - 8, 20).build();
                b.active = edit();
                addDrawableChild(b);
            }
        }
        int by = height - 26;
        if (!newWorld) {
            addDrawableChild(ButtonWidget.builder(Text.literal("I'm stuck in a building"), b -> { ClientPlayNetworking.send(new ApocNet.Press(-1)); close(); }).dimensions(width / 2 + 72, by, 130, 20).build());
            int n = 0;
            for (JsonObject o : ApocClient.buttons) {
                if (n >= 3) break;
                int id = o.get("id").getAsInt();
                addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(o.get("title").getAsString(), infoWide() - 8)), b -> { ClientPlayNetworking.send(new ApocNet.Press(id)); close(); })
                        .dimensions(infoX(), bottom() - 22 - n++ * 22, infoWide(), 20).build());
            }
        }
        addDrawableChild(ButtonWidget.builder(Text.literal(edit() ? "Done" : "Close").formatted(Formatting.GOLD), b -> done()).dimensions(width / 2 - 66, by, 64, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), b -> close()).dimensions(width / 2 + 2, by, 64, 20).build());
        if (edit()) addDrawableChild(ButtonWidget.builder(Text.literal(tab < 0 ? "Reset these" : "Clear all rules"), b -> {
            if (tab < 0) for (WorldOption o : options()) set.set(o, o.normal); else set.rules.clear();
            clearAndInit();
        }).dimensions(width / 2 - 172, by, 100, 20).build());
    }

    private int infoX() { return left() + listWide() + 4; }
    private int infoWide() { return Math.min(196, width - infoX() - 6); }

    private void world(int x) {
        int row = 0;
        if (scroll == 0) {
            if (newWorld) {
                int n = MatchSettings.Preset.values().length, w = (listWide() - 8) / n;
                for (int i = 0; i < n; i++) {
                    MatchSettings.Preset p = MatchSettings.Preset.values()[i];
                    addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(p.title, w - 4)), b -> { p.apply(set); clearAndInit(); }).dimensions(x + i * w, top(), w - 1, 20).build());
                }
                row = 1;
            }
        }
        List<Object> l = lines();
        for (int i = Math.max(0, scroll - (newWorld ? 1 : 0)); i < l.size() && row < rows(); i++, row++) {
            int y = top() + row * ROW, w = listWide() - 8;
            if (!(l.get(i) instanceof WorldOption o)) {
                var t = new net.minecraft.client.gui.widget.TextWidget(x, y + 4, w, 12, Text.literal(l.get(i).toString()).formatted(Formatting.GOLD), textRenderer);
                addDrawableChild(t.alignLeft());
                continue;
            }
            boolean box = o.type == WorldOption.Type.LOG;
            if (o.type == WorldOption.Type.CHOICE || o.type == WorldOption.Type.TOGGLE) {
                ButtonWidget b = ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(o.title + ": " + o.show(set.get(o)), w - 8)), q -> {
                    set.set(o, set.get(o) >= o.max ? o.min : set.get(o) + 1);
                    clearAndInit();
                }).dimensions(x, y, w, 20).build();
                b.active = edit();
                addDrawableChild(b);
            } else {
                OptionSlider s = new OptionSlider(x, y, box ? w - 58 : w, o);
                s.active = edit();
                addDrawableChild(s);
                if (box) {
                    TextFieldWidget t = new TextFieldWidget(textRenderer, x + w - 55, y + 1, 54, 18, Text.literal(o.title));
                    t.setMaxLength(6);
                    t.setText(String.valueOf((int) set.get(o)));
                    t.setTextPredicate(v -> v.matches("\\d*"));
                    t.setChangedListener(v -> { if (!v.isEmpty()) { set.set(o, Integer.parseInt(v)); s.follow(); } });
                    t.setEditable(edit());
                    addDrawableChild(t);
                    s.box = t;
                }
            }
        }
    }

    /** A slider for a number. Distance uses even steps of "times", so 5 and 50,000 are both easy to reach. */
    private final class OptionSlider extends SliderWidget {
        private final WorldOption o;
        private TextFieldWidget box;

        OptionSlider(int x, int y, int w, WorldOption o) {
            super(x, y, w, 20, Text.empty(), part(o, set.get(o)));
            this.o = o;
            updateMessage();
        }

        void follow() { value = part(o, set.get(o)); updateMessage(); }

        @Override
        protected void updateMessage() { setMessage(Text.literal(textRenderer.trimToWidth(o.title + ": " + o.show(set.get(o)), width - 6))); }

        @Override
        protected void applyValue() {
            double v = o.type == WorldOption.Type.LOG ? o.min * Math.pow(o.max / o.min, value) : o.type == WorldOption.Type.TIMES ? times(o, value) : o.min + (o.max - o.min) * value;
            if (o.type == WorldOption.Type.LOG && v > 20) { double step = Math.pow(10, Math.floor(Math.log10(v)) - 1) * (v < 100 ? 5 : 5); v = Math.round(v / step) * step; }
            set.set(o, v);
            if (box != null) box.setText(String.valueOf((int) set.get(o)));
        }
    }

    private static double part(WorldOption o, double v) {
        return switch (o.type) {
            case LOG -> Math.log(v / o.min) / Math.log(o.max / o.min);
            case TIMES -> v <= 1 ? (v - o.min) / (1 - o.min) * 0.5 : 0.5 + (v - 1) / (o.max - 1) * 0.5;
            default -> (v - o.min) / (o.max - o.min);
        };
    }

    private static double times(WorldOption o, double p) {
        double v = p <= 0.5 ? o.min + p * 2 * (1 - o.min) : 1 + (p - 0.5) * 2 * (o.max - 1);
        return Math.round(v * (v < 2 ? 20 : 4)) / (v < 2 ? 20.0 : 4.0);
    }

    private void toggle(RuleCatalog.Rule r) {
        shownRule = r;
        if (set.rules.remove(r.id())) return;
        if (r.exclusive()) set.rules.removeIf(id -> RuleCatalog.all().containsKey(id) && RuleCatalog.all().get(id).exclusive());
        set.rules.add(r.id());
        // the survival extras are switches for "Play on Any Map" and do nothing without it
        if (r.kind() == RuleCatalog.Kind.SURVIVAL && EXTRAS.contains(r.id()) && !set.rules.contains("survival_stronghold")) set.rules.add("survival_anywhere");
    }

    private static final java.util.Set<String> EXTRAS = java.util.Set.of("destroy_buildings", "survival_ambush", "survival_assassinate", "survival_blitz", "survival_champions", "survival_endless", "survival_insane_waves",
            "survival_laststand", "survival_reinforcements", "survival_takeandhold", "survival_titanhelp", "survival_titanhunt", "survival_warchest", "vehicle_attacks", "wargear");

    private void done() {
        if (edit()) {
            if (newWorld) ApocClient.remember(set);
            else ApocClient.send(set);
        }
        close();
    }

    @Override
    public void close() { client.setScreen(parent); }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int was = scroll;
        scroll -= (int) Math.signum(v) * 2;
        int count = tab < 0 ? lines().size() + (newWorld ? 1 : 0) : rules().size();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, count - rows())));
        if (scroll != was) clearAndInit();
        return true;
    }

    @Override
    public void render(DrawContext d, int mx, int my, float delta) {
        super.render(d, mx, my, delta);
        d.drawCenteredTextWithShadow(textRenderer, Text.literal("Match rules" + (set.rules.isEmpty() ? "" : ": " + set.rules.size() + " from Ultimate Apocalypse")).formatted(Formatting.GOLD), width / 2, 8, 0xFFFFFF);
        int x = left(), row = (my - top()) / ROW;
        int count = tab < 0 ? lines().size() + (newWorld ? 1 : 0) : rules().size();
        if (mx >= x && mx < x + listWide() - 8 && my >= top() && row < rows()) {
            if (tab >= 0 && scroll + row < rules().size()) { shownRule = rules().get(scroll + row); shownOption = null; }
            else if (tab < 0) { int i = scroll + row - (newWorld ? 1 : 0); List<Object> l = lines(); if (i >= 0 && i < l.size() && l.get(i) instanceof WorldOption o) { shownOption = o; shownRule = null; } }
        }
        if (tab >= 0) {
            List<RuleCatalog.Rule> l = rules();
            for (int i = 0; i < rows() && scroll + i < l.size(); i++) d.fill(x + listWide() - 18, top() + i * ROW + 7, x + listWide() - 12, top() + i * ROW + 13, colour(l.get(scroll + i)));
            if (l.isEmpty()) d.drawTextWrapped(textRenderer, Text.literal(UaFiles.ready() ? "Nothing here." : "Ultimate Apocalypse wasn't found. Set ua_dir in config/dowcraft-apocalypse.json to your UA folder."), x, top() + 4, listWide() - 12, 0xFFB0A0);
        }
        if (count > rows()) {
            int h = bottom() - top(), bar = Math.max(12, h * rows() / count), y = top() + (h - bar) * scroll / Math.max(1, count - rows());
            d.fill(x + listWide() - 6, top(), x + listWide() - 3, bottom(), 0x55000000);
            d.fill(x + listWide() - 6, y, x + listWide() - 3, y + bar, 0xFFB0B0B0);
        }
        info(d);
    }

    private static int colour(RuleCatalog.Rule r) {
        String s = RuleCatalog.status(r.id());
        return s.equals("full") ? 0xFF50C850 : s.equals("part") ? 0xFFE0B030 : s.equals("wait") ? 0xFFC05050 : 0xFF808080;
    }

    private void info(DrawContext d) {
        int x = infoX(), w = infoWide(), y = top();
        if (w < 60) return;
        d.fill(x, y - 2, x + w, bottom(), 0x88000000);
        String title, text, note = "";
        int noteColour = 0xB0B0B0;
        if (shownRule != null) {
            title = shownRule.title();
            text = shownRule.description();
            note = switch (RuleCatalog.status(shownRule.id())) { case "part" -> "Runs, but is rough or not fully tested."; default -> ""; };
            noteColour = colour(shownRule) & 0xFFFFFF;
        } else if (shownOption != null) {
            title = shownOption.title;
            text = shownOption.text;
            if (shownOption.newOnly) note = "Only for a new world.";
        } else {
            title = tab < 0 ? "World options" : RuleCatalog.Kind.values()[tab].title;
            text = tab < 0 ? "These come from us, not from UA. Point at one to read what it does." : "Tick as many as you like, and point at one to read what it does in this game. Green works. Yellow runs, but is rough or not fully tested.";
        }
        for (OrderedText o : textRenderer.wrapLines(Text.literal(title).formatted(Formatting.GOLD), w - 8)) { d.drawTextWithShadow(textRenderer, o, x + 4, y + 2, 0xFFFFFF); y += 10; }
        y += 4;
        for (String part : new String[]{text, note}) {
            for (OrderedText o : textRenderer.wrapLines(Text.literal(part), w - 8)) {
                if (y > bottom() - 12) return;
                d.drawTextWithShadow(textRenderer, o, x + 4, y + 2, part == note && !note.isEmpty() ? noteColour : 0xE0E0E0);
                y += 10;
            }
            y += 6;
        }
    }
}
