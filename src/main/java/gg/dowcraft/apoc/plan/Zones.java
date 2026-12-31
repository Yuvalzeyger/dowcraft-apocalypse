package gg.dowcraft.apoc.plan;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/** Turns a marked area into work: what to dig and what to put where. */
public final class Zones {
    static final BlockState AIR = Blocks.AIR.getDefaultState();
    public static final int MAX_SIDE = 96;

    private Zones() {}

    /** Top solid block of the land here, ignoring trees and plants. */
    static BlockPos ground(ServerWorld w, int x, int z) {
        BlockPos.Mutable p = new BlockPos.Mutable(x, w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        while (p.getY() > w.getBottomY()) {
            p.move(0, -1, 0);
            BlockState s = w.getBlockState(p);
            if (!s.isAir() && !s.isReplaceable() && !s.isIn(BlockTags.LOGS) && !s.isIn(BlockTags.LEAVES) && !s.getCollisionShape(w, p).isEmpty()) return p.toImmutable();
            if (!s.getFluidState().isEmpty()) return p.toImmutable();
        }
        return p.toImmutable();
    }

    private static boolean dig(ServerWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return !s.isAir() && s.getFluidState().isEmpty() && s.getHardness(w, p) >= 0 && w.getBlockEntity(p) == null && Design.allowed(s);
    }

    private static boolean soil(BlockState s) { return s.isIn(BlockTags.DIRT) || s.isOf(Blocks.DIRT_PATH) || s.isOf(Blocks.FARMLAND); }

    private static String race(int f) { return f < 0 || f >= gg.dowcraft.Sheets.FACTIONS.size() ? "" : gg.dowcraft.Sheets.FACTIONS.get(f).id(); }
    private static BlockState candles(net.minecraft.block.Block b) { return b.getDefaultState().with(net.minecraft.block.CandleBlock.CANDLES, 4).with(net.minecraft.block.CandleBlock.LIT, true); }

    /** Each race lights its land its own way: the post, and what burns on it. All can be had in the Overworld. */
    public static BlockState[] lamp(String race) {
        return switch (race) {
            case "space_marines" -> new BlockState[] {Blocks.STONE_BRICK_WALL.getDefaultState(), Blocks.LANTERN.getDefaultState()};
            case "chaos" -> new BlockState[] {Blocks.COBBLED_DEEPSLATE.getDefaultState(), candles(Blocks.RED_CANDLE)};
            case "orks" -> new BlockState[] {Blocks.OAK_FENCE.getDefaultState(), Blocks.JACK_O_LANTERN.getDefaultState()};
            case "eldar" -> new BlockState[] {Blocks.STRIPPED_BIRCH_LOG.getDefaultState(), candles(Blocks.LIGHT_BLUE_CANDLE)};
            case "guard" -> new BlockState[] {Blocks.COBBLESTONE_WALL.getDefaultState(), Blocks.LANTERN.getDefaultState()};
            case "necrons" -> new BlockState[] {Blocks.POLISHED_DEEPSLATE.getDefaultState(), candles(Blocks.LIME_CANDLE)};
            case "tau" -> new BlockState[] {Blocks.IRON_BARS.getDefaultState(), Blocks.LANTERN.getDefaultState()};
            case "sisters" -> new BlockState[] {Blocks.STONE_BRICKS.getDefaultState(), candles(Blocks.WHITE_CANDLE)};
            case "dark_eldar" -> new BlockState[] {Blocks.DEEPSLATE_BRICKS.getDefaultState(), candles(Blocks.PURPLE_CANDLE)};
            case "tyranids" -> new BlockState[] {Blocks.BONE_BLOCK.getDefaultState(), candles(Blocks.YELLOW_CANDLE)};
            case "daemons" -> new BlockState[] {Blocks.NETHERRACK.getDefaultState(), Blocks.CAMPFIRE.getDefaultState()};
            case "inquisition" -> new BlockState[] {Blocks.ANDESITE_WALL.getDefaultState(), Blocks.LANTERN.getDefaultState()};
            default -> new BlockState[] {Blocks.OAK_FENCE.getDefaultState(), Blocks.TORCH.getDefaultState()};
        };
    }

    /** First layout of a zone. */
    static void lay(ServerWorld w, Plan z) {
        int x0 = z.from.getX(), x1 = z.to.getX(), z0 = z.from.getZ(), z1 = z.to.getZ();
        switch (z.kind) {
            case FLATTEN -> {
                int level = z.from.getY();
                BlockState fill = Blocks.DIRT.getDefaultState();
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    int top = Math.min(level + 40, w.getTopY(Heightmap.Type.MOTION_BLOCKING, x, q));
                    for (int y = level + 1; y <= top; y++) if (dig(w, new BlockPos(x, y, q))) z.put(new BlockPos(x, y, q), AIR);
                    for (int y = level; y > level - 8; y--) {
                        BlockPos p = new BlockPos(x, y, q);
                        BlockState s = w.getBlockState(p);
                        if (!s.isReplaceable()) break;
                        z.put(p, fill);
                    }
                }
            }
            case ROAD -> {
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    BlockPos g = ground(w, x, q);
                    if (!w.getFluidState(g).isEmpty()) { z.put(g, Blocks.OAK_PLANKS.getDefaultState()); continue; }
                    for (int y = 1; y <= 3; y++) if (dig(w, g.up(y))) z.put(g.up(y), AIR);
                    if (dig(w, g)) z.put(g, Blocks.DIRT_PATH.getDefaultState());
                }
            }
            case HOUSES -> {
                int nx = Math.max(1, (x1 - x0 + 2) / 9), nz = Math.max(1, (z1 - z0 + 2) / 9);
                for (int i = 0; i < nx; i++) for (int k = 0; k < nz; k++) house(w, z, x0 + 3 + i * 9, z0 + 3 + k * 9, (z0 + 3 + k * 9) * 2 > z0 + z1 ? 2 : 0);
            }
            case PASTURE -> {
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    boolean edge = x == x0 || x == x1 || q == z0 || q == z1;
                    if (!edge) continue;
                    BlockPos up = ground(w, x, q).up();
                    boolean gate = q == z0 && x == (x0 + x1) / 2;
                    if (dig(w, up)) z.put(up, AIR);
                    if (w.getBlockState(up).isReplaceable()) z.put(up, gate ? Blocks.OAK_FENCE_GATE.getDefaultState() : Blocks.OAK_FENCE.getDefaultState());
                }
                BlockPos hay = ground(w, x0 + 1, z0 + 1).up();
                if (x1 - x0 > 3 && z1 - z0 > 3 && w.getBlockState(hay).isReplaceable()) z.put(hay, Blocks.HAY_BLOCK.getDefaultState());
            }
            case LIGHTS -> {
                for (int x = x0; x <= x1; x += 8) for (int q = z0; q <= z1; q += 8) {
                    BlockPos up = ground(w, x, q).up();
                    if (!w.getBlockState(up).isReplaceable() || !w.getFluidState(up).isEmpty()) continue;
                    BlockState[] lamp = lamp(race(z.faction));
                    z.put(up, lamp[0]);
                    z.put(up.up(), lamp[0]);
                    z.put(up.up(2), lamp[1]);
                }
            }
            case TRENCH -> {
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    BlockPos g = ground(w, x, q);
                    // a step at both ends to get in and out
                    int deep = x1 - x0 >= z1 - z0 ? (x == x0 || x == x1 ? 1 : 2) : (q == z0 || q == z1 ? 1 : 2);
                    for (int y = 0; y < deep; y++) if (dig(w, g.down(y))) z.put(g.down(y), AIR);
                }
            }
            case PAVE -> {
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    BlockPos g = ground(w, x, q);
                    if (w.getFluidState(g).isEmpty() && dig(w, g) && !w.getBlockState(g).equals(Houses.stone(z.faction))) z.put(g, Houses.stone(z.faction));
                }
            }
            case SMELT, CANE, CANES, MELON -> machine(w, z);
            case SORT -> {}
            default -> grow(w, z);
        }
    }

    /** Your own zone: one of your blueprints again and again over the whole area. */
    static int fill(ServerWorld w, Plan z, Design d) {
        int ax = Integer.MAX_VALUE, bx = Integer.MIN_VALUE, az = Integer.MAX_VALUE, bz = Integer.MIN_VALUE, n = 0;
        for (Design.Cell c : d.cells()) { ax = Math.min(ax, c.x()); bx = Math.max(bx, c.x()); az = Math.min(az, c.z()); bz = Math.max(bz, c.z()); }
        int sx = bx - ax + 1, sz = bz - az + 1;
        // flat patterns join up, buildings get a path between them
        boolean flat = d.cells().stream().allMatch(c -> c.y() <= 1);
        int gap = flat ? 0 : 1;
        for (int x = z.from.getX(); x + sx - 1 <= z.to.getX(); x += sx + gap) for (int q = z.from.getZ(); q + sz - 1 <= z.to.getZ(); q += sz + gap) {
            if (z.cells.size() + d.cells().size() > Design.MAX) return n;
            BlockPos g = ground(w, x + sx / 2, q + sz / 2);
            place(w, z, d, new BlockPos(x - ax, g.getY() + (flat ? 0 : 1), q - az), !flat);
            n++;
        }
        return n;
    }

    private static void house(ServerWorld w, Plan z, int x, int q, int turn) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int a = -3; a <= 3; a += 3) for (int b = -3; b <= 3; b += 3) {
            int y = ground(w, x + a, q + b).getY();
            lo = Math.min(lo, y);
            hi = Math.max(hi, y);
        }
        BlockPos at = new BlockPos(x, (lo + hi) / 2, q);
        place(w, z, Houses.of(z.faction).turned(turn), at, true);
    }

    /** Puts a blueprint into a plan. clear = also dig out what stands in its rooms, and fill the gap under the floor. */
    static void place(ServerWorld w, Plan z, Design d, BlockPos at, boolean clear) {
        Set<Long> mine = new HashSet<>();
        int top = 0;
        for (Design.Cell c : d.cells()) {
            BlockPos p = at.add(c.x(), c.y(), c.z());
            mine.add(p.asLong());
            top = Math.max(top, c.y());
            if (w.isOutOfHeightLimit(p) || w.getBlockState(p).equals(c.state()) || w.getBlockState(p).getHardness(w, p) < 0 || w.getBlockEntity(p) != null) continue;
            z.put(p, c.state());
        }
        if (!clear) return;
        for (Design.Cell c : d.cells()) {
            if (c.y() != 0) continue;
            for (int y = 1; y <= top; y++) {
                BlockPos p = at.add(c.x(), y, c.z());
                if (!mine.contains(p.asLong()) && dig(w, p)) z.put(p, AIR);
            }
            for (int y = -1; y > -8; y--) {
                BlockPos p = at.add(c.x(), y, c.z());
                if (!w.getBlockState(p).isReplaceable()) break;
                z.put(p, Houses.stone(z.faction));
            }
        }
    }

    /** New work for zones that go on: ripe crops, grown trees, the next layer of the pit. */
    static void grow(ServerWorld w, Plan z) {
        int x0 = z.from.getX(), x1 = z.to.getX(), z0 = z.from.getZ(), z1 = z.to.getZ();
        switch (z.kind) {
            case FARM -> {
                for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                    BlockPos g = ground(w, x, q);
                    BlockState s = w.getBlockState(g), above = w.getBlockState(g.up());
                    boolean well = (x - x0) % 9 == Math.min(4, (x1 - x0) / 2) && (q - z0) % 9 == Math.min(4, (z1 - z0) / 2);
                    if (!s.getFluidState().isEmpty()) continue;
                    if (well) { if (soil(s) && enclosed(w, g)) z.put(g, Blocks.WATER.getDefaultState()); continue; }
                    if (s.isOf(Blocks.FARMLAND)) {
                        if (above.isAir()) z.put(g.up(), Blocks.WHEAT.getDefaultState());
                        else if (above.getBlock() instanceof CropBlock c && c.isMature(above)) z.put(g.up(), AIR);
                    } else if (soil(s) && (above.isAir() || above.isReplaceable())) {
                        if (!above.isAir()) z.put(g.up(), AIR);
                        z.put(g, Blocks.FARMLAND.getDefaultState());
                    }
                }
            }
            case WOOD -> {
                for (int x = x0 + 2; x <= x1; x += 5) for (int q = z0 + 2; q <= z1; q += 5) {
                    BlockPos g = ground(w, x, q), up = g.up();
                    BlockState s = w.getBlockState(up);
                    if (s.isIn(BlockTags.LOGS)) tree(w, z, up);
                    else if (soil(w.getBlockState(g)) && !(s.getBlock() instanceof SaplingBlock) && (s.isAir() || s.isReplaceable())) z.put(up, Blocks.OAK_SAPLING.getDefaultState());
                }
            }
            case QUARRY -> pit(w, z);
            default -> {}
        }
    }

    private static boolean enclosed(ServerWorld w, BlockPos p) {
        for (BlockPos o : new BlockPos[] {p.north(), p.south(), p.east(), p.west(), p.down()}) if (!w.getBlockState(o).isSolid()) return false;
        return true;
    }

    private static void tree(ServerWorld w, Plan z, BlockPos root) {
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        todo.add(root);
        while (!todo.isEmpty() && seen.size() < 160) {
            BlockPos p = todo.poll();
            if (!seen.add(p)) continue;
            z.put(p, AIR);
            for (BlockPos o : BlockPos.iterate(p.add(-1, 0, -1), p.add(1, 1, 1)))
                if (w.getBlockState(o).isIn(BlockTags.LOGS) && Math.abs(o.getX() - root.getX()) < 8 && Math.abs(o.getZ() - root.getZ()) < 8) todo.add(o.toImmutable());
        }
    }

    /** One layer at a time, leaving steps along the edge so nobody gets stuck at the bottom. */
    private static void pit(ServerWorld w, Plan z) {
        int x0 = z.from.getX(), x1 = z.to.getX(), z0 = z.from.getZ(), z1 = z.to.getZ(), sx = x1 - x0, sz = z1 - z0;
        if (z.depth == 0) {
            int hi = Integer.MIN_VALUE;
            for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) hi = Math.max(hi, ground(w, x, q).getY());
            z.depth = hi - w.getBottomY() + 1;
        }
        int around = Math.max(1, 2 * (sx + sz));
        for (int tries = 0; tries < 24 && z.cells.isEmpty(); tries++) {
            int y = w.getBottomY() + z.depth - 1;
            if (y < w.getBottomY() + 6) return;
            int step = Math.floorMod(-y, around);
            for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                BlockPos p = new BlockPos(x, y, q);
                int a = edge(x - x0, q - z0, sx, sz);
                if (a >= 0 && a == step) continue;
                if (dig(w, p)) z.put(p, AIR);
            }
            z.depth--;
        }
    }

    private static int edge(int x, int q, int sx, int sz) {
        if (q == 0) return x;
        if (x == sx) return sx + q;
        if (q == sz) return sx + sz + (sx - x);
        if (x == 0) return 2 * sx + sz + (sz - q);
        return -1;
    }

    /** Blocks between two clicked corners. Clicks on the ground count from the block above it, and the top is found by itself. */
    static java.util.List<Design.Cell> copy(ServerWorld w, BlockPos a, boolean aTop, BlockPos b, boolean bTop) {
        int x0 = Math.min(a.getX(), b.getX()), x1 = Math.max(a.getX(), b.getX()), z0 = Math.min(a.getZ(), b.getZ()), z1 = Math.max(a.getZ(), b.getZ());
        int y0 = Math.min(a.getY() + (aTop ? 1 : 0), b.getY() + (bTop ? 1 : 0)), y1 = Math.max(a.getY(), b.getY());
        java.util.List<Design.Cell> l = new java.util.ArrayList<>();
        for (int y = y0; y <= Math.min(w.getTopY() - 1, y1 + 64); y++) {
            boolean any = false;
            for (int x = x0; x <= x1; x++) for (int q = z0; q <= z1; q++) {
                BlockState s = w.getBlockState(new BlockPos(x, y, q));
                if (!Design.allowed(s)) continue;
                any = true;
                l.add(new Design.Cell(x, y, q, s));
                if (l.size() > Design.MAX) return l;
            }
            if (!any && y > y1) break;
        }
        return l;
    }

    static int side(BlockPos a, BlockPos b) { return Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getZ() - b.getZ())) + 1; }


    /** For the self tests: built in one go. */
    public static int test(ServerWorld w, Plan.Kind k, BlockPos lo, BlockPos hi, int side) {
        Plan p = new Plan();
        p.kind = k; p.from = lo; p.to = hi; p.faction = side;
        lay(w, p);
        for (long l : p.order()) w.setBlockState(BlockPos.fromLong(l), p.cells.get(l), net.minecraft.block.Block.NOTIFY_LISTENERS | net.minecraft.block.Block.FORCE_STATE);
        for (int i = 0; i < 2; i++) for (long l : p.order()) { BlockPos at = BlockPos.fromLong(l); BlockState s = w.getBlockState(at), j = net.minecraft.block.Block.postProcessState(s, w, at); if (j != s && !j.isAir()) w.setBlockState(at, j, net.minecraft.block.Block.NOTIFY_LISTENERS | net.minecraft.block.Block.FORCE_STATE); if (!s.getFluidState().isEmpty()) w.scheduleFluidTick(at, s.getFluidState().getFluid(), 1); }
        return p.cells.size();
    }

    // ---- machines that run by themselves, along the longer way of the area (x)

    /** The smallest area each of them fits in: along x, along z. */
    public static int[] least(Plan.Kind k) { return k == Plan.Kind.SMELT ? new int[] {1, 3} : k == Plan.Kind.CANES ? new int[] {4, 11} : new int[] {4, 5}; }

    private static void machine(ServerWorld w, Plan z) {
        int g = z.from.getY(), x0 = z.from.getX(), z0 = z.from.getZ() + 1, room = z.to.getX() - x0 + 1;
        int len = Math.min(z.kind == Plan.Kind.SMELT ? 8 : z.kind == Plan.Kind.MELON ? 16 : 8, room), rows = z.kind == Plan.Kind.CANES ? 2 : 1, deep = z.kind == Plan.Kind.SMELT ? 3 : 5;
        // a clean floor first
        for (int x = x0 - 1; x <= x0 + len; x++) for (int q = z0 - 1; q < z0 - 1 + rows * 6; q++) {
            for (int y = g + 1; y <= g + 5; y++) if (dig(w, new BlockPos(x, y, q))) z.put(new BlockPos(x, y, q), AIR);
            for (int y = g; y > g - 4; y--) { BlockPos p = new BlockPos(x, y, q); if (!w.getBlockState(p).isReplaceable()) break; z.put(p, Blocks.DIRT.getDefaultState()); }
        }
        BlockState stone = Houses.stone(z.faction), wire = Blocks.REDSTONE_WIRE.getDefaultState();
        var north = net.minecraft.util.math.Direction.NORTH;
        for (int r = 0; r < rows; r++) for (int i = 0; i < len; i++) {
            int x = x0 + i, a = z0 + r * 6;
            if (z.kind == Plan.Kind.SMELT) {
                z.put(new BlockPos(x, g + 1, a), Blocks.FURNACE.getDefaultState().with(net.minecraft.block.FurnaceBlock.FACING, north));
                z.put(new BlockPos(x, g + 2, a), hopper(net.minecraft.util.math.Direction.DOWN));
                z.put(new BlockPos(x, g + 3, a), Blocks.CHEST.getDefaultState());
                z.put(new BlockPos(x, g + 1, a + 1), hopper(north));
                z.put(new BlockPos(x, g + 2, a + 1), Blocks.CHEST.getDefaultState().with(net.minecraft.block.ChestBlock.FACING, net.minecraft.util.math.Direction.SOUTH));
                z.put(new BlockPos(x, g, a), hopper(north));
                z.put(new BlockPos(x, g, a - 1), Blocks.CHEST.getDefaultState());
                continue;
            }
            if (z.kind == Plan.Kind.MELON) {
                z.put(new BlockPos(x, g, a), i % 4 == 0 ? Blocks.WATER.getDefaultState() : stone);
                z.put(new BlockPos(x, g, a + 1), Blocks.FARMLAND.getDefaultState());
                z.put(new BlockPos(x, g + 1, a + 1), Blocks.MELON_STEM.getDefaultState());
                z.put(new BlockPos(x, g, a + 2), Blocks.DIRT.getDefaultState());
                z.put(new BlockPos(x, g + 2, a + 2), Blocks.OBSERVER.getDefaultState().with(net.minecraft.block.ObserverBlock.FACING, net.minecraft.util.math.Direction.DOWN));
                z.put(new BlockPos(x, g + 3, a + 2), wire);
                z.put(new BlockPos(x, g + 1, a + 3), Blocks.PISTON.getDefaultState().with(net.minecraft.block.PistonBlock.FACING, north));
                z.put(new BlockPos(x, g + 2, a + 3), stone);
                z.put(new BlockPos(x, g + 3, a + 3), wire);
                continue;
            }
            boolean end = i == len - 1;
            z.put(new BlockPos(x, g - 1, a), end ? hopper(north) : stone);
            z.put(new BlockPos(x, g, a), i == 0 ? Blocks.WATER.getDefaultState() : AIR);
            if (end) { z.put(new BlockPos(x, g - 1, a - 1), Blocks.CHEST.getDefaultState()); z.put(new BlockPos(x, g, a - 1), Blocks.OAK_TRAPDOOR.getDefaultState().with(net.minecraft.block.TrapdoorBlock.HALF, net.minecraft.block.enums.BlockHalf.TOP)); }
            else z.put(new BlockPos(x, g, a - 1), stone);
            z.put(new BlockPos(x, g, a + 1), Blocks.DIRT.getDefaultState());
            z.put(new BlockPos(x, g + 1, a + 1), Blocks.SUGAR_CANE.getDefaultState());
            z.put(new BlockPos(x, g + 1, a + 2), stone);
            z.put(new BlockPos(x, g + 2, a + 2), Blocks.PISTON.getDefaultState().with(net.minecraft.block.PistonBlock.FACING, north));
            z.put(new BlockPos(x, g + 3, a + 2), Blocks.OBSERVER.getDefaultState().with(net.minecraft.block.ObserverBlock.FACING, north));
            z.put(new BlockPos(x, g + 1, a + 3), stone);
            z.put(new BlockPos(x, g + 2, a + 3), stone);
            z.put(new BlockPos(x, g + 3, a + 3), wire);
        }
    }

    private static BlockState hopper(net.minecraft.util.math.Direction d) { return Blocks.HOPPER.getDefaultState().with(net.minecraft.block.HopperBlock.FACING, d); }
}
