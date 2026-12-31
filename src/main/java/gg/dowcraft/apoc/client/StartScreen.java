package gg.dowcraft.apoc.client;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.Starters;
import gg.dowcraft.apoc.files.Twins;
import gg.dowcraft.apoc.kit.Traits;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.client.ChooserScreen;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.net.Payloads;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Choosing your side: race, then which god or which marines, colours, the soldier you play, and your enemies. Everything shown comes from UA's file of that unit. */
public final class StartScreen extends Screen {
    private enum Step { JOIN, RACE, KIND, ARMY, WARRIOR, ENEMIES }

    private final boolean fresh;
    private Step step = Step.RACE;
    private int race = -1, army, slot = -1, enemies = 3, picked, scroll;
    private String kind = "", leader;
    private WarriorEntity model;
    private int shown = -1;

    public StartScreen(boolean fresh) { super(Text.literal("Choose your side")); this.fresh = fresh; if (!join().isEmpty()) step = Step.JOIN; }

    private static List<ChooserScreen.BaseOption> join() { List<ChooserScreen.BaseOption> l = new ArrayList<>(ChooserScreen.joinOptions == null ? List.of() : ChooserScreen.joinOptions); l.removeIf(o -> o.name() == null || o.name().isBlank() || o.name().equals("?")); return l; }
    private static List<DowData.Faction> races() { List<DowData.Faction> l = DowData.factions(); return l.size() <= Twins.races() ? l : l.subList(0, Twins.races()); }
    private DowData.Faction faction() { return DowData.factions().get(race); }

    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public boolean shouldPause() { return false; }

    private ButtonWidget add(String s, int x, int y, int w, Runnable r) { return addDrawableChild(ButtonWidget.builder(Text.literal(s), b -> r.run()).dimensions(x, y, w, 20).build()); }
    private void go(Step s) { step = s; scroll = 0; clearAndInit(); }

    private int listW() { return Math.min(190, width / 3); }
    private int rows() { return Math.max(3, (height - 96) / 24); }

