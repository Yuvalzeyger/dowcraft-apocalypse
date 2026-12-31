package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.block.WallBlock;
import gg.dowcraft.entity.BoltEntity;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Walls: built by builders, shot at with rifles and cannons, and mended. */
final class Walls2 {
    private static StructureEntity wall;
    private static BlockPos at;

    static int blocks(ServerWorld w, BlockPos c, int r) {
        int n = 0;
        for (BlockPos p : BlockPos.iterate(c.add(-r, 0, -r), c.add(r, 9, r))) if (w.getBlockState(p).getBlock() instanceof WallBlock) n++;
        return n;
    }

    private static List<StructureEntity> walls(ServerWorld w, BlockPos c, int r) { return w.getEntitiesByClass(StructureEntity.class, new Box(c).expand(r, 40, r), StructureEntity::isWall); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (t == 0) {
            p.setInvulnerable(true);
            for (Sheets.VehicleRow v : Sheets.VEHICLES) Play.log("gun {} {}", v.id(), Siege.gun(v.ebps(), true));
            for (Sheets.RoleRow r : Sheets.ROLES) if (Siege.gun(r.ebps(), false).damage() > 0) Play.log("troop {} {}", r.id(), Siege.gun(r.ebps(), false));
        }
        if (Boolean.getBoolean("apoc.heat")) { heat(s, p, t, w, c); return; }
        if (t == 5) {
            c.bankReq = 2000;
            for (String i : new String[] {"minecraft:stone_bricks"}) for (int k = 0; k < 9; k++) p.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.registry.Registries.ITEM.get(net.minecraft.util.Identifier.of(i)), 64));
            p.refreshPositionAndAngles(c.hq.getX() + 14, c.hq.getY(), c.hq.getZ(), -90, 0);
            p.setHeadYaw(-90);
            Play.log("fortify: {}", Siege.fortify(p, false));
            for (var e : w.iterateEntities()) if (e instanceof StructureEntity x) Play.log("structure {} wall {} at {} hp {}", x.part(), x.isWall(), x.getBlockPos(), x.getHealth());
            for (int i = 0; i < 6; i++) DowWorld.spawnWorker(w, c.faction, c.army, p.getUuid(), -1, c.hq.add(16, 0, i), c.hq);
        }
        BlockPos front = c.hq.add(26, 0, 0);
        if (t == 7) for (var e : w.iterateEntities()) if (e instanceof StructureEntity x) Play.log("later {} wall {} at {} hp {}", x.part(), x.isWall(), x.getBlockPos(), x.getHealth());
        if (t > 5 && t % 200 == 0 && t < 2400) Play.log("t={} wall blocks {} pieces built {}/{} workers {}", t / 20, blocks(w, front, 16), walls(w, front, 16).stream().filter(StructureEntity::built).count(), walls(w, front, 16).size(), w.getEntitiesByClass(WorkerEntity.class, new Box(front).expand(60), x -> true).size());
        if (t == 2400) {
            for (StructureEntity x : walls(w, front, 16)) if (x.part().equals("wall") && x.built()) wall = x;
            if (wall == null) { Play.log("no wall was finished"); s.stop(false); wall = null; return; }
            for (WorkerEntity x : w.getEntitiesByClass(WorkerEntity.class, new Box(front).expand(90), x -> true)) x.setAiDisabled(true);
            at = wall.getBlockPos();
            Vec3d from = wall.getPos().add(12, 2.5, 0);
            Sheets.VehicleRow tank = Sheets.VEHICLES.stream().filter(v -> v.id().equals("chaos.chaos_predator")).findFirst().orElse(Sheets.VEHICLES.stream().filter(v -> v.faction().equals("chaos") && Siege.gun(v.ebps(), true).damage() > 20).findFirst().orElseThrow());
            VehicleEntity v = DowCraft.VEHICLE.create(w);
            v.setup(tank.index(), 0, VehicleEntity.AUTO, null);
            v.refreshPositionAndAngles(from.x + 4, from.y, from.z, 0, 0);
            w.spawnEntity(v);
            WarriorEntity g = w.getEntitiesByClass(WarriorEntity.class, new Box(at).expand(200), x -> true).stream().findFirst().orElse(null);
            Play.log("before: {} blocks, wall health {} tank {} {}", blocks(w, at, 2), wall.getHealth(), tank.id(), Siege.gunOf(v));
            int a = blocks(w, at, 2);
            for (int i = 0; i < 20; i++) Siege.impact(w, wall.getPos().add(1.4, 2, 0), new Siege.Gun(0, 0), 1);
            Play.log("20 bolter hits: {} blocks gone", a - blocks(w, at, 2));
            for (int i = 0; i < 6; i++) BoltEntity.fireAt(w, from, wall.getPos().add(0, 2, 0), 4, 40, 0xffffff, v, 1);
            v.setAiDisabled(true);
        }
        if (t == 2440) {
            Play.log("after 6 tank shells: {} blocks, {} holes, wall health {}", blocks(w, at, 2), Siege.holes(wall, w).size(), wall.getHealth());
            for (VehicleEntity v : w.getEntitiesByClass(VehicleEntity.class, new Box(at).expand(60), x -> x.faction() == 1)) v.discard();
            for (WorkerEntity x : w.getEntitiesByClass(WorkerEntity.class, new Box(front).expand(90), x -> true)) x.setAiDisabled(false);
        }
        if (t > 2440 && t % 200 == 0 && t < 3600) Play.log("t={} mending: holes {} health {}", t / 20, wall.isAlive() ? Siege.holes(wall, w).size() : -1, wall.getHealth());
        if (t == 3600 && !st.bases.isEmpty()) {
            BlockPos b = st.bases.get(0).pos;
            p.refreshPositionAndAngles(b.getX() - 50, 90, b.getZ(), 0, 0);
            w.getChunkManager().updatePosition(p);
        }
        if (t > 3700 && t % 600 == 0) Play.log("t={} enemy walls {} built {} blocks {}", t / 20, walls(w, st.bases.get(0).pos, 60).size(), walls(w, st.bases.get(0).pos, 60).stream().filter(StructureEntity::built).count(), blocks(w, st.bases.get(0).pos, 46));
        if (t > 3700 && t % 600 == 0) for (var e : w.iterateEntities()) if (e instanceof WorkerEntity x && x.owner() == null && x.squaredDistanceTo(p) < 22500) Play.log("  worker of {} at {} building {} base {} sites {}", x.faction(), x.getBlockPos(), x.building(), st.bases.get(0).pos, DowWorld.sites(w, x.siteKey()).size());
        if (t == 3590) s.stop(false);
    }

    private static final java.util.Map<BlockPos, String> pads = new java.util.LinkedHashMap<>();

    private static int stone(ServerWorld w, BlockPos o) { int n = 0; for (BlockPos p : BlockPos.iterate(o, o.add(5, 3, 3))) if (!w.getBlockState(p).isAir() && !w.getBlockState(p).isOf(net.minecraft.block.Blocks.FIRE)) n++; return n; }

    private static int fire(ServerWorld w, BlockPos o) { int n = 0; for (BlockPos p : BlockPos.iterate(o.add(-6, -1, -6), o.add(9, 7, 9))) if (w.getBlockState(p).isOf(net.minecraft.block.Blocks.FIRE)) n++; return n; }

    /** Every upgrade gun of the first army and one of each other kind against a block of stone and a cow. */
    private static void heat(MinecraftServer s, ServerPlayerEntity p, int t, ServerWorld w, DowState.Choice c) {
        if (t == 5) {
            int k = 0;
            for (Sheets.VehicleRow v : Sheets.VEHICLES) { var h = gg.dowcraft.apoc.world.Heat.class; VehicleEntity e = DowCraft.VEHICLE.create(w); e.setup(v.index(), 1, VehicleEntity.AUTO, null); java.util.Set<String> l = new java.util.TreeSet<>(); for (int i = 0; i < 40; i++) l.add(gg.dowcraft.apoc.world.Heat.of(e).toString()); if (l.size() > 1 || !l.contains(gg.dowcraft.apoc.world.Heat.COLD.toString())) Play.log("vehicle {} {}", v.id(), l); }
            for (int f = 0; f < Sheets.FACTIONS.size(); f++) for (int slot = 0; slot < 40; slot++) for (int u = -1; u < 12; u++) {
                WarriorEntity e = DowCraft.WARRIOR.create(w);
                try { e.setup(f, 1, slot, null); } catch (RuntimeException x) { break; }
                if (e.baseRole() == null || !e.baseRole().row().faction().equals(Sheets.FACTIONS.get(f).id())) break;
                Sheets.RoleRow r = e.baseRole().row();
                if (u >= r.upgrades().size()) break;
                if (u >= 0 && r.upgrades().get(u).melee()) continue;
                e.setUpgrades(u, -1);
                var h = gg.dowcraft.apoc.world.Heat.of(e);
                if (!h.any()) continue;
                String name = r.id() + (u < 0 ? "" : " with " + r.upgrades().get(u).name());
                if (pads.containsValue(name)) continue;
                Play.log("troop {} {}", name, h);
                BlockPos o = c.hq.add(34 + k % 4 * 15, 0, (k / 4 - 2) * 15);
                k++;
                w.getChunk(o);
                for (BlockPos q : BlockPos.iterate(o, o.add(5, 3, 3))) w.setBlockState(q, (h.flame() ? net.minecraft.block.Blocks.OAK_PLANKS : net.minecraft.block.Blocks.STONE).getDefaultState());
                e.refreshPositionAndAngles(o.getX() - 5, o.getY(), o.getZ() + 1.5, 0, 0);
                e.setAiDisabled(true);
                w.spawnEntity(e);
                var cow = net.minecraft.entity.EntityType.COW.create(w);
                cow.setAiDisabled(true);
                cow.refreshPositionAndAngles(o.getX() - 5, o.getY(), o.getZ() + 6, 0, 0);
                w.spawnEntity(cow);
                for (int i = 0; i < 4; i++) BoltEntity.fireAt(w, e.getEyePos(), new Vec3d(o.getX() + 0.5, o.getY() + 1.5, o.getZ() + 1.5), 0.1f, 30, 0xffffff, e, f);
                BoltEntity.fireAt(w, e.getEyePos(), cow.getEyePos(), 0.1f, 30, 0xffffff, e, f);
                pads.put(o, name);
            }
        }
        if (t == 40 || t == 260 || t == 600) pads.forEach((o, n) -> Play.log("t={} {}: {} of 96 blocks left, {} fires, burning {}", t, n, stone(w, o), fire(w, o), w.getEntitiesByClass(net.minecraft.entity.passive.CowEntity.class, new Box(o).expand(9), x -> x.isOnFire()).size()));
        if (t == 610) s.stop(false);
    }
}
