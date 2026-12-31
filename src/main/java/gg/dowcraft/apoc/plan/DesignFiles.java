package gg.dowcraft.apoc.plan;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import gg.dowcraft.apoc.Apocalypse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.datafixer.Schemas;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;

/** Blueprints on disk: Minecraft's own .nbt, WorldEdit's .schem and Litematica's .litematic, all in the "blueprints" folder. */
public final class DesignFiles {
    private DesignFiles() {}

    public static Path folder() {
        Path p = FabricLoader.getInstance().getGameDir().resolve("blueprints");
        try { Files.createDirectories(p); } catch (IOException ignored) {}
        return p;
    }

    public static List<String> list() {
        try (Stream<Path> s = Files.list(folder())) {
            return s.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase(Locale.ROOT).matches(".*\\.(nbt|schem|litematic)")).sorted(String.CASE_INSENSITIVE_ORDER).limit(300).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** null when it can't be read; the reason goes to the log. */
    public static Design load(String file) {
        if (!list().contains(file)) return null;
        String name = file.substring(0, file.lastIndexOf('.')), low = file.toLowerCase(Locale.ROOT);
        try {
            NbtCompound n = NbtIo.readCompressed(folder().resolve(file), NbtSizeTracker.of(64L << 20));
            List<Design.Cell> l = low.endsWith(".schem") ? schem(n) : low.endsWith(".litematic") ? litematic(n) : vanilla(n);
            l.removeIf(c -> !Design.allowed(c.state()));
            if (l.isEmpty() || l.size() > Design.MAX) {
                Apocalypse.LOG.warn("Blueprint {} has {} blocks; it needs 1 to {}", file, l.size(), Design.MAX);
                return null;
            }
            return Design.centred(name, l);
        } catch (IOException | RuntimeException | CommandSyntaxException e) {
            Apocalypse.LOG.warn("Can't read blueprint {}: {}", file, e.toString());
            return null;
        }
    }

    private static List<Design.Cell> vanilla(NbtCompound raw) {
        NbtCompound n = DataFixTypes.STRUCTURE.update(Schemas.getFixer(), raw, NbtHelper.getDataVersion(raw, 500));
        NbtList pal = n.contains("palettes", NbtElement.LIST_TYPE) ? n.getList("palettes", NbtElement.LIST_TYPE).getList(0) : n.getList("palette", NbtElement.COMPOUND_TYPE);
        List<BlockState> states = palette(pal);
        List<Design.Cell> l = new ArrayList<>();
        for (NbtElement e : n.getList("blocks", NbtElement.COMPOUND_TYPE)) {
            NbtCompound b = (NbtCompound) e;
            NbtList p = b.getList("pos", NbtElement.INT_TYPE);
            l.add(new Design.Cell(p.getInt(0), p.getInt(1), p.getInt(2), states.get(b.getInt("state"))));
        }
        return l;
    }

    private static List<BlockState> palette(NbtList pal) {
        List<BlockState> l = new ArrayList<>();
        for (NbtElement e : pal) l.add(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), (NbtCompound) e));
        return l;
    }

    private static List<Design.Cell> schem(NbtCompound root) throws CommandSyntaxException {
        NbtCompound n = root.contains("Schematic") ? root.getCompound("Schematic") : root;
        NbtCompound b = n.contains("Blocks") ? n.getCompound("Blocks") : n;
        byte[] data = b.contains("Data") ? b.getByteArray("Data") : b.getByteArray("BlockData");
        NbtCompound pal = b.getCompound("Palette");
        Map<Integer, BlockState> states = new LinkedHashMap<>();
        for (String k : pal.getKeys()) {
            BlockState s;
            try { s = BlockArgumentParser.block(Registries.BLOCK.getReadOnlyWrapper(), k, false).blockState(); } catch (CommandSyntaxException e) { s = Blocks.AIR.getDefaultState(); }
            states.put(pal.getInt(k), s);
        }
        int w = n.getShort("Width") & 0xFFFF, len = n.getShort("Length") & 0xFFFF;
        List<Design.Cell> l = new ArrayList<>();
        for (int i = 0, at = 0; at < data.length; i++) {
            int v = 0, shift = 0;
            byte x;
            do { x = data[at++]; v |= (x & 127) << shift; shift += 7; } while ((x & 128) != 0 && at < data.length);
            BlockState s = states.getOrDefault(v, Blocks.AIR.getDefaultState());
            if (!s.isAir()) l.add(new Design.Cell(i % w, i / (w * len), i / w % len, s));
        }
        return l;
    }

    private static List<Design.Cell> litematic(NbtCompound n) {
        List<Design.Cell> l = new ArrayList<>();
        NbtCompound regions = n.getCompound("Regions");
        for (String k : regions.getKeys()) {
            NbtCompound r = regions.getCompound(k), size = r.getCompound("Size"), pos = r.getCompound("Position");
            int sx = size.getInt("x"), sy = size.getInt("y"), sz = size.getInt("z"), ax = Math.abs(sx), az = Math.abs(sz);
            int ox = pos.getInt("x") + (sx < 0 ? sx + 1 : 0), oy = pos.getInt("y") + (sy < 0 ? sy + 1 : 0), oz = pos.getInt("z") + (sz < 0 ? sz + 1 : 0);
            List<BlockState> states = palette(r.getList("BlockStatePalette", NbtElement.COMPOUND_TYPE));
            long[] data = r.getLongArray("BlockStates");
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, states.size() - 1)));
            long mask = (1L << bits) - 1, count = (long) ax * Math.abs(sy) * az;
            for (long i = 0; i < count; i++) {
                long at = i * bits;
                int a = (int) (at >> 6), off = (int) (at & 63);
                if (a >= data.length) break;
                long v = data[a] >>> off;
                if (off + bits > 64 && a + 1 < data.length) v |= data[a + 1] << (64 - off);
                BlockState s = states.get((int) (v & mask));
                if (!s.isAir()) l.add(new Design.Cell(ox + (int) (i % ax), oy + (int) (i / ((long) ax * az)), oz + (int) (i / ax % az), s));
            }
        }
        return l;
    }

    /** Saves in Minecraft's own structure format, so structure blocks and other mods can open it. Returns the file name. */
    public static String save(String wanted, List<Design.Cell> raw) throws IOException {
        String name = wanted.strip().replaceAll("[^\\p{L}\\p{N} _.-]", "").strip();
        if (name.isEmpty() || name.startsWith(".")) name = "Building";
        if (name.length() > 48) name = name.substring(0, 48).strip();
        String file = name + ".nbt";
        for (int i = 2; Files.exists(folder().resolve(file)); i++) file = name + " " + i + ".nbt";
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (Design.Cell c : raw) {
            x0 = Math.min(x0, c.x()); y0 = Math.min(y0, c.y()); z0 = Math.min(z0, c.z());
            x1 = Math.max(x1, c.x()); y1 = Math.max(y1, c.y()); z1 = Math.max(z1, c.z());
        }
        Map<BlockState, Integer> pal = new LinkedHashMap<>();
        NbtList blocks = new NbtList();
        for (Design.Cell c : raw) {
            NbtCompound b = new NbtCompound();
            b.put("pos", ints(c.x() - x0, c.y() - y0, c.z() - z0));
            b.putInt("state", pal.computeIfAbsent(c.state(), s -> pal.size()));
            blocks.add(b);
        }
        NbtList palette = new NbtList();
        for (BlockState s : pal.keySet()) palette.add(NbtHelper.fromBlockState(s));
        NbtCompound n = NbtHelper.putDataVersion(new NbtCompound());
        n.put("size", ints(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1));
        n.put("palette", palette);
        n.put("blocks", blocks);
        n.put("entities", new NbtList());
        NbtIo.writeCompressed(n, folder().resolve(file));
        return file;
    }

    private static NbtList ints(int... v) {
        NbtList l = new NbtList();
        for (int i : v) l.add(NbtInt.of(i));
        return l;
    }
}
