package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.plan.Design;
import gg.dowcraft.apoc.plan.PlanNet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Planning in the world: marking areas, placing blueprints and drawing buildings by hand. While a tool is on, clicks go to it. */
public final class PlanTool {
    enum Mode { OFF, AREA, PLACE, DRAW }

    /** A plan as the player's game knows it. */
    static final class Known {
        int id, total, left;
        String name = "", waiting = "", kind = "";
        boolean on, paused;
        BlockPos from = BlockPos.ORIGIN, to = BlockPos.ORIGIN;
        final Map<Long, BlockState> cells = new LinkedHashMap<>();
    }

    static final Map<Integer, Known> plans = new TreeMap<>();
    static List<String> files = List.of();
    static int workers;
    /** Worker upgrades you have. */
    static int steps;
    public static int steps() { return steps; }
    static Mode mode = Mode.OFF;
    /** What an area is for: a zone kind, "WALL" or "COPY". */
    static String purpose = "", title = "", file = "";
    static BlockPos first;
    static boolean firstTop;
    static Design design, turned;
    static int turn;
    static final Map<Long, BlockState> drawn = new LinkedHashMap<>();
    static int version;
    private static BlockPos last;

    private PlanTool() {}

    /** Control areas: middles and radii. */
    static long[] bubbles = new long[0];
    static int[] wide = new int[0];
    static boolean showArea;
    private static String pattern = "";

    /** Your own zone: click an area and it fills with this blueprint. */
    static void fill(String blueprint, String name) { area("FILL", "Fill with " + name); pattern = blueprint; }

    static void reset() {
        bubbles = new long[0];
        plans.clear();
        files = List.of();
        drawn.clear();
        off();
    }

    static void off() {
        mode = Mode.OFF;
        first = null;
        design = turned = null;
        last = null;
        version++;
    }

    static void ask(NbtCompound n) { if (ClientPlayNetworking.canSend(PlanNet.Ask.ID)) ClientPlayNetworking.send(new PlanNet.Ask(n)); }

    static NbtCompound order(String a) {
        NbtCompound n = new NbtCompound();
        n.putString("a", a);
        return n;
    }

    // ---- news from the server

    static void hear(NbtCompound n) {
        MinecraftClient c = MinecraftClient.getInstance();
        switch (n.getString("t")) {
            case "plan" -> {
                Known k = plans.computeIfAbsent(n.getInt("id"), i -> new Known());
                k.id = n.getInt("id");
                k.name = n.getString("name");
                k.kind = n.getString("kind");
                k.total = n.getInt("total");
                k.paused = n.getBoolean("paused");
                k.from = BlockPos.fromLong(n.getLong("from"));
                k.to = BlockPos.fromLong(n.getLong("to"));
                k.cells.clear();
                long[] pos = n.getLongArray("pos");
                int[] ids = n.getIntArray("ids");
                for (int i = 0; i < Math.min(pos.length, ids.length); i++) k.cells.put(pos[i], Block.getStateFromRawId(ids[i]));
                k.left = k.cells.size();
            }
            case "done" -> {
                Known k = plans.get(n.getInt("id"));
                if (k == null) return;
                for (long l : n.getLongArray("pos")) k.cells.remove(l);
                k.left = k.cells.size();
            }
            case "stops" -> c.setScreen(new TravelScreen(n.getLongArray("pos"), n.getLongArray("gates")));
            case "map" -> WarMap.hear(n);
            case "prices" -> gg.dowcraft.apoc.net.Prices.hear(n);
            case "kit" -> KitHud.read(n);
            case "garage" -> c.setScreen(new GarageScreen(n));
            case "nerve" -> { ApocClient.nerve = n.getFloat("v"); ApocClient.nerveBroken = n.getBoolean("b"); }
            case "drive" -> { ApocClient.gunLeft = n.getInt("cd"); ApocClient.gunWhole = Math.max(1, n.getInt("max")); }
            case "sides" -> SidesScreen.read(c, n);
            case "post" -> c.setScreen(new PostScreen(n));
            case "link" -> c.setScreen(new LinkScreen(n));
            case "gear" -> GearScreen.read(c, n);
            case "trade" -> TradeScreen.read(c, n);
            case "workers" -> WorkerScreen.read(c, n);
            case "deeds" -> DeedScreen.read(c, n);
            case "queue" -> QueueScreen.read(c, n);
            case "hero" -> HeroScreen.read(c, n);
            case "squad" -> SquadScreen.read(c, n);
            case "look" -> Panel.look(n);
            case "army" -> ArmyScreen.read(c, n);
            case "village" -> c.setScreen(new VillageScreen(n));
            case "stock" -> gg.dowcraft.apoc.tech.Stock.hear(n);
            case "tech" -> TechScreen.news(n);
            case "gone" -> plans.remove(n.getInt("id"));
            case "list" -> {
                for (NbtElement e : n.getList("plans", NbtElement.COMPOUND_TYPE)) {
                    NbtCompound o = (NbtCompound) e;
                    Known k = plans.get(o.getInt("id"));
                    if (k == null) continue;
                    k.name = o.getString("name");
                    k.total = o.getInt("total");
                    k.left = o.getInt("left");
                    k.on = o.getBoolean("on");
                    k.paused = o.getBoolean("paused");
                    k.waiting = o.getString("waiting");
                }
                workers = n.getInt("workers");
                steps = n.getInt("steps");
                bubbles = n.getLongArray("bubbles");
                wide = n.getIntArray("wide");
                if (n.contains("files")) {
                    List<String> f = new ArrayList<>();
                    for (NbtElement e : n.getList("files", NbtElement.STRING_TYPE)) f.add(e.asString());
                    files = f;
                    if (c.currentScreen instanceof PlanScreen s) s.refresh();
                }
                if (n.getBoolean("open")) c.setScreen(new PlanScreen());
            }
            case "design" -> {
                design = Design.read(n);
                turned = design;
                turn = 0;
                file = n.getString("file");
                mode = Mode.PLACE;
                if (c.currentScreen instanceof PlanScreen) c.setScreen(null);
            }
            default -> {}
        }
        version++;
    }

