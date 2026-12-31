package gg.dowcraft.apoc.kit;

import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.EmptyBlockView;

/** Quick cover from a support vehicle: walls with firing slits, low cover and a small fort, made of the blocks it carries. */
public final class Works {
    private record Job(ServerWorld w, ArrayDeque<BlockPos> left, ArrayDeque<BlockState> with) {}
    private static final List<Job> jobs = new ArrayList<>();
    private static final Map<UUID, Long> last = new HashMap<>();

    private Works() {}

    public static void clear() { jobs.clear(); last.clear(); }

    /** Plain solid blocks nobody would miss: no ores, no metal, nothing with an inside. */
    private static boolean fit(ItemStack s) {
        if (!(s.getItem() instanceof BlockItem b)) return false;
        BlockState t = b.getBlock().getDefaultState();
        return t.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN) && t.isOpaque() && !t.hasBlockEntity() && t.getBlock().getHardness() >= 0 && !(b.getBlock() instanceof net.minecraft.block.FallingBlock)
            && !t.isIn(BlockTags.BEACON_BASE_BLOCKS) && !t.isIn(BlockTags.GOLD_ORES) && !t.isIn(BlockTags.DIAMOND_ORES) && !t.isIn(BlockTags.EMERALD_ORES) && !t.isOf(Blocks.ANCIENT_DEBRIS) && !t.isIn(BlockTags.IRON_ORES) && !t.isOf(Blocks.TNT);
    }

    /** Works out the shape in front of the player, pays for it and starts putting it up. */
    public static String build(ServerPlayerEntity p, VehicleEntity v, String what) {
        ServerWorld w = p.getServerWorld();
        long wait = last.getOrDefault(v.getUuid(), -9999L) + 400 - w.getTime();
        if (wait > 0 && wait <= 400) return "Ready again in " + (wait / 20 + 1) + " seconds.";
        Direction f = p.getHorizontalFacing(), r = f.rotateYClockwise();
        List<int[]> plan = new ArrayList<>(); // side, ahead, up
        int req;
        switch (what) {
            case "wall" -> { req = 4; for (int s = -4; s <= 4; s++) for (int y = 0; y < 3; y++) if (y != 1 || Math.floorMod(s, 2) == 0) plan.add(new int[] {s, 4, y}); }
            case "cover" -> { req = 2; for (int s = -5; s <= 5; s++) { plan.add(new int[] {s, 4, 0}); if (Math.floorMod(s, 3) == 0) plan.add(new int[] {s, 4, 1}); } }
            default -> { req = 9; for (int s = -4; s <= 4; s++) for (int a = 2; a <= 10; a++) if (Math.abs(s) == 4 || a == 2 || a == 10) for (int y = 0; y < 3; y++) if (!(a == 2 && Math.abs(s) <= 1) && (y != 1 || Math.floorMod(s + a, 2) == 0)) plan.add(new int[] {s, a, y}); }
        }
        List<BlockPos> at = new ArrayList<>();
        Map<Long, Integer> ground = new HashMap<>();
        for (int[] q : plan) {
            BlockPos c = p.getBlockPos().offset(r, q[0]).offset(f, q[1]);
            int y = ground.computeIfAbsent(c.withY(0).asLong(), k -> floor(w, c));
            if (y == Integer.MIN_VALUE) continue;
            BlockPos b = new BlockPos(c.getX(), y + q[2], c.getZ());
            if (w.getBlockState(b).isReplaceable()) at.add(b);
        }
        if (at.size() < plan.size() / 2) return "There is no room for it here. Look the way it should face, on open ground.";
        Map<Item, Integer> have = new HashMap<>();
        List<Inventory> from = new ArrayList<>();
        SimpleInventory cargo = ((Hold.Bay) v).apoc$cargo();
        if (cargo != null && cargo.size() > 0) from.add(cargo);
        from.add(p.getInventory());
        for (Inventory i : from) for (int k = 0; k < i.size(); k++) if (fit(i.getStack(k))) have.merge(i.getStack(k).getItem(), i.getStack(k).getCount(), Integer::sum);
        int all = have.values().stream().mapToInt(Integer::intValue).sum();
        if (!p.isCreative() && all < at.size()) return "It takes " + at.size() + " solid blocks, such as cobblestone, planks or dirt. The vehicle's chests and your pockets hold " + all + ".";
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        int cost = (int) Math.round(20 * req * DowWorld.costMult(p.getServer()));
        if (!p.isCreative() && (c == null || c.bankReq < cost)) return "It costs " + cost + " Requisition.";
        // the most common block first, so a wall looks like one thing
        List<Item> order = new ArrayList<>(have.keySet());
        order.sort(Comparator.comparingInt((Item i) -> -have.get(i)));
        ArrayDeque<BlockState> with = new ArrayDeque<>();
        for (Item i : order) for (int k = 0; k < have.get(i) && with.size() < at.size(); k++) with.add(((BlockItem) i).getBlock().getDefaultState());
        while (with.size() < at.size()) with.add(Blocks.COBBLESTONE.getDefaultState());
        if (!p.isCreative()) {
            c.bankReq -= cost;
            DowWorld.state(p.getServer()).markDirty();
            Map<Item, Integer> need = new HashMap<>();
            for (BlockState s : with) need.merge(s.getBlock().asItem(), 1, Integer::sum);
            for (Inventory i : from) for (int k = 0; k < i.size(); k++) { int n = need.getOrDefault(i.getStack(k).getItem(), 0); if (n <= 0) continue; Item t = i.getStack(k).getItem(); int m = Math.min(n, i.getStack(k).getCount()); i.getStack(k).decrement(m); need.put(t, n - m); }
        }
        at.sort(Comparator.comparingInt(BlockPos::getY));
        jobs.add(new Job(w, new ArrayDeque<>(at), with));
        last.put(v.getUuid(), w.getTime());
        return "";
    }

    /** The ground here, close to where the player stands. */
    private static int floor(ServerWorld w, BlockPos c) {
        for (int y = c.getY() + 3; y >= c.getY() - 4; y--) { BlockPos b = new BlockPos(c.getX(), y, c.getZ()); if (w.getBlockState(b).isReplaceable() && !w.getBlockState(b.down()).isReplaceable()) return y; }
        return Integer.MIN_VALUE;
    }

    /** Every other tick: a few blocks at a time, from the bottom up. */
    public static void tick() {
        jobs.removeIf(j -> {
            for (int i = 0; i < 2 && !j.left.isEmpty(); i++) {
                BlockPos b = j.left.poll();
                BlockState s = j.with.poll();
                if (!j.w.isChunkLoaded(b) || !j.w.getBlockState(b).isReplaceable() || !j.w.getOtherEntities(null, new net.minecraft.util.math.Box(b), e -> e instanceof net.minecraft.entity.LivingEntity).isEmpty()) { Block.dropStack(j.w, b, new ItemStack(s.getBlock())); continue; }
                j.w.setBlockState(b, s);
                j.w.playSound(null, b, s.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, 0.8f, 0.9f);
            }
            return j.left.isEmpty();
        });
    }
}
