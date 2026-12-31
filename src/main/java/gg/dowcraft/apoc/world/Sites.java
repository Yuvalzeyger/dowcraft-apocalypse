package gg.dowcraft.apoc.world;

import com.mojang.datafixers.util.Pair;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.structure.Structure;

/** Relics lie where Minecraft hides its rare things: at temples, outposts and mansions, and in landscapes you seldom see. */
public final class Sites {
    // Yuval's list of what is rare (30 Dec): relic points lie at these and nowhere else. What is under the ground (ancient cities, strongholds) gets its point on the surface above.
    // Not possible in 1.21.1: desert wells and fossils (no way to look them up), pale garden (a later version), End cities and ships (the End has its own rule).
    private static final List<String> BUILT = List.of("ancient_city", "stronghold", "mansion", "pillager_outpost", "monument");
    private static final Set<String> WILD = Set.of("windswept_gravelly_hills", "stony_peaks", "mushroom_fields", "frozen_peaks", "jagged_peaks", "windswept_forest", "windswept_savanna", "ice_spikes", "cherry_grove", "eroded_badlands", "snowy_slopes", "savanna_plateau");
    private static final Map<String, String> NAMES = Map.of("ancient_city", "an ancient city", "stronghold", "a stronghold", "mansion", "a woodland mansion", "pillager_outpost", "a pillager outpost", "monument", "an ocean monument");

    private Sites() {}

    private static boolean dry(ServerWorld w, int x, int z) { return WorldMaker.height(w, x, z) >= w.getSeaLevel() - 1; }

    /** This many places for relics, spread fairly: first the nearest one to each army, then others further out. */
    static List<BlockPos> find(ServerWorld w, List<BlockPos> armies, int want, double reach, Random rnd) {
        long t = System.nanoTime();
        List<BlockPos> l = new ArrayList<>();
        var reg = w.getRegistryManager().get(RegistryKeys.STRUCTURE);
        List<RegistryEntry<Structure>> built = new ArrayList<>();
        if (w.getServer().getSaveProperties().getGeneratorOptions().shouldGenerateStructures()) for (String s : BUILT) reg.getEntry(Identifier.ofVanilla(s)).ifPresent(built::add);
        for (int i = 0; l.size() < want && i < want * 3; i++) {
            if ((System.nanoTime() - t) / 1_000_000_000L >= 12) break;
            BlockPos from = i < armies.size() ? armies.get(i) : armies.get(0).add((int) ((rnd.nextDouble() - 0.5) * 2.4 * reach), 0, (int) ((rnd.nextDouble() - 0.5) * 2.4 * reach));
            from = from.withY(64);
            BlockPos at = null;
            // two in three at something built, one in three at a rare landscape; whichever is missing gives way to the other
            boolean wild = i % 3 == 2;
            for (int k = 0; k < 2 && !fits(l, armies, at); k++, wild = !wild) {
                if (wild) {
                    var p = w.locateBiome(b -> b.getKey().map(q -> WILD.contains(q.getValue().getPath())).orElse(false), from, 1800, 64, 64);
                    at = p == null ? null : level(w, p.getFirst(), rnd);
                } else if (!built.isEmpty()) {
                    Pair<BlockPos, RegistryEntry<Structure>> p = w.getChunkManager().getChunkGenerator().locateStructure(w, RegistryEntryList.of(built), from, 60, false);
                    at = p == null || !dry(w, p.getFirst().getX() + 8, p.getFirst().getZ() + 8) ? null : p.getFirst();
                }
            }
            if (fits(l, armies, at)) l.add(at);
        }
        Apocalypse.LOG.info("Relic sites: {} of {} in {} ms", l.size(), want, (System.nanoTime() - t) / 1_000_000);
        return l;
    }

    private static boolean fits(List<BlockPos> l, List<BlockPos> armies, BlockPos at) {
        if (at == null) return false;
        for (BlockPos o : l) if (Math.hypot(o.getX() - at.getX(), o.getZ() - at.getZ()) < 120) return false;
        for (BlockPos o : armies) if (Math.hypot(o.getX() - at.getX(), o.getZ() - at.getZ()) < 60) return false;
        return true;
    }