    // ---- starting a tool

    static void area(String what, String name) {
        off();
        mode = Mode.AREA;
        purpose = what;
        title = name;
    }

    static void draw() {
        off();
        mode = Mode.DRAW;
    }

    // ---- where the player points

    static BlockHitResult aim(MinecraftClient c, double far) {
        HitResult h = c.player.raycast(far, 1, false);
        return h instanceof BlockHitResult b && h.getType() == HitResult.Type.BLOCK ? b : null;
    }

    static BlockPos site(MinecraftClient c) {
        BlockHitResult h = aim(c, 96);
        return h == null ? null : h.getSide() == Direction.UP ? h.getBlockPos().up() : h.getBlockPos().offset(h.getSide());
    }

    /** Hit in draw mode: planned blocks count as real ones. */
    static BlockHitResult drawAim(MinecraftClient c) {
        Vec3d eye = c.player.getCameraPosVec(1), dir = c.player.getRotationVec(1);
        BlockHitResult world = aim(c, 24);
        double far = world == null ? 24 : world.getPos().distanceTo(eye);
        BlockPos was = BlockPos.ofFloored(eye);
        for (double d = 0; d < far; d += 0.04) {
            BlockPos p = BlockPos.ofFloored(eye.add(dir.multiply(d)));
            if (p.equals(was)) continue;
            if (drawn.containsKey(p.asLong())) {
                Direction side = Direction.getFacing(was.getX() - p.getX(), was.getY() - p.getY(), was.getZ() - p.getZ());
                return new BlockHitResult(eye.add(dir.multiply(d)), side, p, false);
            }
            was = p;
        }
        return world;
    }

    // ---- clicks. true = we used it

    public static boolean use() {
        MinecraftClient c = MinecraftClient.getInstance();
        if (mode == Mode.OFF || c.player == null) return false;
        switch (mode) {
            case AREA -> {
                BlockHitResult h = aim(c, 96);
                if (h == null) return true;
                boolean top = h.getSide() == Direction.UP;
                if (first == null) {
                    first = h.getBlockPos();
                    firstTop = top;
                    click(c, 1.2f);
                    return true;
                }
                NbtCompound n;
                if (purpose.equals("COPY")) {
                    n = order("copy");
                    n.putBoolean("fromTop", firstTop);
                    n.putBoolean("toTop", top);
                } else if (purpose.equals("WALL")) n = order("wall");
                else { n = order("zone"); n.putString("kind", purpose); if (purpose.equals("FILL")) n.putString("file", pattern); }
                n.putLong("from", first.asLong());
                n.putLong("to", h.getBlockPos().asLong());
                click(c, 1.6f);
                if (purpose.equals("COPY")) c.setScreen(new PlanScreen.NameScreen(n)); else ask(n);
                off();
            }
            case PLACE -> {
                BlockPos p = site(c);
                if (p == null) return true;
                NbtCompound n = order("place");
                n.putString("file", file);
                n.putLong("from", p.asLong());
                n.putInt("turn", turn);
                ask(n);
                click(c, 1.6f);
                if (!c.player.isSneaking()) off();
            }
            case DRAW -> put(c);
            default -> {}
        }
        version++;
        return true;
    }

    public static boolean attack() {
        MinecraftClient c = MinecraftClient.getInstance();
        if (mode == Mode.OFF || c.player == null) return false;
        switch (mode) {
            case AREA -> { if (first == null) off(); else first = null; }
            case PLACE -> { turn = (turn + 1) % 4; turned = design.turned(turn); }
            case DRAW -> {
                BlockHitResult h = drawAim(c);
                if (h != null && drawn.containsKey(h.getBlockPos().asLong())) {
                    BlockPos p = h.getBlockPos();
                    BlockState s = drawn.remove(p.asLong());
                    if (s.contains(Properties.DOUBLE_BLOCK_HALF)) drawn.remove(p.up(s.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? 1 : -1).asLong());
                    if (s.contains(Properties.BED_PART)) drawn.remove(p.offset(BedBlock.getOppositePartDirection(s)).asLong());
                    click(c, 0.8f);
                }
            }
            default -> {}
        }
        version++;
        return true;
    }