    @Override
    protected void init() {
        if (DowData.factions().isEmpty()) return;
        int mid = width / 2;
        if (fresh && step != Step.JOIN && !ApocClient.setup) add("Match rules" + (ApocClient.next().rules.isEmpty() ? "" : " (" + ApocClient.next().rules.size() + ")"), width - 118, height - 26, 110, () -> client.setScreen(new RulesScreen(this, ApocClient.next(), true)));
        switch (step) {
            case JOIN -> {
                int y = 60;
                for (var o : join()) { if (y > height - 70) break; add("Join " + o.name() + ", " + DowData.factions().get(o.faction()).name(), mid - 150, y, 300, () -> { leader = o.leader(); race = o.faction(); army = o.army(); kind = Starters.kinds(races().get(race % races().size()).row().id()).stream().findFirst().map(Starters.Kind::id).orElse(""); go(Step.WARRIOR); }); y += 24; }
                add("Found my own base", mid - 150, y + 10, 300, () -> { leader = null; go(Step.RACE); });
            }
            case RACE -> {
                int cols = Math.max(2, Math.min(4, (width - 40) / 150)), w = Math.min(170, (width - 40) / cols - 8), x0 = mid - (cols * (w + 8) - 8) / 2, h = Math.min(44, (height - 90) / ((races().size() + cols - 1) / cols) - 4);
                for (int i = 0; i < races().size(); i++) {
                    int n = i;
                    ButtonWidget b = add(races().get(i).name(), x0 + i % cols * (w + 8), 44 + i / cols * (h + 4), w, () -> { race = n; slot = -1; List<Starters.Kind> k = Starters.kinds(races().get(n).row().id()); kind = k.isEmpty() ? "" : k.get(0).id(); go(k.isEmpty() ? Step.ARMY : Step.KIND); });
                    b.setHeight(h);
                }
            }
            case KIND -> {
                int y = 56;
                for (Starters.Kind k : Starters.kinds(faction().row().id())) { add(k.name(), mid - 160, y, 320, () -> { kind = k.id(); slot = -1; suggest(); go(Step.ARMY); }).setTooltip(Tooltip.of(Text.literal(k.tip()))); y += 36; }
                back(Step.RACE);
            }
            case ARMY -> {
                List<DowData.Army> l = faction().armies();
                for (int i = scroll; i < Math.min(l.size(), scroll + rows()); i++) { int n = i; ButtonWidget b = add(trim(l.get(i).name(), listW() - 40), 12, 44 + (i - scroll) * 24, listW(), () -> { army = n; shown = -1; clearAndInit(); }); b.active = n != army; }
                add("Next", mid - 40, height - 26, 80, () -> go(Step.WARRIOR));
                back(Starters.kinds(faction().row().id()).isEmpty() ? Step.RACE : Step.KIND);
            }
            case WARRIOR -> {
                List<Integer> l = Starters.slots(faction(), kind, false);
                if (!l.contains(slot)) slot = l.isEmpty() ? 0 : l.get(0);
                for (int i = scroll; i < Math.min(l.size(), scroll + rows()); i++) {
                    int n = l.get(i);
                    Sheets.RoleRow r = faction().roles().get(n).row();
                    boolean no = i > 0 && Starters.banned(r);
                    ButtonWidget b = addDrawableChild(ButtonWidget.builder(Text.literal(trim((i == 0 ? "\u2605 " : "") + faction().roles().get(n).name(), listW() - 12)).formatted(no ? Formatting.DARK_GRAY : i == 0 ? Formatting.GOLD : Formatting.WHITE), q -> { slot = n; shown = -1; clearAndInit(); }).dimensions(12, 44 + (i - scroll) * 24, listW(), 20).build());
                    b.active = n != slot;
                }
                ButtonWidget n = add(fresh && leader == null ? "Next" : "To war!", mid - 40, height - 26, 80, () -> { if (fresh && leader == null) go(Step.ENEMIES); else send(); });
                back(leader != null ? Step.JOIN : Step.ARMY);
            }
            case ENEMIES -> {
                int most = DowData.factions().size() - 1;
                enemies = Math.min(enemies, most);
                ButtonWidget less = add("-", mid - 60, 62, 20, () -> { enemies--; clearAndInit(); }), more = add("+", mid + 40, 62, 20, () -> { enemies++; clearAndInit(); });
                less.active = picked == 0 && enemies > 0; more.active = picked == 0 && enemies < most;
                int cols = Math.max(2, Math.min(4, (width - 40) / 140)), w = Math.min(150, (width - 40) / cols - 6), x0 = mid - (cols * (w + 6) - 6) / 2, k = 0;
                int step = Math.max(13, Math.min(23, (height - 32 - 112) / ((races().size() + cols - 1) / cols)));
                for (int i = 0; i < races().size(); i++) {
                    int bit = 1 << i;
                    boolean on = (picked & bit) != 0;
                    addDrawableChild(ButtonWidget.builder(Text.literal((on ? "\u2714 " : "") + races().get(i).name()).formatted(on ? Formatting.GREEN : Formatting.WHITE), b -> { picked ^= bit; if (picked != 0) enemies = Integer.bitCount(picked); clearAndInit(); }).dimensions(x0 + k % cols * (w + 6), 112 + k / cols * step, w, Math.min(20, step - 1)).build());
                    k++;
                }
                add("To war!", mid - 50, height - 26, 100, this::send);
                back(Step.WARRIOR);
            }
        }
    }

    private void back(Step s) { add("Back", 12, height - 26, 60, () -> go(s)); if (step == Step.WARRIOR) return; }

    /** Khorne's red for Khorne, black for the Legion: the first army whose name fits. */
    private void suggest() {
        List<DowData.Army> l = faction().armies();
        String want = switch (kind) { case "lotd" -> "damned"; case "khorne" -> "khorne|world eater|blood"; case "nurgle" -> "nurgle|death guard|plague"; case "slaanesh" -> "slaanesh|emperor.s children"; case "tzeentch" -> "tzeentch|thousand sons"; default -> "$^"; };
        army = 0;
        for (int i = 0; i < l.size(); i++) if (l.get(i).name().toLowerCase().matches(".*(" + want + ").*")) { army = i; break; }
    }

    private String trim(String s, int w) { return textRenderer.getWidth(s) <= w ? s : textRenderer.trimToWidth(s, w - 6) + "."; }

    private void send() {
        if (leader != null) ClientPlayNetworking.send(new Payloads.ChooseJoin(leader, slot));
        else {
            if (fresh && !ApocClient.setup) ApocClient.send(ApocClient.next());
            ClientPlayNetworking.send(new Payloads.Choose(race, army, slot, enemies, picked));
        }
        close();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double h, double v) {
        int n = step == Step.ARMY ? faction().armies().size() : step == Step.WARRIOR ? Starters.slots(faction(), kind, false).size() : 0;
        int was = scroll;
        scroll = Math.max(0, Math.min(Math.max(0, n - rows()), scroll - (int) Math.signum(v) * 2));
        if (scroll != was) clearAndInit();
        return true;
    }

