package gg.dowcraft.apoc.client;

import gg.dowcraft.Sheets;
import gg.dowcraft.client.DowCraftClient;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** The charted land seen from above. Click a squad and then a place to send it, or pick a power or a drop and click where it goes. */
public final class WarMap extends Screen {
    private static final Identifier TEX = Identifier.of("dowcraft_apocalypse", "war_map");
    private static final int SIZE = 512;
    private static final Long2ObjectOpenHashMap<byte[]> tiles = new Long2ObjectOpenHashMap<>();
    private static List<NbtCompound> icons = new ArrayList<>(), powers = new ArrayList<>();
    private static int drop, limit, squad = -1, power = -1;
    private static boolean dropping, dirty = true;
    /** Middle of the view in blocks, and blocks on one pixel of the screen. */
    private static double cx, cz, zoom = 2;
    private static int texX, texZ;
    private static NativeImageBackedTexture tex;
    private int age;
    private double sx, sy;
    private boolean moved;

    public WarMap() { super(Text.literal("War map")); }

    static void open(MinecraftClient c) {
        cx = c.player.getX();
        cz = c.player.getZ();
        squad = power = -1;
        dropping = false;
        strike.clear();
        place = -1;
        c.setScreen(new WarMap());
    }

    static void hear(NbtCompound n) {
        tiles.clear();
        long[] k = n.getLongArray("k");
        byte[] b = n.getByteArray("c");
        for (int i = 0; i < k.length; i++) tiles.put(k[i], java.util.Arrays.copyOfRange(b, i * 16, i * 16 + 16));
        icons = new ArrayList<>();
        for (NbtElement e : n.getList("icons", NbtElement.COMPOUND_TYPE)) icons.add((NbtCompound) e);
        powers = new ArrayList<>();
        for (NbtElement e : n.getList("powers", NbtElement.COMPOUND_TYPE)) powers.add((NbtCompound) e);
        drop = n.getInt("drop");
        limit = n.getInt("limit");
        dirty = true;
        if (MinecraftClient.getInstance().currentScreen instanceof WarMap m) m.clearAndInit();
    }

