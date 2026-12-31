package gg.dowcraft.apoc.world;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;

/** A village coming down over a minute: burning for the Orks, sinking into black stone for the Necrons. */
final class Ruin {
    private static final class Job { BlockPos mid; boolean fire; int ring; List<BlockPos> left = new ArrayList<>(); }

    private static final List<Job> jobs = new ArrayList<>();

    private Ruin() {}

    static void clear() { jobs.clear(); }

    static void start(ServerWorld w, BlockPos mid, boolean fire) { Job j = new Job(); j.mid = mid; j.fire = fire; jobs.add(j); }

    /** Only what villages are built of: nothing of Dawn of War's, and no plain ground. */
    private static boolean house(BlockState b) {
        return b.isIn(BlockTags.PLANKS) || b.isIn(BlockTags.STAIRS) || b.isIn(BlockTags.SLABS) || b.isIn(BlockTags.DOORS) || b.isIn(BlockTags.TRAPDOORS) || b.isIn(BlockTags.FENCES) || b.isIn(BlockTags.FENCE_GATES) || b.isIn(BlockTags.WALLS) || b.isIn(BlockTags.LOGS) || b.isIn(BlockTags.BEDS)
            || b.isIn(BlockTags.WOOL) || b.isIn(BlockTags.WOOL_CARPETS) || b.isIn(BlockTags.IMPERMEABLE) || b.isIn(BlockTags.CROPS) || b.isIn(BlockTags.TERRACOTTA) || b.isOf(Blocks.COBBLESTONE) || b.isOf(Blocks.MOSSY_COBBLESTONE) || b.isOf(Blocks.HAY_BLOCK) || b.isOf(Blocks.GLASS_PANE) || b.isOf(Blocks.TORCH) || b.isOf(Blocks.WALL_TORCH)
            || b.isOf(Blocks.CUT_SANDSTONE) || b.isOf(Blocks.SMOOTH_SANDSTONE) || b.isOf(Blocks.CHISELED_SANDSTONE) || b.isOf(Blocks.STRIPPED_OAK_LOG) || b.isOf(Blocks.LANTERN) || b.isOf(Blocks.COMPOSTER) || b.isOf(Blocks.SMOOTH_STONE) || b.isOf(Blocks.FARMLAND);
    }

    static void tick(ServerWorld w) {
        for (Job j : new ArrayList<>(jobs)) {
            if (j.left.isEmpty()) {
                if (j.ring > 56) { jobs.remove(j); continue; }
                gather(w, j);
                j.ring += 4;
                continue;
            }
            for (int i = 0; i < 40 && !j.left.isEmpty(); i++) {
                BlockPos p = j.left.remove(w.random.nextInt(j.left.size()));
                BlockState b = w.getBlockState(p);
                if (!house(b)) continue;
                boolean burn = j.fire && w.random.nextInt(14) == 0 && w.getBlockState(p.down()).isSolidBlock(w, p.down());
                w.setBlockState(p, b.isOf(Blocks.FARMLAND) ? Blocks.DIRT.getDefaultState() : burn ? Blocks.FIRE.getDefaultState() : !j.fire && b.isIn(BlockTags.LOGS) && w.random.nextInt(4) == 0 ? Blocks.CRYING_OBSIDIAN.getDefaultState() : Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                if (i % 13 == 0) w.spawnParticles(j.fire ? ParticleTypes.LARGE_SMOKE : ParticleTypes.ELECTRIC_SPARK, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.5, 0.5, 0.5, 0.02);
                if (w.random.nextInt(240) == 0) { w.spawnParticles(ParticleTypes.EXPLOSION, p.getX(), p.getY(), p.getZ(), 1, 0, 0, 0, 0); w.playSound(null, p, j.fire ? SoundEvents.ENTITY_GENERIC_EXPLODE.value() : SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.BLOCKS, 1.5f, 0.8f); }
            }
        }
    }

    private static void gather(ServerWorld w, Job j) {
        for (int x = -j.ring - 4; x <= j.ring + 4; x++) for (int z = -j.ring - 4; z <= j.ring + 4; z++) {
            double d = Math.hypot(x, z);
            if (d < j.ring || d >= j.ring + 4 || !w.isChunkLoaded(j.mid.getX() + x >> 4, j.mid.getZ() + z >> 4)) continue;
            int top = w.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, j.mid.getX() + x, j.mid.getZ() + z);
            for (int y = top; y > top - 14 && y > w.getBottomY(); y--) { BlockPos p = new BlockPos(j.mid.getX() + x, y, j.mid.getZ() + z); if (house(w.getBlockState(p))) j.left.add(p); }
            // where the tomb comes up, the ground turns to its stone
            if (!j.fire && d < 20 && w.random.nextInt(20) > d - 4) { BlockPos g = new BlockPos(j.mid.getX() + x, w.getTopY(net.minecraft.world.Heightmap.Type.OCEAN_FLOOR, j.mid.getX() + x, j.mid.getZ() + z) - 1, j.mid.getZ() + z); if (Heavy.natural(w.getBlockState(g)) || w.getBlockState(g).isOf(Blocks.DIRT_PATH)) w.setBlockState(g, (w.random.nextInt(9) == 0 ? Blocks.VERDANT_FROGLIGHT : w.random.nextInt(3) == 0 ? Blocks.POLISHED_BLACKSTONE : Blocks.POLISHED_DEEPSLATE).getDefaultState(), Block.NOTIFY_LISTENERS); }
        }
    }
}