    private static BlockPos level(ServerWorld w, BlockPos p, Random rnd) {
        for (int i = 0; i < 12; i++) { int x = p.getX() + rnd.nextInt(16 + i * 6) - 8 - i * 3, z = p.getZ() + rnd.nextInt(16 + i * 6) - 8 - i * 3; if (WorldMaker.flat(w, x, z, 5)) return new BlockPos(x, 64, z); }
        return dry(w, p.getX(), p.getZ()) ? p : null;
    }

    /** The building this place was chosen for, once its land is there. */
    private static StructureStart start(ServerWorld w, BlockPos p) {
        for (var e : w.getChunk(p).getStructureStarts().entrySet()) if (e.getValue().hasChildren() && name(w, e.getKey()) != null) return e.getValue();
        return null;
    }

    private static String name(ServerWorld w, Structure s) {
        Identifier id = w.getRegistryManager().get(RegistryKeys.STRUCTURE).getId(s);
        return id == null || !BUILT.contains(id.getPath()) ? null : NAMES.getOrDefault(id.getPath(), "a ruined portal");
    }

    static String name(ServerWorld w, BlockPos p) { StructureStart s = start(w, p); return s == null ? "a rare place" : name(w, s.getStructure()); }

    /** On top of a pyramid, right beside anything else, on the flattest side. */
    static BlockPos spot(ServerWorld w, BlockPos p) {
        StructureStart s = start(w, p);
        if (s == null) return DowWorld.surface(w, p.getX(), p.getZ());
        BlockBox b = s.getBoundingBox();
        BlockPos c = b.getCenter();
        if ("a desert pyramid".equals(name(w, s.getStructure()))) return DowWorld.surface(w, c.getX(), c.getZ());
        BlockPos best = null;
        double least = 1e9;
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            int x = c.getX() + (int) Math.round(Math.cos(a) * (b.getBlockCountX() / 2.0 + 6)), z = c.getZ() + (int) Math.round(Math.sin(a) * (b.getBlockCountZ() / 2.0 + 6));
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            BlockPos q = DowWorld.surface(w, x, z);
            double n = w.getFluidState(q.down()).isEmpty() ? 0 : 50;
            for (int[] d : new int[][] {{3, 3}, {-3, 3}, {3, -3}, {-3, -3}}) n += Math.abs(DowWorld.surface(w, x + d[0], z + d[1]).getY() - q.getY());
            if (n < least) { least = n; best = q; }
        }
        return best == null ? DowWorld.surface(w, c.getX(), c.getZ()) : best;
    }

    /** A free spot of ground near the middle of a village: no roof, no field, no well. */
    static BlockPos square(ServerWorld w, BlockPos p) {
        BlockPos best = null;
        double least = 1e9;
        for (int x = -24; x <= 24; x += 3) for (int z = -24; z <= 24; z += 3) {
            if (!w.isChunkLoaded(p.getX() + x + 3 >> 4, p.getZ() + z + 3 >> 4) || !w.isChunkLoaded(p.getX() + x - 3 >> 4, p.getZ() + z - 3 >> 4)) continue;
            double n = Math.hypot(x, z) * 0.35;
            int y = DowWorld.surface(w, p.getX() + x, p.getZ() + z).getY();
            for (int a = -3; a <= 3 && n < least; a += 1) for (int b = -3; b <= 3; b += 1) {
                BlockPos q = DowWorld.surface(w, p.getX() + x + a, p.getZ() + z + b);
                var s = w.getBlockState(q.down());
                boolean land = s.isIn(net.minecraft.registry.tag.BlockTags.DIRT) || s.isIn(net.minecraft.registry.tag.BlockTags.SAND) || s.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_OVERWORLD) || s.isOf(net.minecraft.block.Blocks.DIRT_PATH) || s.isOf(net.minecraft.block.Blocks.GRAVEL) || s.isIn(net.minecraft.registry.tag.BlockTags.TERRACOTTA) || s.isOf(net.minecraft.block.Blocks.SNOW_BLOCK) || s.isOf(net.minecraft.block.Blocks.SANDSTONE);
                n += (land ? 0 : 3) + Math.abs(q.getY() - y) * 0.8;
            }
            if (n < least) { least = n; best = new BlockPos(p.getX() + x, y, p.getZ() + z); }
        }
        return best == null ? DowWorld.surface(w, p.getX(), p.getZ()) : best;
    }
}
