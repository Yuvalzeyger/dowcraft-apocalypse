package gg.dowcraft.apoc.client;

import gg.dowcraft.Sheets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Creative mode: every soldier, vehicle and building in a list. Type to search, pick how many and whose, click one: it stands where you were looking. */
public final class SpawnScreen extends Screen {
    private record Row(String id, String kind, String race) {}
    private static final String[] KINDS = {"All", "Soldiers", "Vehicles", "Buildings"};
    private static String find = "";
    private static int kind, count = 1, scroll;
    private static boolean mine = true;
    private final List<Row> all = new ArrayList<>();
    private List<Row> shown = List.of();
    private TextFieldWidget box;

    public SpawnScreen() { super(Text.literal("Spawn")); }

    private int rows() { return Math.max(4, (height - 70) / 14); }

    @Override
    protected void init() {
        all.clear();
        for (Sheets.RoleRow r : Sheets.ROLES) all.add(new Row(r.id(), "Soldiers", r.faction()));
        for (Sheets.VehicleRow r : Sheets.VEHICLES) all.add(new Row(r.id(), "Vehicles", r.faction()));
        for (Sheets.PartRow r : Sheets.PARTS) all.add(new Row(r.id(), "Buildings", r.faction()));
        box = new TextFieldWidget(textRenderer, 10, 8, 180, 18, Text.literal("Search"));
        box.setText(find);
        box.setChangedListener(s -> { find = s; scroll = 0; filter(); });
        addDrawableChild(box);
        setInitialFocus(box);
        addDrawableChild(ButtonWidget.builder(Text.literal(KINDS[kind]), b -> { kind = (kind + 1) % KINDS.length; scroll = 0; clearAndInit(); }).dimensions(196, 7, 70, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("x " + count), b -> { count = count == 1 ? 5 : count == 5 ? 10 : count == 10 ? 30 : 1; clearAndInit(); }).dimensions(270, 7, 44, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(mine ? "Mine" : "Wild (own race)"), b -> { mine = !mine; clearAndInit(); }).dimensions(318, 7, 96, 20).build());
        filter();
    }

    private void filter() {
        String f = find.toLowerCase(Locale.ROOT).trim();
        List<Row> l = new ArrayList<>();
        for (Row r : all) if ((kind == 0 || r.kind.equals(KINDS[kind])) && (f.isEmpty() || r.id.contains(f))) l.add(r);
        shown = l;
    }

    @Override
    public void render(DrawContext d, int mx, int my, float delta) {
        super.render(d, mx, my, delta);
        int y = 34;
        d.drawTextWithShadow(textRenderer, shown.size() + " found. Click one to spawn it where you were looking. Scroll for more.", 10, height - 14, 0xC0C0C0);
        for (int i = scroll; i < Math.min(shown.size(), scroll + rows()); i++, y += 14) {
            Row r = shown.get(i);
            boolean over = my >= y && my < y + 14 && mx >= 10 && mx < width - 10;
            if (over) d.fill(8, y - 1, width - 8, y + 12, 0x60FFFFFF);
            d.drawTextWithShadow(textRenderer, r.id, 12, y + 2, over ? 0xFFFF80 : 0xFFFFFF);
            d.drawTextWithShadow(textRenderer, r.kind, width - 70, y + 2, 0xA0A0A0);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int b) {
        if (super.mouseClicked(mx, my, b)) return true;
        int i = scroll + (int) ((my - 34) / 14);
        if (my < 34 || i < 0 || i >= shown.size() || i >= scroll + rows() || client == null || client.player == null) return false;
        client.player.networkHandler.sendChatCommand("spawn " + shown.get(i).id + " " + count + " " + (mine ? "mine" : "wild"));
        close();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        scroll = Math.max(0, Math.min(Math.max(0, shown.size() - rows()), scroll - (int) Math.signum(v) * 3));
        return true;
    }

    @Override
    public boolean shouldPause() { return false; }
}
