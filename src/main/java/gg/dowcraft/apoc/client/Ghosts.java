package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.plan.Design;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Draws planned blocks see-through, digging in red, and the edges of zones. */
public final class Ghosts {
    private static final int MOST = 2200;
    private record Ghost(BlockPos pos, BlockState state) {}
    private static List<Ghost> show = List.of(), dig = List.of();
    private static int seen = -1;
    private static long at;

    private Ghosts() {}

    /** Makes everything drawn through it see-through. */
    /** While this is on, UA models are drawn on a see-through layer (your own hidden soldiers). */
    public static boolean faint;
    /** Everything asked for through this comes out see-through. */
    public static net.minecraft.client.render.VertexConsumerProvider faint(net.minecraft.client.render.VertexConsumerProvider in, int alpha) { return layer -> new Faint(in.getBuffer(layer), alpha); }

    private record Faint(VertexConsumer to, int alpha) implements VertexConsumer {
        public VertexConsumer vertex(float x, float y, float z) { to.vertex(x, y, z); return this; }
        public VertexConsumer color(int r, int g, int b, int a) { to.color(r, g, b, alpha); return this; }
        public VertexConsumer texture(float u, float v) { to.texture(u, v); return this; }
        public VertexConsumer overlay(int u, int v) { to.overlay(u, v); return this; }
        public VertexConsumer light(int u, int v) { to.light(u, v); return this; }
        public VertexConsumer normal(float x, float y, float z) { to.normal(x, y, z); return this; }
    }

    private static void collect(MinecraftClient c) {
        long now = System.currentTimeMillis();
        if (seen == PlanTool.version && now - at < 1500) return;
        if (now - at < 120) return;
        at = now;
        seen = PlanTool.version;
        Vec3d me = c.gameRenderer.getCamera().getPos();
        List<Ghost> a = new ArrayList<>(), b = new ArrayList<>();
        for (PlanTool.Known k : PlanTool.plans.values()) if (!k.paused) add(c, k.cells, me, a, b);
        add(c, PlanTool.drawn, me, a, b);
        Comparator<Ghost> near = Comparator.comparingDouble(g -> g.pos.getSquaredDistance(me));
        a.sort(near);
        b.sort(near);
        show = a.size() > MOST ? List.copyOf(a.subList(0, MOST)) : a;
        dig = b.size() > 700 ? List.copyOf(b.subList(0, 700)) : b;
    }

    private static void add(MinecraftClient c, Map<Long, BlockState> cells, Vec3d me, List<Ghost> show, List<Ghost> dig) {
        for (var e : cells.entrySet()) {
            BlockPos p = BlockPos.fromLong(e.getKey());
            if (p.getSquaredDistance(me) > 80 * 80) continue;
            BlockState s = e.getValue();
            if (s == null) continue;
            if (s.isAir()) { if (open(c, cells, p, true)) dig.add(new Ghost(p, s)); }
            else if (open(c, cells, p, false)) show.add(new Ghost(p, s));
        }
    }

    /** At least one side can be seen. */
    private static boolean open(MinecraftClient c, Map<Long, BlockState> cells, BlockPos p, boolean dig) {
        for (Direction d : Direction.values()) {
            BlockPos q = p.offset(d);
            BlockState o = cells.get(q.asLong());
            if (o != null && !o.isAir() && o.isOpaque()) continue;
            if (!c.world.getBlockState(q).isOpaqueFullCube(c.world, q)) return true;
        }
        return false;
    }

