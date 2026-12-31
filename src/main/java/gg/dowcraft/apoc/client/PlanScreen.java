package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.plan.DesignFiles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;

/** The builders' desk: zones, blueprints and what is being built. */
public final class PlanScreen extends Screen {
    private static final String[][] ZONES = {
        {"FLATTEN", "Flat ground", "Levels the area to the height of the first corner you click. What they dig goes to your store."},
        {"ROAD", "Road", "A path that follows the ground, with planks over water."},
        {"HOUSES", "Houses", "Fills the area with small houses in your army's stone. Each house needs 9 by 9 blocks."},
        {"FARM", "Farm", "Builders dig a well, sow wheat and keep harvesting it. Put a chest next to it to collect the harvest."},
        {"WOOD", "Woodland", "Builders plant trees, cut them when they are grown, and plant again."},
        {"QUARRY", "Quarry", "Builders dig down layer by layer and leave steps along the edge. Put a chest next to it to collect the stone."},
        {"PASTURE", "Pasture", "A fence around the area with a gate and some hay. Lead your animals in."},
        {"LIGHTS", "Lights", "Lamp posts every 8 blocks, so monsters don't appear. Each race has its own kind."},
        {"TRENCH", "Trench", "Digs the area two blocks deep, with a step at each end. Good cover."},
        {"PAVE", "Paved ground", "A floor of your army's stone that follows the ground."},
        {"WALL", "Wall around it", "Your army's wall around the area, with a gate in the middle of each side."},
        {"SORT", "Tidy storage", "Mark an area with your chests and barrels. Workers keep every kind of thing together and stacks full."},
        {"SMELT", "Smelter", "Furnaces that fill themselves: ore in the top chests, fuel in the back chests, metal comes out into the chests in the floor. Up to 8 side by side, east to west. You supply furnaces, hoppers and chests."},
        {"CANE", "Sugar cane farm", "Cuts its own cane and washes it into a chest. 4 to 8 blocks east to west, 5 north to south. You supply pistons, observers, redstone, hoppers, a chest and cane."},
        {"CANES", "Double cane farm", "Two sugar cane farms behind each other. 4 to 8 blocks east to west, 11 north to south."},
        {"MELON", "Melon farm", "Pistons break every ripe melon, and workers pick them up. Up to 16 blocks east to west, 5 north to south. You supply pistons, observers, redstone and melon seeds."}};
    static String[] zone(String kind) { for (String[] z : ZONES) if (z[0].equals(kind)) return z; return null; }
    private static int scroll, planScroll;
    private int refresh;
    private static boolean filling;

    public PlanScreen() { super(Text.literal("Builders")); }

    void refresh() { if (client != null) clearAndInit(); }

    private int col() { return Math.min(150, (width - 24) / 3); }
    private int x(int i) { return (width - col() * 3 - 12) / 2 + i * (col() + 6); }
    private int fileRows() { return Math.max(1, (height - 34 - 118) / 20); }
    private int planRows() { return Math.max(1, (height - 34 - 40) / 36); }

