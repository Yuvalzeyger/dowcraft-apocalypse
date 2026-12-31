package gg.dowcraft.apoc.plan;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;

/** A building on paper: blocks around the middle of its floor. */
public record Design(String name, List<Cell> cells) {
    public static final int MAX = 30000;

    public record Cell(int x, int y, int z, BlockState state) {}

    /** Blocks that builders can't or shouldn't place. */
    public static boolean allowed(BlockState s) {
        if (s.isAir() || s.getBlock() instanceof FluidBlock || s.isOf(Blocks.STRUCTURE_VOID) || s.isOf(Blocks.STRUCTURE_BLOCK) || s.isOf(Blocks.JIGSAW) || s.isOf(Blocks.SPAWNER)
            || s.isOf(Blocks.TRIAL_SPAWNER) || s.isOf(Blocks.VAULT) || s.isOf(Blocks.MOVING_PISTON) || s.isOf(Blocks.PISTON_HEAD) || s.isOf(Blocks.FIRE) || s.isOf(Blocks.SOUL_FIRE)) return false;
        return s.getBlock().getHardness() >= 0 && !Registries.BLOCK.getId(s.getBlock()).getNamespace().equals("dowcraft");
    }

    /** Puts the middle of the floor at 0, 0, 0. */
    public static Design centred(String name, List<Cell> raw) {
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1;
        for (Cell c : raw) {
            x0 = Math.min(x0, c.x); y0 = Math.min(y0, c.y); z0 = Math.min(z0, c.z);
            x1 = Math.max(x1, c.x); z1 = Math.max(z1, c.z);
        }
        int cx = Math.floorDiv(x0 + x1, 2), cz = Math.floorDiv(z0 + z1, 2);
        List<Cell> out = new ArrayList<>(raw.size());
        for (Cell c : raw) out.add(new Cell(c.x - cx, c.y - y0, c.z - cz, c.state));
        return new Design(name, out);
    }

    public Design turned(int quarters) {
        int q = Math.floorMod(quarters, 4);
        if (q == 0) return this;
        BlockRotation r = q == 1 ? BlockRotation.CLOCKWISE_90 : q == 2 ? BlockRotation.CLOCKWISE_180 : BlockRotation.COUNTERCLOCKWISE_90;
        List<Cell> out = new ArrayList<>(cells.size());
        for (Cell c : cells) {
            int x = q == 1 ? -c.z : q == 2 ? -c.x : c.z, z = q == 1 ? c.x : q == 2 ? -c.z : -c.x;
            out.add(new Cell(x, c.y, z, c.state.rotate(r)));
        }
        return new Design(name, out);
    }

    public NbtCompound write() {
        long[] pos = new long[cells.size()];
        int[] ids = new int[cells.size()];
        for (int i = 0; i < pos.length; i++) {
            Cell c = cells.get(i);
            pos[i] = BlockPos.asLong(c.x, c.y, c.z);
            ids[i] = Block.getRawIdFromState(c.state);
        }
        NbtCompound n = new NbtCompound();
        n.putString("name", name);
        n.putLongArray("pos", pos);
        n.putIntArray("ids", ids);
        return n;
    }

    public static Design read(NbtCompound n) {
        long[] pos = n.getLongArray("pos");
        int[] ids = n.getIntArray("ids");
        List<Cell> l = new ArrayList<>();
        for (int i = 0; i < Math.min(pos.length, ids.length); i++) l.add(new Cell(BlockPos.unpackLongX(pos[i]), BlockPos.unpackLongY(pos[i]), BlockPos.unpackLongZ(pos[i]), Block.getStateFromRawId(ids[i])));
        return new Design(n.getString("name"), l);
    }
}