    static void draw(WorldRenderContext w) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null || c.player == null || w.matrixStack() == null || c.options.hudHidden) return;
        boolean area = PlanTool.bubbles.length > 0 && (PlanTool.showArea || PlanTool.mode == PlanTool.Mode.AREA || holding(c));
        if (PlanTool.plans.isEmpty() && !PlanTool.active() && PlanTool.drawn.isEmpty() && !area) return;
        collect(c);
        MatrixStack m = w.matrixStack();
        Vec3d cam = w.camera().getPos();
        VertexConsumerProvider.Immediate all = c.getBufferBuilders().getEntityVertexConsumers();
        m.push();
        m.translate(-cam.x, -cam.y, -cam.z);
        RenderLayer layer = TexturedRenderLayers.getEntityTranslucentCull();
        VertexConsumer faint = new Faint(all.getBuffer(layer), 150);
        for (Ghost g : show) one(c, m, faint, g.pos, g.state);
        if (PlanTool.mode == PlanTool.Mode.PLACE && PlanTool.turned != null) {
            BlockPos p = PlanTool.site(c);
            if (p != null) {
                List<Design.Cell> l = PlanTool.turned.cells();
                if (l != shape) { shape = l; shell = shell(l); }
                for (int i = 0; i < shell.size() && i < 5000; i++) { Design.Cell x = shell.get(i); one(c, m, faint, p.add(x.x(), x.y(), x.z()), x.state()); }
            }
        }
        all.draw(layer);
        VertexConsumer line = all.getBuffer(RenderLayer.getLines());
        for (Ghost g : dig) WorldRenderer.drawBox(m, line, g.pos.getX() + 0.02, g.pos.getY() + 0.02, g.pos.getZ() + 0.02, g.pos.getX() + 0.98, g.pos.getY() + 0.98, g.pos.getZ() + 0.98, 1, 0.25f, 0.2f, 0.7f);
        for (PlanTool.Known k : PlanTool.plans.values()) if (k.on || !k.kind.equals("BUILD")) {
            float[] f = colour(k.kind);
            WorldRenderer.drawBox(m, line, k.from.getX(), k.from.getY(), k.from.getZ(), k.to.getX() + 1, k.from.getY() + 1.5, k.to.getZ() + 1, f[0], f[1], f[2], k.paused ? 0.25f : 0.9f);
        }
        if (PlanTool.mode == PlanTool.Mode.AREA) {
            BlockHitResult h = PlanTool.aim(c, 96);
            BlockPos a = PlanTool.first != null ? PlanTool.first : h == null ? null : h.getBlockPos(), b = h == null ? a : h.getBlockPos();
            if (a != null) {
                double tall = PlanTool.purpose.equals("COPY") ? 6 : PlanTool.purpose.equals("WALL") ? 5 : 1.5;
                WorldRenderer.drawBox(m, line, Math.min(a.getX(), b.getX()) - 0.01, Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()) - 0.01, Math.max(a.getX(), b.getX()) + 1.01, Math.max(a.getY(), b.getY()) + (PlanTool.first == null ? 1.01 : tall), Math.max(a.getZ(), b.getZ()) + 1.01, 1, 0.8f, 0.2f, 1);
            }
        }
        if (area) bubbles(c, m, line, cam);
        all.draw(RenderLayer.getLines());
        m.pop();
    }

    /** The mod's own building tool is in hand. */
    private static boolean holding(MinecraftClient c) {
        String n = c.player.getMainHandStack().getItem().getClass().getSimpleName();
        return n.contains("Build") || n.contains("Part") || n.contains("Site") || n.contains("Base");
    }

    private static boolean covered(int but, double x, double y, double z) {
        for (int i = 0; i < PlanTool.bubbles.length; i++) {
            if (i == but) continue;
            BlockPos b = BlockPos.fromLong(PlanTool.bubbles[i]);
            double r = PlanTool.wide[i] - 0.5, dx = x - b.getX(), dy = y - b.getY(), dz = z - b.getZ();
            if (dx * dx + dy * dy + dz * dz < r * r) return true;
        }
        return false;
    }

    /** The edge of the control area on the ground, and hoops that show it is a ball. Parts inside another bubble are left out. */
    private static void bubbles(MinecraftClient c, MatrixStack m, VertexConsumer line, Vec3d cam) {
        MatrixStack.Entry e = m.peek();
        for (int i = 0; i < PlanTool.bubbles.length && i < PlanTool.wide.length; i++) {
            BlockPos b = BlockPos.fromLong(PlanTool.bubbles[i]);
            double r = PlanTool.wide[i];
            if (Math.hypot(b.getX() - cam.x, b.getZ() - cam.z) > r + 220) continue;
            int n = 160;
            double[] last = null;
            for (int k = 0; k <= n; k++) {
                double a = k * Math.PI * 2 / n, y = b.getY(), rr = r;
                for (int t = 0; t < 4; t++) {
                    int gx = (int) Math.floor(b.getX() + Math.cos(a) * rr), gz = (int) Math.floor(b.getZ() + Math.sin(a) * rr);
                    y = c.world.isChunkLoaded(gx >> 4, gz >> 4) ? c.world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, gx, gz) + 0.15 : b.getY();
                    double dy = Math.min(r * 0.95, Math.abs(y - b.getY()));
                    rr = Math.sqrt(r * r - dy * dy);
                }
                double[] p = {b.getX() + 0.5 + Math.cos(a) * rr, y, b.getZ() + 0.5 + Math.sin(a) * rr};
                if (last != null && !covered(i, p[0], p[1], p[2])) {
                    seg(e, line, last[0], last[1], last[2], p[0], p[1], p[2], 0.3f, 0.9f, 1, 0.95f);
                    seg(e, line, last[0], last[1] + 1, last[2], p[0], p[1] + 1, p[2], 0.3f, 0.9f, 1, 0.5f);
                    if (k % 4 == 0) seg(e, line, p[0], p[1], p[2], p[0], p[1] + 2.5, p[2], 0.3f, 0.9f, 1, 0.8f);
                }
                last = p;
            }
            for (int h = 0; h < 6; h++) {
                double turn = h * Math.PI / 6;
                double[] q = null;
                for (int k = 0; k <= 72; k++) {
                    double up = k * Math.PI * 2 / 72, x = b.getX() + 0.5 + Math.cos(turn) * Math.cos(up) * r, y = b.getY() + Math.sin(up) * r, z = b.getZ() + 0.5 + Math.sin(turn) * Math.cos(up) * r;
                    if (q != null && !covered(i, x, y, z)) seg(e, line, q[0], q[1], q[2], x, y, z, 0.3f, 0.9f, 1, 0.22f);
                    q = new double[] {x, y, z};
                }
            }
        }
    }

    private static void seg(MatrixStack.Entry e, VertexConsumer v, double x, double y, double z, double X, double Y, double Z, float r, float g, float b, float a) {
        float nx = (float) (X - x), ny = (float) (Y - y), nz = (float) (Z - z), l = Math.max(1e-4f, (float) Math.sqrt(nx * nx + ny * ny + nz * nz));
        v.vertex(e.getPositionMatrix(), (float) x, (float) y, (float) z).color(r, g, b, a).normal(e, nx / l, ny / l, nz / l);
        v.vertex(e.getPositionMatrix(), (float) X, (float) Y, (float) Z).color(r, g, b, a).normal(e, nx / l, ny / l, nz / l);
    }

    private static List<Design.Cell> shape, shell = List.of();

    private static List<Design.Cell> shell(List<Design.Cell> l) {
        Set<Long> full = new HashSet<>();
        for (Design.Cell c : l) if (c.state().isOpaque()) full.add(BlockPos.asLong(c.x(), c.y(), c.z()));
        List<Design.Cell> out = new ArrayList<>();
        for (Design.Cell c : l) for (Direction d : Direction.values()) if (!full.contains(BlockPos.asLong(c.x() + d.getOffsetX(), c.y() + d.getOffsetY(), c.z() + d.getOffsetZ()))) { out.add(c); break; }
        return out;
    }

    static float[] colour(String kind) {
        return switch (kind) {
            case "FARM" -> new float[] {0.95f, 0.8f, 0.2f};
            case "WOOD" -> new float[] {0.2f, 0.8f, 0.3f};
            case "QUARRY" -> new float[] {0.65f, 0.65f, 0.7f};
            case "HOUSES" -> new float[] {0.3f, 0.6f, 1};
            case "ROAD" -> new float[] {0.8f, 0.6f, 0.4f};
            default -> new float[] {1, 1, 1};
        };
    }

    private static void one(MinecraftClient c, MatrixStack m, VertexConsumer to, BlockPos p, BlockState s) {
        if (s.getRenderType() != BlockRenderType.MODEL) {
            if (s.isAir()) return;
            s = net.minecraft.block.Blocks.OAK_PLANKS.getDefaultState();
        }
        m.push();
        m.translate(p.getX() + 0.001, p.getY() + 0.001, p.getZ() + 0.001);
        m.scale(0.998f, 0.998f, 0.998f);
        c.getBlockRenderManager().getModelRenderer().render(m.peek(), to, s, c.getBlockRenderManager().getModel(s), 0.75f, 0.9f, 1, 0xF000F0, OverlayTexture.DEFAULT_UV);
        m.pop();
    }

    static Collection<?> counted() { return show; }
}
