package gg.dowcraft.apoc.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Pick a Headquarters to travel to. */
public final class TravelScreen extends Screen {
    private final List<BlockPos> stops = new ArrayList<>();
    private int scroll;

    private final java.util.Set<BlockPos> gates = new java.util.HashSet<>();

    public TravelScreen(long[] pos, long[] end) {
        super(Text.literal("Travel to a Headquarters"));
        for (long l : pos) stops.add(BlockPos.fromLong(l));
        for (long l : end) { stops.add(BlockPos.fromLong(l)); gates.add(BlockPos.fromLong(l)); }
    }

    private int rows() { return Math.max(1, (height - 100) / 24); }

    @Override
    protected void init() {
        stops.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(client.player.getPos())));
        scroll = Math.max(0, Math.min(scroll, stops.size() - rows()));
        for (int i = 0; i < rows() && scroll + i < stops.size(); i++) {
            BlockPos p = stops.get(scroll + i);
            long d = Math.round(Math.sqrt(p.getSquaredDistance(client.player.getPos())));
            boolean gate = gates.contains(p), end = client.world.getRegistryKey() == net.minecraft.world.World.END, here = d < 24 && gate == end;
            ButtonWidget b = ButtonWidget.builder(Text.literal((here ? "You are here: " : gate ? "Webway gate in the End: " : "Headquarters: ") + "x " + p.getX() + ", z " + p.getZ() + (here || gate != end ? "" : "  (" + String.format("%,d", d) + " blocks)")), q -> {
                NbtCompound n = PlanTool.order("travel");
                n.putLong("to", p.asLong());
                PlanTool.ask(n);
                close();
            }).dimensions(width / 2 - 140, 50 + i * 24, 280, 20).build();
            b.active = !here;
            addDrawableChild(b);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), b -> close()).dimensions(width / 2 - 50, height - 28, 100, 20).build());
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) { scroll -= (int) Math.signum(v); clearAndInit(); return true; }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext d, int mx, int my, float t) {
        super.render(d, mx, my, t);
        d.drawCenteredTextWithShadow(textRenderer, title, width / 2, 16, 0xFFAA00);
        d.drawCenteredTextWithShadow(textRenderer, stops.size() < 2 ? "Build a second Headquarters, or take a point in the End: it is a webway gate." : "Stand by a Headquarters. Troops next to you come along.", width / 2, 30, 0xC0C0C0);
    }
}
