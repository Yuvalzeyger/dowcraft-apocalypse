package gg.dowcraft.apoc.plan;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FallingBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

/** Work for the builders: which block belongs where. Air means "dig this out". */
public final class Plan {
    public enum Kind {
        BUILD("Building", false), FLATTEN("Flat ground", false), ROAD("Road", false), HOUSES("Houses", false), FARM("Farm", true), WOOD("Woodland", true), QUARRY("Quarry", true),
        PASTURE("Pasture", false), LIGHTS("Lights", false), TRENCH("Trench", false), PAVE("Paved ground", false), FILL("Pattern", false),
        SORT("Tidy storage", true), SMELT("Smelter", false), CANE("Sugar cane farm", false), CANES("Double sugar cane farm", false), MELON("Melon farm", false);
        public final String title;
        /** Keeps making new work: crops grow back, the pit goes deeper. */
        public final boolean goesOn;
        Kind(String t, boolean on) { title = t; goesOn = on; }

        /** Work a race wouldn't do: Necrons don't farm, even when their player gets hungry. */
        public static boolean suits(String kind, String race) {
            if (!gg.dowcraft.apoc.world.Workers.suits(kind, race)) return false;
            return switch (race) {
                case "necrons" -> !java.util.Set.of("FARM", "WOOD", "HOUSES", "PASTURE").contains(kind);
                case "orks" -> !kind.equals("FARM");
                case "dark_eldar" -> !java.util.Set.of("FARM", "PASTURE").contains(kind);
                case "eldar" -> !java.util.Set.of("QUARRY", "TRENCH").contains(kind);
                case "space_marines" -> !kind.equals("PASTURE");
                default -> true;
            };
        }
    }

    public int id, faction, total, done, depth;
    public UUID owner;
    public String name = "";
    public Kind kind = Kind.BUILD;
    public boolean paused;
    public BlockPos from = BlockPos.ORIGIN, to = BlockPos.ORIGIN;
    public final Long2ObjectOpenHashMap<BlockState> cells = new Long2ObjectOpenHashMap<>();
    /** Every block placed, so fences and stairs can join up at the end. */
    final List<Long> placed = new ArrayList<>();
    // not saved
    final LongOpenHashSet claimed = new LongOpenHashSet();
    final java.util.Map<Long, Long> later = new java.util.HashMap<>();
    long[] order;
    boolean changed;
    public String waiting = "";
    int looks;

    public BlockPos middle() { return new BlockPos((from.getX() + to.getX()) / 2, (from.getY() + to.getY()) / 2, (from.getZ() + to.getZ()) / 2); }

    void put(BlockPos p, BlockState s) {
        BlockState was = cells.put(p.asLong(), s);
        if (was == s) return;
        if (was == null) total++;
        changed = true;
        order = null;
    }

    /** 0 dig, 1 full blocks, 2 things that lean on others (torches, doors, rails). */
    private static int stage(BlockState s) {
        if (s.isAir()) return 0;
        return s.isFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN) || s.getBlock() instanceof FallingBlock ? 1 : s.isSolid() ? 1 : 2;
    }

    /** Digging from the top down, then building from the ground up. */
    long[] order() {
        if (order == null) {
            List<Long> l = new ArrayList<>(cells.keySet());
            l.sort((a, b) -> {
                int s = stage(cells.get(a.longValue())), t = stage(cells.get(b.longValue()));
                if (s != t) return Integer.compare(s, t);
                int y = Integer.compare(BlockPos.unpackLongY(a), BlockPos.unpackLongY(b));
                if (y != 0) return s == 0 ? -y : y;
                int x = Integer.compare(BlockPos.unpackLongX(a), BlockPos.unpackLongX(b));
                return x != 0 ? x : Integer.compare(BlockPos.unpackLongZ(a), BlockPos.unpackLongZ(b));
            });
            order = l.stream().mapToLong(Long::longValue).toArray();
        }
        return order;
    }

    NbtCompound write() {
        NbtCompound n = new NbtCompound();
        n.putInt("id", id);
        n.putInt("faction", faction);
        n.putInt("total", total);
        n.putInt("done", done);
        n.putInt("depth", depth);
        n.putUuid("owner", owner);
        n.putString("name", name);
        n.putString("kind", kind.name());
        n.putBoolean("paused", paused);
        n.putLong("from", from.asLong());
        n.putLong("to", to.asLong());
        long[] pos = cells.keySet().toLongArray();
        int[] ids = new int[pos.length];
        for (int i = 0; i < pos.length; i++) ids[i] = Block.getRawIdFromState(cells.get(pos[i]));
        n.putLongArray("pos", pos);
        n.putIntArray("ids", ids);
        return n;
    }

    static Plan read(NbtCompound n) {
        Plan p = new Plan();
        p.id = n.getInt("id");
        p.faction = n.getInt("faction");
        p.total = n.getInt("total");
        p.done = n.getInt("done");
        p.depth = n.getInt("depth");
        p.owner = n.getUuid("owner");
        p.name = n.getString("name");
        try { p.kind = Kind.valueOf(n.getString("kind")); } catch (IllegalArgumentException ignored) {}
        p.paused = n.getBoolean("paused");
        p.from = BlockPos.fromLong(n.getLong("from"));
        p.to = BlockPos.fromLong(n.getLong("to"));
        long[] pos = n.getLongArray("pos");
        int[] ids = n.getIntArray("ids");
        for (int i = 0; i < Math.min(pos.length, ids.length); i++) {
            BlockState s = Block.getStateFromRawId(ids[i]);
            p.cells.put(pos[i], s == null ? Blocks.AIR.getDefaultState() : s);
        }
        return p;
    }
}