    // ---- what is shown

    static void icon(DrawContext d, String race, String slot, int x, int y, int size) { ApocClient.picture(d, Identifier.of("dowcraft", "textures/dow/role/" + race + "/" + slot + ".png"), x, y, size); }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        String head = switch (step) { case JOIN -> "Playing with friends"; case RACE -> "Choose your race"; case KIND -> faction().row().id().equals("space_marines") ? "Which marines?" : "Whom do you serve?"; case ARMY -> "Choose your colours"; case WARRIOR -> "Whom do you play?"; case ENEMIES -> "Your enemies"; };
        d.drawCenteredTextWithShadow(textRenderer, Text.literal(head).formatted(Formatting.GOLD, Formatting.BOLD), width / 2, 14, 0xFFFFFF);
        if (DowData.factions().isEmpty()) { d.drawCenteredTextWithShadow(textRenderer, Text.literal("Your Dawn of War: Definitive Edition wasn't found."), width / 2, 60, 0xFF6060); return; }
        if (step == Step.ENEMIES) {
            d.drawCenteredTextWithShadow(textRenderer, "How many armies will you fight?", width / 2, 46, 0xE0E0E0);
            d.drawCenteredTextWithShadow(textRenderer, "" + enemies, width / 2, 68, 0xFFD040);
            d.drawCenteredTextWithShadow(textRenderer, picked == 0 ? "They are chosen at random. Or mark the ones you want:" : "You fight the ones you marked:", width / 2, 96, 0xA0A0A0);
        }
        if (step != Step.ARMY && step != Step.WARRIOR) return;
        DowData.Faction f = faction();
        int x = 12 + listW() + 14, right = Math.min(150, width / 4);
        List<Integer> can = Starters.slots(f, kind, false);
        int s = step == Step.ARMY ? can.isEmpty() ? 0 : can.get(0) : slot;
        int many = step == Step.ARMY ? f.armies().size() : Starters.slots(f, kind, false).size();
        if (many > scroll + rows()) d.drawTextWithShadow(textRenderer, "Scroll for " + (many - scroll - rows()) + " more", 14, 44 + rows() * 24 + 1, 0xA0A0A0);
        figure(d, step == Step.WARRIOR ? Starters.sergeant(f, s) : s, width - right / 2 - 14, height - 52, right, mx, my);
        if (step == Step.ARMY) {
            if (f.armies().isEmpty()) { d.drawTextWithShadow(textRenderer, "No colour schemes found for this army.", x, 46, 0xC0C0C0); return; }
            DowData.Army a = f.armies().get(Math.min(army, f.armies().size() - 1));
            d.drawTextWithShadow(textRenderer, Text.literal(a.name()).formatted(Formatting.WHITE, Formatting.BOLD), x, 46, 0xFFFFFF);
            int[] c = {a.primary(), a.secondary(), a.trim(), a.weapons(), a.eyes()};
            for (int i = 0; i < c.length; i++) { d.fill(x + i * 26, 60, x + i * 26 + 22, 78, 0xFF000000); d.fill(x + i * 26 + 1, 61, x + i * 26 + 21, 77, 0xFF000000 | c[i]); }
            return;
        }
        if (slot < 0 || slot >= f.roles().size()) return;
        // a plain soldier starts as the leader of his squad
        int as = Starters.sergeant(f, slot);
        DowData.Role r = f.roles().get(as);
        boolean lead = !can.isEmpty() && slot == can.get(0);
        icon(d, f.row().id(), r.row().slot(), x, 42, 36);
        d.drawTextWithShadow(textRenderer, Text.literal(r.name()).formatted(Formatting.WHITE, Formatting.BOLD), x + 42, 44, 0xFFFFFF);
        d.drawTextWithShadow(textRenderer, lead ? "Commander, level 0. Bosses give more." : as == slot ? "Leads an honour guard. Your commander has to be hired later." : "Leads an honour guard of " + f.roles().get(slot).name() + ". Your commander comes later.", x + 42, 56, 0xC0A050);
        d.drawTextWithShadow(textRenderer, (int) Math.round(Scale.health(r.row().ebps()) * (lead ? 1 : Traits.HONOUR_HP)) + " health", x + 42, 68, 0xA0D0A0);
        int w = width - right - 24 - x, y = 86;
        List<String> l = new ArrayList<>();
        if (r.ranged() != null && r.ranged().range() > 0 && !r.rangedName().startsWith("Weapon:")) l.add("\u00a7eGun:\u00a7r " + r.rangedName());
        if (r.melee() != null && !r.meleeName().startsWith("Melee:")) l.add("\u00a7eClose combat:\u00a7r " + r.meleeName());
        for (String q : Traits.words(r.row())) l.add("- " + q);
        for (Ability a : Ability.of(r.row().ebps())) if (a.passive() && gg.dowcraft.apoc.kit.Cast.fresh(a) == null && !a.name().isBlank() && !a.help().isEmpty() && !l.contains("\u00a7bAlways on:\u00a7r " + a.name())) l.add("\u00a7bAlways on:\u00a7r " + a.name());
        for (String q : l) for (OrderedText o : textRenderer.wrapLines(Text.literal(q), w)) { if (y > height - 88) break; d.drawTextWithShadow(textRenderer, o, x, y, 0xD0D0D0); y += 10; }
        List<Ability> act = Ability.active(r.row().ebps());
        List<Ability> own = act.stream().filter(a -> gg.dowcraft.apoc.kit.Cast.fresh(a) == null).toList();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Ability a : own) names.add(a.name());
        List<Ability> more = act.stream().filter(a -> { String q = gg.dowcraft.apoc.kit.Cast.fresh(a); return q != null && !q.isEmpty() && names.add(a.name()); }).toList();
        Ability tip = null;
        // one row for both: small screens have no room for two
        if (!own.isEmpty() || !more.isEmpty()) {
            List<Ability> some = new ArrayList<>(own);
            some.addAll(more);
            d.drawTextWithShadow(textRenderer, Text.literal(own.isEmpty() ? "No abilities yet" : "Abilities").append(Text.literal(more.isEmpty() ? "" : "  (dark: later)").formatted(Formatting.GRAY)), x, y + 6, 0xFFD040);
            y += 18;
            int k = 0, per = Math.max(1, (width - x - 6) / 24);
            for (Ability a : some) {
                int ax = x + k % per * 24, ay = y + k / per * 24;
                if (ay > height - 48) break;
                d.fill(ax, ay, ax + 22, ay + 22, 0xFF202020);
                if (!a.icon().equals("-")) ApocClient.picture(d, KitHud.icon(a.icon()), ax + 1, ay + 1, 20);
                if (k >= own.size()) d.fill(ax + 1, ay + 1, ax + 21, ay + 21, 0xA0101010);
                if (mx >= ax && mx < ax + 22 && my >= ay && my < ay + 22) tip = a;
                k++;
            }
        }
        {
            if (tip != null) { List<Text> tt = new ArrayList<>(); tt.add(Text.literal(tip.name()).formatted(Formatting.GOLD)); String need = gg.dowcraft.apoc.kit.Cast.fresh(tip); if (need != null) tt.add(Text.literal("Needs " + need).formatted(Formatting.RED)); for (String h : tip.help()) for (String piece : h.split("~~~")) if (!piece.isBlank()) tt.add(Text.literal(piece.trim()).formatted(Formatting.GRAY)); d.drawTooltip(textRenderer, tt, mx, my); }
        }
    }

    /** The unit itself, in the colours you picked. */
    private void figure(DrawContext d, int s, int x, int y, int wide, int mx, int my) {
        if (client.world == null) return;
        int key = race * 100000 + army * 1000 + s;
        if (model == null || shown != key) {
            shown = key;
            try { model = DowCraft.WARRIOR.create(client.world); model.setup(race, army, s, client.player.getUuid()); } catch (RuntimeException e) { model = null; }
        }
        if (model == null) return;
        float tall = Math.max(1, model.getHeight());
        int size = (int) Math.min(70, Math.min((height - 130) / tall, wide / Math.max(0.8f, model.getWidth() * 1.4f)));
        try { InventoryScreen.drawEntity(d, x - wide / 2, y - (int) (tall * size) - 20, x + wide / 2, y + 10, size, 0.06f, mx, my, model); } catch (RuntimeException e) { model = null; }
    }
}
