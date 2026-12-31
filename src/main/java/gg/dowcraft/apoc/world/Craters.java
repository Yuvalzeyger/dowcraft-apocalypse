package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.rules.WorldOption;
import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * The holes that artillery shells and superweapons leave (rule BLAST_BLOCKS: off, a third of the blast, the whole blast).
 * A bowl, half as deep as it is wide. Dug a few thousand blocks a tick so a nuke does not stop the game.
 * Bedrock, obsidian and the like stay; so does anything that holds things (chests, furnaces).
 */
public final class Craters {
    private static final class Job { ServerWorld w; BlockPos c; int r, x, y; }
    private static final Deque<Job> jobs = new ArrayDeque<>();
    private static final int PER_TICK = 4000;

    private Craters() {}

    public static void clear() { jobs.clear(); }

    /** How wide a hole a blast of this many blocks digs under the rule, 0 for none. */
    public static int size(double blast) {
        int k = Match.server() == null ? 0 : (int) Match.settings().get(WorldOption.BLAST_BLOCKS);
        double times = Match.settings().get(WorldOption.DESTROY_SUPER);
        return k <= 0 || times <= 0 ? 0 : (int) Math.round(Math.min(64, (k == 1 ? blast / 3 : blast) * times));
    }

    public static void blow(ServerWorld w, Vec3d at, double blast) {
        int r = size(blast);
        if (r < 1 || jobs.size() > 12) return;
        Job j = new Job();
        j.w = w; j.c = BlockPos.ofFloored(at); j.r = r; j.x = -r; j.y = r / 2;
        jobs.add(j);
    }

    /** Every tick. */
    public static void tick() {
        int left = PER_TICK;
        while (left > 0 && !jobs.isEmpty()) {
            Job j = jobs.peek();
            double deep = Math.max(1, j.r * 0.5);
            BlockPos.Mutable p = new BlockPos.Mutable();
            // from the top down, one slice of x at a time
            while (left > 0 && j.y >= -(int) deep) {
                for (; j.x <= j.r && left > 0; j.x++) for (int z = -j.r; z <= j.r; z++) {
                    left--;
                    if ((j.x * j.x + z * z) / (double) (j.r * j.r) + (j.y * j.y) / (deep * deep) > 1) continue;
                    p.set(j.c.getX() + j.x, j.c.getY() + j.y, j.c.getZ() + z);
                    if (!j.w.isChunkLoaded(p)) continue;
                    BlockState b = j.w.getBlockState(p);
                    if (b.isAir() || b.getHardness(j.w, p) < 0 || b.getBlock().getBlastResistance() >= 600 || b.hasBlockEntity() || !b.getFluidState().isEmpty()) continue;
                    j.w.setBlockState(p, Blocks.AIR.getDefaultState(), 2 | 16);
                }
                if (j.x > j.r) { j.x = -j.r; j.y--; }
            }
            if (j.y < -(int) deep) {
                jobs.poll();
                // scorched rim
                for (int i = 0; i < Math.min(40, j.r * 3); i++) { double a = j.w.random.nextDouble() * Math.PI * 2; BlockPos q = gg.dowcraft.world.DowWorld.surface(j.w, j.c.getX() + (int) (Math.cos(a) * j.r), j.c.getZ() + (int) (Math.sin(a) * j.r)); if (j.w.isChunkLoaded(q) && j.w.getBlockState(q).isAir() && j.w.getBlockState(q.down()).isSolidBlock(j.w, q.down()) && j.w.random.nextInt(3) == 0) j.w.setBlockState(q, Blocks.FIRE.getDefaultState()); }
            }
        }
    }
}
