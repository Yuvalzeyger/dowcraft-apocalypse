package gg.dowcraft.apoc.world;

import gg.dowcraft.dow.Rgd;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LightBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Yuval, 31 Dec: many UA units and vehicles carry lamps (gun lights, headlights, searchlights, torches, glowing parts).
 * Here they really light the blocks around them: an unseen light block travels with each of them. Which models, and how
 * bright, comes from the effect names in UA's own model files (resources/apoc_lights/lights.txt). Rule UNIT_LIGHTS.
 */
public final class Lamps {
    private Lamps() {}

    private static final int MOST = 90, FAR = 56;
    private static final Map<String, Integer> BY_MODEL = new HashMap<>(), BY_NAME = new HashMap<>();
    private static final Map<String, Integer> levels = new ConcurrentHashMap<>();
    /** Where each one's light stands now. */
    private static final Map<UUID, BlockPos> lit = new HashMap<>();
    private static boolean dirty, loaded;

    static {
        try (InputStream in = Lamps.class.getResourceAsStream("/apoc_lights/lights.txt")) {
            if (in != null) for (String l : new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList()) {
                int eq = l.lastIndexOf('=');
                if (l.startsWith("#") || eq < 0) continue;
                String key = l.substring(0, eq).trim();
                int n = Integer.parseInt(l.substring(eq + 1).trim());
                BY_MODEL.merge(key, n, Math::max);
                BY_NAME.merge(key.substring(key.indexOf('/') + 1), n, Math::max);
            }
        } catch (Exception e) { /* no list, no lights */ }
    }

    /** How brightly this unit's model shines in UA: 0 none, 6 a glow, 8 to 11 lamps, 12 a torch, 14 a headlight or searchlight. */
    public static int level(String ebps) {
        if (ebps == null) return 0;
        return levels.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.read(k);
            String a = b == null ? null : Rgd.parse(b).str("entity_blueprint_ext", "animator");
            if (a == null || a.isBlank()) return 0;
            String[] p = a.replace('\\', '/').toLowerCase(Locale.ROOT).split("/");
            String name = p[p.length - 1], race = p.length >= 3 ? p[p.length - 3] : "";
            Integer n = BY_MODEL.get(race + "/" + name);
            if (n == null) n = BY_NAME.get(name);
            return n == null ? 0 : n;
        });
    }

    private static Path file(MinecraftServer s) { return s.getSavePath(net.minecraft.util.WorldSavePath.ROOT).resolve("apoc_unit_lights.txt"); }

    private static boolean free(ServerWorld w, BlockPos p) { if (!w.isChunkLoaded(p)) return false; BlockState b = w.getBlockState(p); return b.isAir() || b.isOf(Blocks.LIGHT); }

    private static boolean ours(ServerWorld w, BlockPos p) { return w.isChunkLoaded(p) && w.getBlockState(p).isOf(Blocks.LIGHT); }

    /** Lights left behind by a game that ended without warning are taken away when the world opens. */
    private static void load(MinecraftServer s) {
        loaded = true;
        try {
            Path f = file(s);
            if (!Files.exists(f)) return;
            ServerWorld w = s.getOverworld();
            for (String l : Files.readAllLines(f)) { String[] q = l.trim().split(" "); if (q.length == 3) { BlockPos p = new BlockPos(Integer.parseInt(q[0]), Integer.parseInt(q[1]), Integer.parseInt(q[2])); w.getChunk(p); if (w.getBlockState(p).isOf(Blocks.LIGHT)) w.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS); } }
            Files.deleteIfExists(f);
        } catch (Exception e) { /* a broken list only leaves a lamp or two */ }
    }

    private static void save(MinecraftServer s) {
        dirty = false;
        try {
            StringBuilder b = new StringBuilder();
            for (BlockPos p : lit.values()) b.append(p.getX()).append(' ').append(p.getY()).append(' ').append(p.getZ()).append('\n');
            Files.writeString(file(s), b.toString());
        } catch (Exception e) { /* next time */ }
    }

    /** Every light out: the rule was switched off, or the world closes. */
    public static void out(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        for (BlockPos p : lit.values()) if (ours(w, p)) w.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        lit.clear();
        save(s);
    }

    public static int count() { return lit.size(); }
    /** For tests: how far the last look got. */
    public static String why = "never ran", last = "";

    /** Every fourth tick. */
    public static void tick(MinecraftServer s) {
        if (!loaded) load(s);
        int mode = (int) Match.settings().get(WorldOption.UNIT_LIGHTS);
        if (mode <= 0) { if (!lit.isEmpty()) out(s); return; }
        ServerWorld w = s.getOverworld();
        int least = mode == 1 ? 8 : 1;
        List<ServerPlayerEntity> eyes = new ArrayList<>();
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) if (p.getServerWorld() == w && (!gg.dowcraft.apoc.ai.Avatar.is(p) || System.getProperty("apoc.test") != null)) eyes.add(p);
        Set<UUID> keep = new HashSet<>();
        int shining = 0, close = 0, dark = 0;
        // by day under the open sky a lamp changes nothing: save the work
        boolean day = w.isDay() && !w.isRaining();
        if (!eyes.isEmpty()) for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (keep.size() >= MOST) break;
            if (!(r.live instanceof LivingEntity e) || !e.isAlive() || e.getWorld() != w || e.isInvisible()) continue;
            String ebps = e instanceof WarriorEntity m && m.baseRole() != null ? m.baseRole().row().ebps() : e instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : null;
            int n = level(ebps);
            if (n < least) continue;
            shining++;
            boolean near = false;
            for (ServerPlayerEntity p : eyes) if (p.squaredDistanceTo(e) < FAR * FAR) { near = true; break; }
            if (!near) continue;
            close++;
            BlockPos at = BlockPos.ofFloored(e.getX(), e.getY() + Math.min(2.2, e.getHeight() * 0.8), e.getZ());
            // inside a doorway, a frame or tall plants: the nearest free block beside or above
            if (!free(w, at)) for (BlockPos q : new BlockPos[] {at.up(), at.north(), at.south(), at.east(), at.west(), at.down(), at.up(2)}) if (free(w, q)) { at = q; break; }
            if (day && w.isSkyVisible(at)) continue;
            dark++;
            BlockPos was = lit.get(r.id);
            if (at.equals(was) && ours(w, at)) { keep.add(r.id); continue; }
            BlockState there = w.getBlockState(at);
            last = at + " " + there.getBlock() + " loaded " + w.isChunkLoaded(at);
            if (!there.isAir() && !there.isOf(Blocks.LIGHT)) { if (was != null && ours(w, was)) keep.add(r.id); continue; }
            if (was != null && ours(w, was) && !lit.containsValue(at)) w.setBlockState(was, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            w.setBlockState(at, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, Math.min(15, n)), Block.NOTIFY_LISTENERS);
            lit.put(r.id, at);
            keep.add(r.id);
            dirty = true;
        }
        why = "mode " + mode + " eyes " + eyes.size() + " day " + day + " with a light " + shining + " near " + close + " in the dark " + dark + " last " + last + " lit " + lit.size();
        for (Iterator<Map.Entry<UUID, BlockPos>> it = lit.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, BlockPos> x = it.next();
            if (keep.contains(x.getKey())) continue;
            it.remove();
            if (ours(w, x.getValue()) && !lit.containsValue(x.getValue())) w.setBlockState(x.getValue(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            dirty = true;
        }
        if (dirty && s.getTicks() % 100 < 4) save(s);
    }
}