    public static boolean active() { return mode != Mode.OFF; }

    private static void click(MinecraftClient c, float pitch) { c.player.playSound(SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 0.6f, pitch); }

    private static void put(MinecraftClient c) {
        ItemStack s = c.player.getMainHandStack();
        if (!(s.getItem() instanceof BlockItem b)) { c.player.sendMessage(Text.literal("Hold a block to draw with. It won't be used up.").formatted(Formatting.YELLOW), true); return; }
        BlockHitResult h = drawAim(c);
        if (h == null) return;
        boolean ghost = drawn.containsKey(h.getBlockPos().asLong());
        BlockPos p = !ghost && c.world.getBlockState(h.getBlockPos()).isReplaceable() ? h.getBlockPos() : h.getBlockPos().offset(h.getSide());
        if (c.player.isSneaking() && last != null) {
            // fill from the last block to this one
            int n = (Math.abs(p.getX() - last.getX()) + 1) * (Math.abs(p.getY() - last.getY()) + 1) * (Math.abs(p.getZ() - last.getZ()) + 1);
            if (n > 4000) { c.player.sendMessage(Text.literal("That's " + n + " blocks. Fill up to 4000 at once.").formatted(Formatting.YELLOW), true); return; }
            for (BlockPos q : BlockPos.iterate(last, p)) one(c, b, s, h, q.toImmutable());
        } else one(c, b, s, h, p);
        last = p;
        click(c, 1.2f);
    }

    private static void one(MinecraftClient c, BlockItem b, ItemStack s, BlockHitResult h, BlockPos p) {
        if (drawn.size() >= Design.MAX || drawn.containsKey(p.asLong()) || !c.world.getBlockState(p).isReplaceable()) return;
        Vec3d v = h.getPos().subtract(Vec3d.of(h.getBlockPos())).add(Vec3d.of(p));
        BlockState st = b.getBlock().getPlacementState(new ItemPlacementContext(c.player, Hand.MAIN_HAND, s, new BlockHitResult(v, h.getSide(), p, false)));
        if (st == null) st = b.getBlock().getDefaultState();
        if (!Design.allowed(st)) return;
        drawn.put(p.asLong(), st);
        if (st.contains(Properties.DOUBLE_BLOCK_HALF)) drawn.put(p.up().asLong(), st.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        if (st.contains(Properties.BED_PART)) drawn.put(p.offset(st.get(BedBlock.FACING)).asLong(), st.with(BedBlock.PART, BedPart.HEAD));
    }

    /** Hands the drawing to the builders. */
    static void finishDrawing() {
        List<Map.Entry<Long, BlockState>> all = new ArrayList<>(drawn.entrySet());
        for (int i = 0; i < all.size(); i += 1500) {
            int to = Math.min(all.size(), i + 1500);
            long[] pos = new long[to - i];
            int[] ids = new int[to - i];
            for (int k = i; k < to; k++) { pos[k - i] = all.get(k).getKey(); ids[k - i] = Block.getRawIdFromState(all.get(k).getValue()); }
            NbtCompound n = order("draw");
            n.putLongArray("pos", pos);
            n.putIntArray("ids", ids);
            n.putBoolean("last", to == all.size());
            ask(n);
        }
        drawn.clear();
        off();
    }

    // ---- what to do now, at the top of the screen

    static void hint(DrawContext d, RenderTickCounter t) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (mode == Mode.OFF || c.options.hudHidden || c.currentScreen != null) return;
        String key = ApocClient.planKeyName(), a, b;
        switch (mode) {
            case AREA -> {
                BlockHitResult h = first == null ? null : aim(c, 96);
                a = title + (h == null ? "" : ": " + (Math.abs(h.getBlockPos().getX() - first.getX()) + 1) + " by " + (Math.abs(h.getBlockPos().getZ() - first.getZ()) + 1));
                b = first == null ? "Right-click the first corner. Left-click to stop." : "Right-click the opposite corner. Left-click to go back.";
            }
            case PLACE -> { a = design.name() + ": " + design.cells().size() + " blocks"; b = "Right-click to place, left-click to turn, sneak to place more. " + key + " to stop."; }
            default -> { a = "Drawing: " + drawn.size() + " blocks"; b = "Right-click to draw, left-click to erase, sneak and right-click to fill. " + key + " when done."; }
        }
        int w = Math.max(c.textRenderer.getWidth(a), c.textRenderer.getWidth(b)) + 12, x = (d.getScaledWindowWidth() - w) / 2;
        // clear of the squad list on the right
        x = Math.max(4, Math.min(x, d.getScaledWindowWidth() - 125 - w));
        d.fill(x, 6, x + w, 34, 0x90000000);
        d.drawCenteredTextWithShadow(c.textRenderer, a, x + w / 2, 10, 0xFFAA00);
        d.drawCenteredTextWithShadow(c.textRenderer, b, x + w / 2, 21, 0xFFFFFF);
    }

}
