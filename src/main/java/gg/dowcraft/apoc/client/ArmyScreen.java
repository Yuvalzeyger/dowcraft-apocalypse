package gg.dowcraft.apoc.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/** All your squads in one list. Pick some, give an order; Ctrl and a number keeps them as a group. */
public final class ArmyScreen extends Screen {
    private record Row(String key, String name, int n, float hp, int away, float way, boolean tank, String does, boolean bay) {}

    private static final int H = 20;
    private static final String[] FORMS = {"Line", "Block", "Spread out"};
    private static List<Row> rows = List.of();
    private static final Set<String> picked = new LinkedHashSet<>();
    private static final Map<Integer, Set<String>> groups = new HashMap<>();
    private static int form;
    private static boolean heard;
    private int scroll, last = -1, wait;

    ArmyScreen() { super(Text.literal("Your army")); }

    static void read(MinecraftClient c, NbtCompound n) {
        List<Row> l = new ArrayList<>();
        for (NbtElement e : n.getList("l", NbtElement.COMPOUND_TYPE)) {
            NbtCompound s = (NbtCompound) e;
            l.add(new Row(s.getString("k"), s.getString("name"), s.getInt("n"), s.getFloat("hp"), s.getInt("d"), s.getFloat("way"), s.getBoolean("tank"), s.getString("does"), s.getBoolean("bay")));
        }
        l.sort(Comparator.comparing(Row::tank).reversed().thenComparing(Row::name).thenComparingInt(Row::away).thenComparing(Row::key));
        rows = l;
        heard = true;
        picked.removeIf(k -> l.stream().noneMatch(r -> r.key().equals(k)));
    }

    /** The key in the world: whoever is picked goes where you look. */
    static void send(MinecraftClient c) {
        if (picked.isEmpty()) { c.player.sendMessage(Text.literal("Pick squads in the army panel first (J).").formatted(Formatting.YELLOW), true); return; }
        order("look");
    }

    private static void order(String what) {
        NbtCompound o = PlanTool.order("army_do");
        NbtList l = new NbtList();
        picked.forEach(k -> l.add(NbtString.of(k)));
        o.put("k", l);
        o.putString("what", what);
        o.putInt("form", form);
        o.putBoolean("later", hasShiftDown());
        PlanTool.ask(o);
    }

    /** For the wheel: the picked squads, or everyone near. */
    static String many() { return picked.isEmpty() ? "All near you" : picked.size() == 1 ? "1 squad" : picked.size() + " squads"; }

    static void quick(String what) {
        NbtCompound o = PlanTool.order("army_do");
        NbtList l = new NbtList();
        picked.forEach(k -> l.add(NbtString.of(k)));
        o.put("k", l);
        o.putString("what", what);
        o.putInt("form", form);
        o.putBoolean("near", picked.isEmpty());
        PlanTool.ask(o);
    }

    private int wide() { return Math.min(250, width - 140); }
    private int left() { return (width - wide() - 126) / 2; }
    private int top() { return 40; }
    /** Thirteen buttons have to fit beside the list, however small the window is. */
    private int step() { return Math.max(13, Math.min(23, (height - 34 - top()) / 13)); }
    private int fits() { return Math.max(1, (height - 34 - top()) / H); }

