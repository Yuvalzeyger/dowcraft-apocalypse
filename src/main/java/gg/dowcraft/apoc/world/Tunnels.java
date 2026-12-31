package gg.dowcraft.apoc.world;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/**
 * Real Tyranid tunnels (T55): a line of air dug through natural ground, down a ramp, along, up a ramp.
 * Rippers' tunnels are three wide and high with a sculk floor and a light every twelve blocks; a burrowing brood's is two by two.
 * Nothing people built is touched: the tunnel ends in front of it.
 */
public final class Tunnels {
    private static final class Dig { ServerWorld w; List<BlockPos> line; int at, wide, speed; UUID owner; Runnable done; }
    private static final List<Dig> all = new ArrayList<>();

    private Tunnels() {}

    public static void clear() { all.clear(); }
    public static int running(UUID owner) { int n = 0; for (Dig d : all) if (owner.equals(d.owner)) n++; return n; }

    /** The way from a to b: one block down for each block along until 8 under the lower end, level, then up again. */
    public static List<BlockPos> line(BlockPos a, BlockPos b) {
        List<BlockPos> l = new ArrayList<>();
        int n = (int) Math.max(1, Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ())), low = Math.min(a.getY(), b.getY()) - 8;
        for (int i = 0; i <= n; i++) {
            int y = Math.max(low, Math.max(a.getY() - i, b.getY() - (n - i)));
            l.add(new BlockPos(a.getX() + (b.getX() - a.getX()) * i / n, y, a.getZ() + (b.getZ() - a.getZ()) * i / n));
        }
        return l;
    }

    public static void start(ServerWorld w, UUID owner, BlockPos a, BlockPos b, int wide, int speed, Runnable done) {
        Dig d = new Dig();
        d.w = w; d.owner = owner; d.line = line(a, b); d.wide = wide; d.speed = speed; d.done = done;
        all.add(d);
    }

    private static boolean soft(ServerWorld w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.isAir() || w.getBlockEntity(p) == null && s.getHardness(w, p) >= 0 && (Heavy.natural(s) || s.isOf(Blocks.SCULK) || !s.getFluidState().isEmpty());
    }

    /** Once a second. */
    public static void tick() {
        for (Dig d : new ArrayList<>(all)) {
            for (int k = 0; k < d.speed && d.at < d.line.size(); k++, d.at++) {
                BlockPos c = d.line.get(d.at);
                if (!d.w.isChunkLoaded(c)) { k = d.speed; break; }
                // something built stands in the way: the tunnel ends here
                if (!soft(d.w, c) || !soft(d.w, c.up())) { d.at = d.line.size(); break; }
                int r = d.wide >= 3 ? 1 : 0, far = d.wide >= 3 ? 1 : (d.wide == 2 ? 1 : 0);
                for (int x = -r; x <= far; x++) for (int z = -r; z <= far; z++) for (int y = 0; y < Math.max(2, d.wide); y++) {
                    BlockPos p = c.add(x, y, z);
                    BlockState s = d.w.getBlockState(p);
                    if (s.isAir() || !soft(d.w, p)) continue;
                    // open sky stays open; water and lava beside the tunnel are stopped up, not let in
                    d.w.setBlockState(p, Blocks.AIR.getDefaultState());
                }
                if (d.wide >= 3) {
                    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) { BlockPos f = c.add(x, -1, z); BlockState s = d.w.getBlockState(f); if (!s.isAir() && soft(d.w, f) && s.getFluidState().isEmpty()) d.w.setBlockState(f, Blocks.SCULK.getDefaultState()); else if (!s.getFluidState().isEmpty()) d.w.setBlockState(f, Blocks.SCULK.getDefaultState()); }
                    for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 0; y < 3; y++) { if (Math.abs(x) < 2 && Math.abs(z) < 2) continue; BlockPos q = c.add(x, y, z); if (!d.w.getFluidState(q).isEmpty()) d.w.setBlockState(q, Blocks.SCULK.getDefaultState()); }
                    if (d.at % 12 == 6 && d.w.getTopY(Heightmap.Type.MOTION_BLOCKING, c.getX(), c.getZ()) > c.getY() + 4) { BlockPos roof = c.up(3); if (soft(d.w, roof) && !d.w.getBlockState(roof).isAir()) d.w.setBlockState(roof, Blocks.SHROOMLIGHT.getDefaultState()); }
                }
                d.w.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.DIRT.getDefaultState()), c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5, 8, 0.6, 0.6, 0.6, 0.1);
            }
            if (d.at >= d.line.size()) { all.remove(d); if (d.done != null) d.done.run(); }
        }
    }
}
