package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Jobs;
import gg.dowcraft.apoc.world.Trees;
import gg.dowcraft.apoc.world.Trees.Effect;
import gg.dowcraft.apoc.world.Workers;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The worker trees (the table) and the job frame: -Dapoc.mode=tree -Dapoc.race=N. */
final class Tree {
    private static WorkerEntity man;
    private static WarriorEntity lead;
    private static VehicleEntity car;
    private static StructureEntity frame;
    private static BlockPos hold;
    private static void log(String s, Object... o) { Play.log("TREE " + s, o); }
    private static String f(double d) { return String.format("%.2f", d); }

    private static String stats(LivingEntity e) { return e == null ? "-" : "health " + f(e.getMaxHealth()) + " speed " + f(e.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED)) + " dmg x" + f(Trees.of(e, Effect.DAMAGE)) + " armour x" + f(Trees.of(e, Effect.ARMOUR)) + " repair x" + f(Trees.of(e, Effect.REPAIR)) + " build x" + f(Trees.of(e, Effect.BUILD)); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            c.bankReq = c.bankPow = 9000;
            p.setInvulnerable(true);
            for (String x : gg.dowcraft.apoc.ai.Ways.lines()) log("way {}", x);
            log("rows {} jobs {} built {}", Trees.size(), Jobs.all().size(), Jobs.all().stream().filter(j -> Jobs.built(j.id())).map(Jobs.Job::id).toList());
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Sheets.FactionRow fr : Sheets.FACTIONS) if (seen.add(fr.id())) {
                String r = fr.id();
                StringBuilder b = new StringBuilder();
                for (int i = 1; i <= 5; i++) b.append(" | ").append(i).append(": ").append(Trees.words(r, Trees.WORKER, i));
                log("race {}{} jobs {}{}", r, Trees.unfinished(r, Trees.WORKER) ? " (unfinished)" : "", Jobs.all().stream().filter(j -> j.needs(r) <= 5).map(j -> j.id() + j.needs(r)).toList(), b);
                for (Sheets.RoleRow x : Sheets.ROLES) if (x.faction().equals(r) && !Trees.unit(r, x.id() + " " + x.ebps()).isEmpty()) log("  unit {} = {}{}: {}", x.id(), Trees.unit(r, x.id() + " " + x.ebps()), Trees.unfinished(r, Trees.unit(r, x.id())) ? " (unfinished)" : "", Trees.page(r, x.id()));
            }
            for (Sheets.WorkerRow x : Sheets.WORKERS) log("worker of {}: {} {}", x.faction(), x.id(), x.ebps());
            for (Sheets.RoleRow x : Sheets.ROLES) if ((x.id() + x.ebps()).matches(".*(engin|techpriest|archiv|servitor|hellsmith|warpsmith|mek|xv30|builder).*")) log("role {} {} tier {}", x.id(), x.ebps(), x.tier());
            for (int i = 1; i <= 5; i++) { Tech.Item it = Tech.get(race + "/" + Extra.WORK + i); if (it != null) log("research {} {}: {}", i, it.name(), it.help()); }
            man = DowCraft.WORKER.create(w); man.refreshPositionAndAngles(h.getX() + 7, h.getY() + 1, h.getZ() + 7, 0, 0); man.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(man); man.setInvulnerable(true);
            for (Sheets.RoleRow x : Sheets.ROLES) if (lead == null && x.faction().equals(race) && !Trees.unit(race, x.id() + " " + x.ebps()).isEmpty()) { lead = Fix.put(w, c.faction, x.id(), DowWorld.surface(w, h.getX() + 12, h.getZ() + 12), p.getUuid()); if (lead != null) lead.setInvulnerable(true); }
            for (Sheets.VehicleRow v : Sheets.VEHICLES) if (car == null && v.faction().equals(race)) {
                car = DowCraft.VEHICLE.create(w); car.setup(v.index(), 0, VehicleEntity.AUTO, p.getUuid());
                BlockPos q = DowWorld.surface(w, h.getX() + 16, h.getZ() + 12); car.refreshPositionAndAngles(q.getX(), q.getY(), q.getZ(), 0, 0); w.spawnEntity(car); car.setHealth(car.getMaxHealth() * 0.5f);
            }
            log("lead {} car {}", lead == null ? null : lead.role().row().id(), car == null ? null : car.row().id());
        }
        if (t == 60 || t == 120 || t == 180) {
            int l = Workers.level(p.getUuid(), c.faction);
            log("step {} worker: {} pace {} carry x{} loot {} price x{} gather x{} | lead: {} | car: dmg x{} armour x{} regen {} hp {}", l, stats(man), f(Workers.pace(p.getUuid(), c.faction)), f(Trees.worker(p.getUuid(), c.faction, Effect.CARRY)), f(Trees.worker(p.getUuid(), c.faction, Effect.LOOT)), f(Trees.worker(p.getUuid(), c.faction, Effect.PRICE)), f(Trees.worker(p.getUuid(), c.faction, Effect.GATHER)), stats(lead), car == null ? "-" : f(Trees.of(car, Effect.DAMAGE)), car == null ? "-" : f(Trees.of(car, Effect.ARMOUR)), car == null ? "-" : f(Trees.of(car, Effect.REGEN)), car == null ? "-" : f(car.getHealth() / car.getMaxHealth()));
            for (int i = l + 1; i <= (l == 0 ? 2 : 5); i++) Tech.know(p.getUuid(), race + "/" + Extra.WORK + i);
        }
        if (t == 200) {
            log("jobs known {}", Jobs.known(p.getUuid(), c.faction).stream().map(Jobs.Job::id).toList());
            BlockPos q = DowWorld.surface(w, h.getX() + 14, h.getZ() - 10).down();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) w.setBlockState(q.add(x, 0, z), Blocks.WATER.getDefaultState());
            for (Jobs.Job j : Jobs.known(p.getUuid(), c.faction)) { log("job {} +: {}", j.id(), Jobs.move(p, j.id(), true)); log("job {} + again: {}", j.id(), Jobs.move(p, j.id(), true)); }
            if (Trees.worker(p.getUuid(), c.faction, Effect.TWO_JOBS) > 0) {
                Sheets.PartRow wall = Sheets.PARTS.stream().filter(x -> x.id().equals(race + ".dc_wall")).findFirst().orElse(null);
                if (lead != null) lead.discard();
                BlockPos a = DowWorld.surface(w, man.getBlockX() + 9, man.getBlockZ());
                log("two jobs: wall {}", DowWorld.placeSite(p, wall, a, 0));
                man.setGather(1); hold = a.add(-12, 0, 0);
            }
        }
        if (hold != null && t < 300) { man.getNavigation().stop(); man.refreshPositionAndAngles(hold.getX() + 0.5, hold.getY(), hold.getZ() + 0.5, 0, 0); }
        if (t == 210) for (StructureEntity x : w.getEntitiesByClass(StructureEntity.class, man.getBoundingBox().expand(30), y -> !y.built())) frame = x;
        if (hold != null && t >= 215 && t < 300 && t % 20 == 15) { var l = w.getEntitiesByClass(StructureEntity.class, man.getBoundingBox().expand(30), y -> y.row() != null && y.row().id().contains("wall")); log("t{} wall pieces built {} of {}, man gather {} building {} nearest {}", t, l.stream().filter(StructureEntity::built).count(), l.size(), man.gather(), man.building(), f(l.stream().mapToDouble(y -> Math.sqrt(man.squaredDistanceTo(y))).min().orElse(-1))); }
        if (t >= 300 && t <= 1300 && t % 200 == 100) log("t{} man does '{}' job {} gather {} building {} at {} | frame {} | store {}", t, Jobs.doing(man), Jobs.of(man), man.gather(), man.building(), man.getBlockPos().toShortString(), frame == null ? "-" : f(frame.progress()) + (frame.built() ? " built" : ""), c.store);
        if (t == 1310) {
            for (Jobs.Job j : Jobs.known(p.getUuid(), c.faction)) log("job {} -: {} | left {}", j.id(), Jobs.move(p, j.id(), false), Jobs.of(man));
            log("END"); s.stop(false);
        }
    }
}