    /** Half 0 takes the whole row, 1 and 2 share one. */
    private void give(int i, int half, String name, String what, String tip) {
        ButtonWidget b = ButtonWidget.builder(Text.literal(name), q -> { order(what); if (what.equals("look") || what.equals("warp") || what.equals("ascend") || what.equals("squad")) close(); }).dimensions(left() + wide() + 8 + (half == 2 ? 60 : 0), top() + i * step(), half == 0 ? 118 : 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal(tip))).build();
        b.active = !picked.isEmpty() || what.equals("rally") || what.equals("ascend") || what.equals("mark");
        int me = gg.dowcraft.client.DowCraftClient.myFaction;
        String race = me < 0 || me >= gg.dowcraft.Sheets.FACTIONS.size() ? "" : gg.dowcraft.Sheets.FACTIONS.get(me).id();
        if (what.equals("ascend") && !race.startsWith("chaos") && !race.startsWith("daemons") || what.equals("warp") && !race.startsWith("necrons")) b.active = false;
        addDrawableChild(b);
    }

    @Override
    protected void init() {
        give(0, 0, "Go where I look (Y)", "look", "They go to the spot in the middle of your screen, up to 192 blocks away. Hold Shift to add it to the end of their way. Y does the same without this panel.");
        give(1, 1, "Follow me", "follow", "They stay with you.");
        give(1, 2, "Hold here", "hold", "They stop and guard the spot where they stand.");
        give(2, 1, "Take point", "point", "They march to the nearest capture point that isn't yours. Hold Shift: after what they do now.");
        give(2, 2, "Attack", "attack", "They march at the nearest enemy, up to 400 blocks away. Hold Shift: after what they do now.");
        give(3, 1, "Patrol", "patrol", "They walk to and fro between here and the spot you look at, and fight whom they meet.");
        give(3, 2, "Scatter", "scatter", "Everyone runs a few steps in his own direction, so one shell doesn't hit them all.");
        give(4, 1, "To base", "base", "They return to your Headquarters. Hold Shift: after what they do now.");
        give(4, 2, "Rally", "rally", "New troops go to the spot you look at by themselves. Look at the sky and press it to end that.");
        give(5, 1, "Get in", "board", "They get into your nearest transport or building with room for them. If you look at a building, into that one. An Eldar or Tau hovercraft also takes them across water.");
        give(5, 2, "Get out", "unload", "Everyone aboard the picked transports gets out. For a building: sneak and use an empty hand on it.");
        give(6, 1, "Join", "join", "Leaders such as commanders, Commissars, Priests or Librarians join a picked squad, or the nearest one. They move together, share their courage, and the leader's powers work on the squad.");
        give(6, 2, "Leave", "leave", "The leader goes his own way again.");
        give(7, 2, "Teleport", "warp", "Monoliths and other Necron machines teleport to the spot you look at. Necron infantry steps out beside your Restored Monolith, wherever it is.");
        give(9, 2, "Squad", "squad", "The screen of the squad you picked: add soldiers, give it a leader, special weapons or a hero. In the field: sneak and right-click one of them with an empty hand.");
        give(9, 1, "Rise", "ascend", "A Champion of Khorne, Nurgle or Slaanesh, a Sorcerer or a Daemon lord gives his body to a greater daemon. It takes the research (K) and a few seconds. With nobody like that picked it is you, if you are one. If the daemon falls, the research is lost.");
        give(7, 1, "Weapons", "arms", "Take the weapons of the picked squads, one item for each, to enchant them. Right-click the squad to give them back. Until then they fight with their fists.");
        addDrawableChild(ButtonWidget.builder(Text.literal("Formation: " + FORMS[form]), b -> { form = (form + 1) % FORMS.length; clearAndInit(); }).dimensions(left() + wide() + 8, top() + 8 * step(), 118, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("How they stand when they arrive. Spread out is safer against artillery."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Heroes"), b -> PlanTool.ask(PlanTool.order("gear"))).dimensions(left() + wide() + 8, top() + 11 * step(), 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("Hero levels and wargear, for you and for your commanders."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Alliances"), b -> PlanTool.ask(PlanTool.order("sides"))).dimensions(left() + wide() + 8, top() + 10 * step(), 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("Who fights beside whom. Any army can stand with any other."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Trade"), b -> TradeScreen.open()).dimensions(left() + wide() + 68, top() + 10 * step(), 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("Swap Requisition, Power and Minecraft items with armies that have a truce with you. Everything goes by air."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Training"), b -> { NbtCompound o = PlanTool.order("queue"); o.putBoolean("open", true); PlanTool.ask(o); }).dimensions(left() + wide() + 68, top() + 11 * step(), 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("What your buildings are making. You can cancel it and get everything back."))).build());
        give(12, 2, "Mark point", "mark", "Marks the capture point nearest to where you look. Squads with nothing to do go and take it by themselves. Press it again to end that. On the war map (N): right-click the point.");
        ButtonWidget ds = ButtonWidget.builder(Text.literal("Drop in"), b -> WarMap.strike(client, picked)).dimensions(left() + wide() + 8, top() + 12 * step(), 58, Math.min(20, step() - 1)).tooltip(Tooltip.of(Text.literal("Opens the war map: click where the picked squads come down. Only troops that can deep strike in UA, standing by a building that can send them."))).build();
        ds.active = !picked.isEmpty();
        addDrawableChild(ds);
        boolean all = !rows.isEmpty() && picked.size() == rows.size();
        addDrawableChild(ButtonWidget.builder(Text.literal(all ? "Pick none" : "Pick all"), b -> { if (picked.size() == rows.size()) picked.clear(); else rows.forEach(r -> picked.add(r.key())); clearAndInit(); }).dimensions(left(), height - 28, 80, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(left() + wide() + 8, height - 28, 118, 20).build());
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void tick() {
        if (++wait % 20 == 0) PlanTool.ask(PlanTool.order("army"));
        if (wait % 20 == 5) clearAndInit();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double h, double v) { scroll = Math.max(0, Math.min(rows.size() - fits(), scroll - (int) Math.signum(v))); return true; }

    @Override
    public boolean mouseClicked(double x, double y, int b) {
        if (super.mouseClicked(x, y, b)) return true;
        int i = (int) ((y - top()) / H) + scroll;
        if (x < left() || x > left() + wide() || y < top() || i >= rows.size() || (y - top()) / H >= fits()) return false;
        String k = rows.get(i).key();
        if (hasShiftDown() && last >= 0 && last < rows.size()) for (int j = Math.min(i, last); j <= Math.max(i, last); j++) picked.add(rows.get(j).key());
        else if (b == 1) { picked.clear(); String n = rows.get(i).name(); rows.stream().filter(r -> r.name().equals(n)).forEach(r -> picked.add(r.key())); }
        else if (!picked.remove(k)) picked.add(k);
        last = i;
        if (picked.contains(k)) { NbtCompound o = PlanTool.order("army_do"); NbtList one = new NbtList(); one.add(NbtString.of(k)); o.put("k", one); o.putString("what", "speak"); PlanTool.ask(o); }
        clearAndInit();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) {
            int g = key - GLFW.GLFW_KEY_0;
            if (hasControlDown()) { if (picked.isEmpty()) groups.remove(g); else groups.put(g, new LinkedHashSet<>(picked)); }
            else if (groups.containsKey(g)) { if (!hasShiftDown()) picked.clear(); for (String k : groups.get(g)) if (rows.stream().anyMatch(r -> r.key().equals(k))) picked.add(k); }
            clearAndInit();
            return true;
        }
        if (key == GLFW.GLFW_KEY_J) { close(); return true; }
        if (key == GLFW.GLFW_KEY_Y && !picked.isEmpty()) { order("look"); close(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        int men = rows.stream().mapToInt(Row::n).sum(), x = left();
        d.drawTextWithShadow(textRenderer, Text.literal("Your army").formatted(Formatting.GOLD), x, 12, 0xFFFFFF);
        d.drawTextWithShadow(textRenderer, rows.size() + " squads and vehicles, " + men + " units" + (picked.isEmpty() ? "" : ". Picked: " + picked.size()), x, 25, 0xA0A0A0);
        if (rows.isEmpty()) d.drawTextWithShadow(textRenderer, heard ? "You have no troops yet. Train some at your Headquarters." : "Counting heads...", x, top() + 6, 0xC0C0C0);
        scroll = Math.max(0, Math.min(Math.max(0, rows.size() - fits()), scroll));
        for (int i = scroll; i < rows.size() && i < scroll + fits(); i++) {
            Row r = rows.get(i);
            int y = top() + (i - scroll) * H;
            boolean on = picked.contains(r.key()), over = mx >= x && mx <= x + wide() && my >= y && my < y + H;
            d.fill(x, y, x + wide(), y + H - 1, on ? 0xC0604818 : over ? 0xB0383838 : 0x90181818);
            if (on) d.fill(x, y, x + 2, y + H - 1, 0xFFFFAA00);
            String g = "";
            for (var e : groups.entrySet()) if (e.getValue().contains(r.key())) g += e.getKey();
            String side = r.does() + "  " + r.away() + "m " + arrow(r.way());
            int sw = textRenderer.getWidth(side);
            d.drawTextWithShadow(textRenderer, textRenderer.trimToWidth((g.isEmpty() ? "" : "[" + g + "] ") + r.name() + (r.n() > 1 ? " x" + r.n() : ""), wide() - sw - 18), x + 6, y + 3, 0xFFFFFF);
            d.drawTextWithShadow(textRenderer, side, x + wide() - sw - 5, y + 3, r.does().equals("Fighting") ? 0xFF7060 : 0xB0B0B0);
            d.fill(x + 6, y + 14, x + wide() - 6, y + 16, 0xFF303030);
            d.fill(x + 6, y + 14, x + 6 + (int) ((wide() - 12) * Math.max(0, Math.min(1, r.hp()))), y + 16, r.hp() > 0.6 ? 0xFF50C050 : r.hp() > 0.3 ? 0xFFD0B040 : 0xFFC04030);
        }
        d.drawTextWithShadow(textRenderer, "Right click: all of that kind", x + 86, height - 28, 0x909090);
        d.drawTextWithShadow(textRenderer, "Ctrl+1: save group. 1: pick it", x + 86, height - 17, 0x909090);
    }

    private String arrow(float way) {
        double a = ((way - client.player.getYaw()) % 360 + 540) % 360 - 180;
        String[] s = {"\u2191", "\u2197", "\u2192", "\u2198", "\u2193", "\u2199", "\u2190", "\u2196"};
        return s[(int) Math.floorMod(Math.round(a / 45), 8)];
    }
}