    @Override
    protected void init() {
        if (age == 0) PlanTool.ask(PlanTool.order("map"));
        int y = 26;
        addDrawableChild(ButtonWidget.builder(Text.literal(drop > 0 ? "Drop: " + time(drop) : "Drop troops").formatted(dropping ? Formatting.GOLD : Formatting.WHITE), b -> { boolean on = !dropping; none(); dropping = on; clearAndInit(); }).dimensions(6, y, 110, 18)
            .tooltip(Tooltip.of(Text.literal("Reinforcements from orbit, or your race's own way of arriving. Then click where."))).build()).active = drop <= 0;
        for (NbtCompound p : powers) {
            y += 20;
            int i = p.getInt("n"), wait = p.getInt("wait");
            addDrawableChild(ButtonWidget.builder(Text.literal(textRenderer.trimToWidth(p.getString("name") + (wait > 0 ? " " + time(wait) : ""), 104)).formatted(power == i ? Formatting.GOLD : Formatting.WHITE), b -> { boolean on = power != i; none(); if (on) power = i; clearAndInit(); }).dimensions(6, y, 110, 18)
                .tooltip(Tooltip.of(Text.literal(p.getString("name") + ": " + p.getInt("cost") + " Power"))).build()).active = wait <= 0;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("To me"), b -> { cx = client.player.getX(); cz = client.player.getZ(); dirty = true; }).dimensions(width - 116, height - 24, 52, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width - 60, height - 24, 54, 18).build());
    }

    private static void none() { squad = power = -1; dropping = false; strike.clear(); place = -1; launchAt = -1; }

    /** A superweapon waiting for its target: the building, which of its abilities, and its name. */
    private static int launchAt = -1, launchN;
    private static String launchName = "";

    /** From a superweapon building's menu: the next click on the map is where it lands. */
    private static float launchR;
    public static void launch(MinecraftClient c, int building, int n, String name, float radius) { open(c); c.setScreen(new WarMap()); launchAt = building; launchN = n; launchName = name; launchR = radius; zoom = Math.max(zoom, 3); }

    /** The building you put down with the command link, by its place in your inventory. */
    private static int place = -1;
    private static String what = "";

    static void place(MinecraftClient c, int slot, String name, double x, double z) { open(c); place = slot; what = name; cx = x; cz = z; zoom = 1; }

    private static final java.util.Set<String> strike = new java.util.LinkedHashSet<>();

    /** From the army panel: the next click is where these squads come down. */
    static void strike(MinecraftClient c, java.util.Set<String> keys) { open(c); strike.clear(); strike.addAll(keys); }
    private static String time(int s) { return s >= 60 ? s / 60 + ":" + String.format("%02d", s % 60) : s + " s"; }

    @Override
    public void tick() { if (++age % 40 == 0) PlanTool.ask(PlanTool.order("map")); }

    @Override
    public boolean shouldPause() { return false; }

    private double px(double x) { return width / 2.0 + (x - cx) / zoom; }
    private double pz(double z) { return height / 2.0 + (z - cz) / zoom; }

    /** One pixel of the picture is 4 blocks. */
    private void paint() {
        if (tex == null) { tex = new NativeImageBackedTexture(new NativeImage(SIZE, SIZE, false)); client.getTextureManager().registerTexture(TEX, tex); }
        texX = Math.floorDiv((int) cx, 16) * 4 - SIZE / 2;
        texZ = Math.floorDiv((int) cz, 16) * 4 - SIZE / 2;
        NativeImage im = tex.getImage();
        for (int a = 0; a < SIZE / 4; a++) for (int b = 0; b < SIZE / 4; b++) {
            byte[] t = tiles.get(ChunkPos.toLong(texX / 4 + a, texZ / 4 + b));
            for (int i = 0; i < 16; i++) {
                int col = 0xFF100C0A;
                if (t != null) { int v = t[i] & 255; MapColor c = MapColor.get(v >> 2); col = c == MapColor.CLEAR ? 0xFF100C0A : c.getRenderColor((v & 3) == 2 ? MapColor.Brightness.HIGH : (v & 3) == 0 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL); }
                im.setColor(a * 4 + i % 4, b * 4 + i / 4, col);
            }
        }
        tex.upload();
        dirty = false;
    }

    private static int colour(int f) {
        if (f < 0) return 0xFFC8C8C8;
        if (f == DowCraftClient.myFaction) return 0xFF40E060;
        return 0xFFF04030;
    }

    private NbtCompound squadAt(double mx, double my) {
        for (NbtCompound o : icons) if (o.getString("k").equals("squad") && Math.abs(px(o.getInt("x")) - mx) < 6 && Math.abs(pz(o.getInt("z")) - my) < 6) return o;
        return null;
    }

    @Override
    public void renderBackground(DrawContext d, int mx, int my, float t) {
        if (dirty) paint();
        d.fill(0, 0, width, height, 0xFF0A0C10);
        int x0 = (int) Math.round(px(texX * 4.0)), z0 = (int) Math.round(pz(texZ * 4.0)), s = (int) Math.round(SIZE * 4 / zoom);
        d.drawTexture(TEX, x0, z0, s, s, 0, 0, SIZE, SIZE, SIZE, SIZE);
        for (NbtCompound o : icons) {
            int x = (int) px(o.getInt("x")), z = (int) pz(o.getInt("z")), c = colour(o.getInt("f"));
            switch (o.getString("k")) {
                case "hq" -> { d.fill(x - 5, z - 5, x + 6, z + 6, 0xFF000000); d.fill(x - 4, z - 4, x + 5, z + 5, c); d.fill(x - 1, z - 3, x + 2, z + 4, 0xFF000000); }
                case "post" -> { d.fill(x - 3, z - 3, x + 4, z + 4, 0xFF000000); d.fill(x - 2, z - 2, x + 3, z + 3, c); }
                case "house" -> d.fill(x - 1, z - 1, x + 2, z + 2, c);
                case "point" -> { if (o.getInt("id") == 1) d.drawBorder(x - 6, z - 6, 13, 13, 0xFFFFD040); d.fill(x - 3, z - 1, x + 4, z + 2, 0xFF000000); d.fill(x - 1, z - 3, x + 2, z + 4, 0xFF000000); d.fill(x - 2, z, x + 3, z + 1, c); d.fill(x, z - 2, x + 1, z + 3, c); }
                case "foe" -> d.fill(x - 1, z - 1, x + 1, z + 1, 0xFFF04030);
                case "squad" -> { boolean on = o.getInt("id") == squad; d.fill(x - 4, z - 4, x + 5, z + 5, on ? 0xFFFFD040 : 0xFF000000); d.fill(x - 3, z - 3, x + 4, z + 4, 0xFF3080F0); }
                default -> {}
            }
        }
        int x = (int) px(client.player.getX()), z = (int) pz(client.player.getZ());
        d.fill(x - 2, z - 2, x + 3, z + 3, 0xFFFFFFFF);
        if (power >= 0 || dropping || !strike.isEmpty()) d.drawBorder(mx - 6, my - 6, 13, 13, 0xFFFFB030);
        if (launchAt >= 0) aim(d, mx, my);
    }

    /** As in UA: a red disc as wide as the blast under the pointer; the Orbital Bombardment shows three red marks instead. */
    private void aim(DrawContext d, int mx, int my) {
        int r = (int) Math.max(4, Math.min(400, launchR / zoom));
        if (launchName.toLowerCase(java.util.Locale.ROOT).contains("orbital")) {
            for (int i = 0; i < 3; i++) {
                double a = Math.PI * 2 * i / 3 - Math.PI / 2 + (System.currentTimeMillis() % 6000) / 6000.0 * Math.PI * 2;
                int x = mx + (int) Math.round(Math.cos(a) * r * 0.6), y = my + (int) Math.round(Math.sin(a) * r * 0.6);
                d.fill(x - 4, y - 1, x + 5, y + 1, 0xFFFF2020);
                d.fill(x - 1, y - 4, x + 1, y + 5, 0xFFFF2020);
                d.drawBorder(x - 6, y - 6, 12, 12, 0xC0FF2020);
            }
        } else for (int y = -r; y <= r; y++) { int w = (int) Math.sqrt(r * r - y * y); d.fill(mx - w, my + y, mx + w + 1, my + y + 1, 0x60FF1010); }
        for (int i = 0; i < 72; i++) { double a = Math.PI * 2 * i / 72; int x = mx + (int) Math.round(Math.cos(a) * r), y = my + (int) Math.round(Math.sin(a) * r); d.fill(x, y, x + 1, y + 1, 0xFFFF3030); }
        d.fill(mx - 3, my, mx + 4, my + 1, 0xFFFFFFFF); d.fill(mx, my - 3, mx + 1, my + 4, 0xFFFFFFFF);
    }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFAA00);
        String s = launchAt >= 0 ? "Click where the " + launchName + " lands. Drag to move the map, scroll to zoom. Right-click to call it off." : place >= 0 ? "Click where the " + what + " goes. Right-click to stop." : !strike.isEmpty() ? "Click where they come down." : power >= 0 || dropping ? "Click where. " + (limit == 1 ? "It has to be charted land." : limit == 2 ? "At most 300 blocks from your buildings." : "") : squad >= 0 ? "Right-click where the squad should go." : "Click a blue squad to choose it. Drag to move, scroll to zoom. Your troops chart the land they walk through.";
        d.drawCenteredTextWithShadow(textRenderer, s, width / 2, 20, 0xE0E0E0);
        NbtCompound o = squadAt(mx, my);
        if (o != null) d.drawTooltip(textRenderer, Text.literal(o.getString("n")), mx, my);
        int bx = (int) Math.round(cx + (mx - width / 2.0) * zoom), bz = (int) Math.round(cz + (my - height / 2.0) * zoom);
        d.drawTextWithShadow(textRenderer, "x " + bx + ", z " + bz, 8, height - 14, 0xC0C0C0);
    }

    private void go(String what, int n, double mx, double my) {
        NbtCompound o = PlanTool.order("mapdo");
        o.putString("do", what);
        o.putInt("n", n);
        if (what.equals("strike")) { net.minecraft.nbt.NbtList l = new net.minecraft.nbt.NbtList(); strike.forEach(k -> l.add(net.minecraft.nbt.NbtString.of(k))); o.put("k", l); }
        o.putLong("at", new BlockPos((int) Math.round(cx + (mx - width / 2.0) * zoom), 64, (int) Math.round(cz + (my - height / 2.0) * zoom)).asLong());
        PlanTool.ask(o);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int b) {
        if (super.mouseClicked(mx, my, b)) return true;
        sx = mx;
        sy = my;
        moved = false;
        if (b == 1) {
            if (squad >= 0) go("march", squad, mx, my);
            else if (place < 0 && power < 0 && !dropping && strike.isEmpty() && icons.stream().anyMatch(o -> o.getString("k").equals("point") && Math.abs(px(o.getInt("x")) - mx) < 7 && Math.abs(pz(o.getInt("z")) - my) < 7)) go("mark", 0, mx, my);
            else none();
            clearAndInit();
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int b, double dx, double dy) {
        if (super.mouseDragged(mx, my, b, dx, dy)) return true;
        if (Math.hypot(mx - sx, my - sy) > 3) moved = true;
        cx -= dx * zoom;
        cz -= dy * zoom;
        if (Math.abs(cx - (texX + SIZE / 2) * 4) > 400 || Math.abs(cz - (texZ + SIZE / 2) * 4) > 400) dirty = true;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int b) {
        if (super.mouseReleased(mx, my, b) || b != 0 || moved) return true;
        if (launchAt >= 0) {
            int x = (int) Math.round(cx + (mx - width / 2.0) * zoom), z = (int) Math.round(cz + (my - height / 2.0) * zoom);
            if (client != null && client.player != null) client.player.networkHandler.sendChatCommand("launch " + launchAt + " " + launchN + " " + x + " " + z);
            none();
            close();
            return true;
        }
        if (power >= 0) { go("power", power, mx, my); none(); clearAndInit(); return true; }
        if (place >= 0) {
            NbtCompound o = PlanTool.order("link_place");
            o.putInt("slot", place);
            o.putLong("at", new BlockPos((int) Math.round(cx + (mx - width / 2.0) * zoom), 64, (int) Math.round(cz + (my - height / 2.0) * zoom)).asLong());
            PlanTool.ask(o);
            place = -1;
            return true;
        }
        if (!strike.isEmpty()) { go("strike", 0, mx, my); none(); clearAndInit(); return true; }
        if (dropping) { go("drop", 0, mx, my); none(); clearAndInit(); return true; }
        NbtCompound o = squadAt(mx, my);
        squad = o == null ? -1 : o.getInt("id");
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        zoom = Math.max(0.5, Math.min(8, zoom * (v > 0 ? 0.8 : 1.25)));
        return true;
    }
}