    @Override
    protected void init() {
        if (refresh++ == 0) PlanTool.ask(PlanTool.order("open"));
        int w = col(), y = 40;
        String race = gg.dowcraft.client.DowCraftClient.myFaction < 0 ? "" : gg.dowcraft.Sheets.FACTIONS.get(gg.dowcraft.client.DowCraftClient.myFaction).id();
        long count = java.util.Arrays.stream(ZONES).filter(z -> gg.dowcraft.apoc.plan.Plan.Kind.suits(z[0], race) && gg.dowcraft.apoc.world.Workers.step(z[0], race) <= PlanTool.steps + 1).count();
        int gap = (int) Math.max(12, Math.min(17, (height - 34 - 40 - 44) / Math.max(1, count)));
        for (String[] z : ZONES) {
            if (!gg.dowcraft.apoc.plan.Plan.Kind.suits(z[0], race)) continue;
            int need = gg.dowcraft.apoc.world.Workers.step(z[0], race);
            if (need > PlanTool.steps + 1) continue;
            addDrawableChild(ButtonWidget.builder(Text.literal(z[1]), b -> { PlanTool.area(z[0], z[1]); close(); }).dimensions(x(0), y, w, gap - 1).tooltip(Tooltip.of(Text.literal(need > PlanTool.steps ? "Needs worker upgrade " + need + " at your Headquarters (K). " + z[2] : z[2]))).build()).active = need <= PlanTool.steps;
            y += gap;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal(PlanTool.bubbles.length > 0 ? "Go to HQ" : "Travel to another HQ"), b -> PlanTool.ask(PlanTool.order("stops"))).dimensions(x(0), y + 4, PlanTool.bubbles.length > 0 ? w / 2 - 1 : w, 16).tooltip(Tooltip.of(Text.literal("Travel to another of your Headquarters."))).build());
        if (PlanTool.bubbles.length > 0) addDrawableChild(ButtonWidget.builder(Text.literal(PlanTool.showArea ? "Hide area" : "Show area"), b -> { PlanTool.showArea = !PlanTool.showArea; clearAndInit(); }).dimensions(x(0) + w / 2 + 1, y + 4, w - w / 2 - 1, 16)
            .tooltip(Tooltip.of(Text.literal("The bubbles around your Headquarters and listening posts. You build and gather inside them."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(filling ? "Fill an area" : "Place one").formatted(filling ? Formatting.GOLD : Formatting.WHITE), b -> { filling = !filling; clearAndInit(); }).dimensions(x(1) + w - 74, 105, 74, 14)
            .tooltip(Tooltip.of(Text.literal("Place one: the blueprint once, where you click. Fill an area: your own zone, the blueprint repeated over an area you mark."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(PlanTool.drawn.isEmpty() ? "Draw by hand" : "Go on drawing").formatted(Formatting.GOLD), b -> { PlanTool.draw(); close(); }).dimensions(x(1), 40, w, 20)
            .tooltip(Tooltip.of(Text.literal("Hold any block and draw your building in the world. Nothing is used up until builders place it."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Copy a building"), b -> { PlanTool.area("COPY", "Copy a building"); close(); }).dimensions(x(1), 62, w, 20)
            .tooltip(Tooltip.of(Text.literal("Click two opposite corners of something you built, and it becomes a blueprint you can place again."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Blueprints folder"), b -> Util.getOperatingSystem().open(DesignFiles.folder())).dimensions(x(1), 84, w, 20)
            .tooltip(Tooltip.of(Text.literal("Put .schem, .litematic or .nbt files here to use buildings from the internet."))).build());
        List<String> f = new ArrayList<>(List.of(""));
        f.addAll(PlanTool.files);
        scroll = Math.max(0, Math.min(scroll, f.size() - fileRows()));
        for (int i = 0; i < fileRows() && scroll + i < f.size(); i++) {
            String n = f.get(scroll + i);
            String called = n.isEmpty() ? "Small house" : n.replaceAll("\\.[a-z]+$", "");
            addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(n.isEmpty() ? "Small house" : n.replaceAll("\\.[a-z]+$", ""), w - 8)), b -> {
                if (filling) { PlanTool.fill(n, called); close(); return; }
                NbtCompound o = PlanTool.order("load");
                o.putString("file", n);
                PlanTool.ask(o);
            }).dimensions(x(1), 120 + i * 20, w, 18).build());
        }
        List<PlanTool.Known> l = new ArrayList<>(PlanTool.plans.values());
        planScroll = Math.max(0, Math.min(planScroll, l.size() - planRows()));
        for (int i = 0; i < planRows() && planScroll + i < l.size(); i++) {
            PlanTool.Known k = l.get(planScroll + i);
            int py = 40 + i * 36;
            addDrawableChild(ButtonWidget.builder(Text.literal(k.paused ? "Go on" : "Pause"), b -> { send("pause", k.id); k.paused = !k.paused; clearAndInit(); }).dimensions(x(2) + w - 88, py + 18, 42, 14).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), b -> { send("cancel", k.id); PlanTool.plans.remove(k.id); clearAndInit(); }).dimensions(x(2) + w - 44, py + 18, 42, 14).build());
        }
        if (!PlanTool.drawn.isEmpty()) {
            addDrawableChild(ButtonWidget.builder(Text.literal("Build the drawing").formatted(Formatting.GREEN), b -> { PlanTool.finishDrawing(); close(); }).dimensions(width / 2 - 190, height - 26, 120, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Erase the drawing"), b -> { PlanTool.drawn.clear(); PlanTool.off(); clearAndInit(); }).dimensions(width / 2 + 70, height - 26, 120, 20).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }

    private static void send(String a, int id) {
        NbtCompound n = PlanTool.order(a);
        n.putInt("id", id);
        PlanTool.ask(n);
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (mx > x(2)) planScroll -= (int) Math.signum(v); else scroll -= (int) Math.signum(v);
        clearAndInit();
        return true;
    }

    @Override
    public void render(DrawContext d, int mx, int my, float delta) {
        super.render(d, mx, my, delta);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFAA00);
        d.drawTextWithShadow(textRenderer, "Zones", x(0), 27, 0xFFE080);
        d.drawTextWithShadow(textRenderer, "Buildings", x(1), 27, 0xFFE080);
        d.drawTextWithShadow(textRenderer, "Blueprints", x(1), 109, 0xC0C0C0);
        d.drawTextWithShadow(textRenderer, "At work: " + PlanTool.workers + (PlanTool.workers == 1 ? " builder" : " builders"), x(2), 27, 0xFFE080);
        List<PlanTool.Known> l = new ArrayList<>(PlanTool.plans.values());
        if (l.isEmpty()) d.drawTextWithShadow(textRenderer, "Nothing planned yet", x(2), 42, 0xA0A0A0);
        for (int i = 0; i < planRows() && planScroll + i < l.size(); i++) {
            PlanTool.Known k = l.get(planScroll + i);
            int y = 40 + i * 36, w = col();
            d.fill(x(2) - 2, y - 2, x(2) + w, y + 33, 0x70000000);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(k.name, w - 6), x(2) + 2, y, 0xFFFFFF);
            String s = k.paused ? "Paused" : !k.waiting.isEmpty() ? "Needs " + k.waiting : k.on ? k.left + " to do" : (k.total - k.left) + " of " + k.total;
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s, w - 4), x(2) + 2, y + 9, k.waiting.isEmpty() ? 0xA0E0A0 : 0xFF9060);
        }
    }

    /** Asks what to call a copied building. */
    static final class NameScreen extends Screen {
        private final NbtCompound order;
        private TextFieldWidget name;

        NameScreen(NbtCompound order) {
            super(Text.literal("Name this blueprint"));
            this.order = order;
        }

        @Override
        protected void init() {
            name = new TextFieldWidget(textRenderer, width / 2 - 100, height / 2 - 20, 200, 20, title);
            name.setMaxLength(48);
            name.setText("My building");
            addDrawableChild(name);
            setInitialFocus(name);
            addDrawableChild(ButtonWidget.builder(Text.literal("Save").formatted(Formatting.GOLD), b -> save()).dimensions(width / 2 - 100, height / 2 + 8, 98, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), b -> close()).dimensions(width / 2 + 2, height / 2 + 8, 98, 20).build());
        }

        private void save() {
            order.putString("name", name.getText());
            PlanTool.ask(order);
            client.setScreen(new PlanScreen());
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            if (key == 257 || key == 335) { save(); return true; }
            return super.keyPressed(key, scan, mods);
        }

        @Override
        public boolean shouldPause() { return false; }

        @Override
        public void render(DrawContext d, int mx, int my, float t) {
            super.render(d, mx, my, t);
            d.drawCenteredTextWithShadow(textRenderer, title, width / 2, height / 2 - 36, 0xFFAA00);
        }
    }
}
