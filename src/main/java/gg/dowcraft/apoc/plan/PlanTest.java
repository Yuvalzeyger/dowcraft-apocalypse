package gg.dowcraft.apoc.plan;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Self-test of zones and blueprints. Only runs with -Dapoc.mode=plans. */
public final class PlanTest {
    private static BlockPos o;
    private static void log(String s, Object... a) { Apocalypse.LOG.info("[test] " + s, a); }

    private static NbtCompound ask(String a, BlockPos u, BlockPos v) {
        NbtCompound n = new NbtCompound();
        n.putString("a", a);
        n.putLong("from", u.asLong());
        n.putLong("to", v.asLong());
        return n;
    }

    private static void zone(ServerPlayerEntity p, String k, BlockPos u, BlockPos v) {
        NbtCompound n = ask("zone", u, v);
        n.putString("kind", k);
        Plans.get().act(p, n);
    }

    private static String count(ServerWorld w, BlockPos u, BlockPos v) {
        Map<String, Integer> m = new TreeMap<>();
        for (BlockPos q : BlockPos.iterate(u, v)) if (!w.getBlockState(q).isAir()) m.merge(w.getBlockState(q).getBlock().getTranslationKey().replaceAll(".*\\.", ""), 1, Integer::sum);
        return m.toString();
    }

    public static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        if (t == 1) {
            p.setInvulnerable(true);
            Match.settings().set(WorldOption.PLAN_SPEED, 6);
            Match.settings().set(WorldOption.RAID_SPEED, 0);
            Match.settings().set(WorldOption.ENEMY_AI, 0);
            o = c.hq.add(30, -1, -20);
            p.refreshPositionAndAngles(o.getX(), o.getY() + 1, o.getZ(), 0, 0);
            c.bankReq = 5000;
            c.bankPow = 5000;
            for (String i : new String[] {"stone_bricks", "chiseled_stone_bricks", "oak_planks", "blue_stained_glass_pane", "dirt"}) c.store.put("minecraft:" + i, 2000);
            for (String i : new String[] {"spruce_door", "lantern", "crafting_table", "chest"}) c.store.put("minecraft:" + i, 3);
            for (int i = 0; i < 6; i++) DowWorld.spawnWorker(w, c.faction, c.army, p.getUuid(), -1, o.add(-4, 1, i), c.hq);
            NbtCompound n = ask("place", o.add(4, 1, 4), o);
            n.putString("file", "");
            Plans.get().act(p, n);
            for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) for (int y = 1; y < 3; y++) w.setBlockState(o.add(12 + x, y, z), Blocks.STONE.getDefaultState());
            zone(p, "FLATTEN", o.add(12, 0, 0), o.add(20, 0, 8));
            zone(p, "FARM", o.add(0, 0, 14), o.add(9, 0, 23));
            zone(p, "QUARRY", o.add(12, 0, 14), o.add(18, 0, 20));
            zone(p, "WOOD", o.add(22, 0, 14), o.add(32, 0, 24));
            for (String i : new String[] {"oak_fence", "torch"}) c.store.put("minecraft:" + i, 500);
            for (String i : new String[] {"oak_fence_gate", "hay_block"}) c.store.put("minecraft:" + i, 5);
            zone(p, "PASTURE", o.add(0, 0, 28), o.add(9, 0, 36));
            zone(p, "LIGHTS", o.add(12, 0, 28), o.add(28, 0, 36));
            zone(p, "TRENCH", o.add(0, 0, 40), o.add(12, 0, 42));
            zone(p, "PAVE", o.add(16, 0, 40), o.add(24, 0, 46));
            for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) w.setBlockState(o.add(-20 + x, 1, z), (x + z) % 2 == 0 ? Blocks.STONE_BRICKS.getDefaultState() : Blocks.OAK_PLANKS.getDefaultState());
            NbtCompound y = ask("copy", o.add(-20, 1, 0), o.add(-18, 1, 2));
            y.putString("name", "tile");
            Plans.get().act(p, y);
            NbtCompound z = ask("zone", o.add(30, 0, 40), o.add(38, 0, 48));
            z.putString("kind", "FILL");
            z.putString("file", "tile.nbt");
            Plans.get().act(p, z);
            int had = Plans.get().list.size();
            zone(p, "WOOD", c.hq.add(120, 0, 0), c.hq.add(130, 0, 10));
            log("plans {}, after a woodland outside the control area {}, blueprints {}", had, Plans.get().list.size(), DesignFiles.list());
        }
        if (t > 0 && t % 400 == 0) for (Plan q : Plans.get().list) log("t={} {} {}: left {} of {} waiting '{}' depth {}", t / 20, q.id, q.name, q.cells.size(), q.total, q.waiting, q.depth);
        if (t == 2600) {
            log("wall: {}", gg.dowcraft.apoc.world.Siege.ring(p, o.add(-8, 0, -8), o.add(40, 0, 32)));
        }
        if (t == 2800) c.store.put("minecraft:white_bed", 1);
        if (t == 4000) {
            log("house {}", count(w, o.add(0, 1, 0), o.add(8, 7, 8)));
            log("flat {}", count(w, o.add(12, 1, 0), o.add(20, 4, 8)));
            log("farm {}", count(w, o.add(0, 0, 14), o.add(9, 1, 23)));
            log("pasture {}", count(w, o.add(0, 1, 28), o.add(9, 2, 36)));
            log("lights {}", count(w, o.add(12, 1, 28), o.add(28, 4, 36)));
            log("trench {}", count(w, o.add(0, -1, 40), o.add(12, 0, 42)));
            log("paved {}", count(w, o.add(16, 0, 40), o.add(24, 0, 46)));
            log("pattern {}", count(w, o.add(30, 0, 40), o.add(38, 1, 48)));
            log("wood {}", count(w, o.add(22, 1, 14), o.add(32, 14, 24)));
            log("store {}", c.store);
            try {
                String f = DesignFiles.save("Test house", Zones.copy(w, o.add(1, 0, 1), true, o.add(7, 0, 7), true));
                Design d = DesignFiles.load(f);
                log("copied {}: {} blocks back {}", f, Zones.copy(w, o.add(1, 0, 1), true, o.add(7, 0, 7), true).size(), d == null ? -1 : d.cells().size());
                Files.deleteIfExists(DesignFiles.folder().resolve(f));
                for (String x : List.of("t.schem", "t.litematic")) { Design e = DesignFiles.load(x); log("{}: {}", x, e == null ? "unreadable" : e.cells().size() + " " + e.cells().get(0) + " " + e.cells().get(e.cells().size() - 1)); }
            } catch (Exception e) { log("copy failed {}", e.toString()); }
            for (int a = 0; a < 5; a++) {
                Design d = Houses.of(a).turned(a);
                if (a == 4 && !d.cells().equals(Houses.of(a).cells())) log("turning is wrong");
            }
        }
        if (t == 4010) s.stop(false);
    }
}
