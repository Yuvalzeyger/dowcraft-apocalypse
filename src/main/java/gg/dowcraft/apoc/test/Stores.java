package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.*;
import gg.dowcraft.entity.*;
import gg.dowcraft.world.*;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.*;

/** Food, fuel, redstone, block prices and what workers may gather. */
final class Stores {
    /** Into another body and, when that one dies, into the next. */
    static void become(MinecraftServer s, ServerPlayerEntity p, int t) {
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        ServerWorld w = s.getOverworld();
        java.util.function.Consumer<String> say = x -> Play.log("BECOME {}: slot {} {} hp {}/{} at {} hands {} men {}", x, c.slot, gg.dowcraft.DowData.faction(c.faction).role(c.slot).name(), p.getHealth(), p.getMaxHealth(), p.getBlockPos().toShortString(), java.util.stream.IntStream.range(0, 36).mapToObj(p.getInventory()::getStack).filter(i -> !i.isEmpty()).limit(5).map(i -> i.getName().getString()).toList(), w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(100), v -> p.getUuid().equals(v.owner())).stream().map(v -> v.getName().getString() + " " + Math.round(v.getHealth())).toList());
        if (t == 0) {
            say.accept("start");
            var l = Sheets.ROLES.stream().filter(r -> r.faction().equals("space_marines") && r.id().matches(".*(devastator|assault_marine)")).toList();
            for (var r : l) DowWorld.spawnSquad(p, c, 0, r, p.getBlockPos().add(2, 0, 0));
        }
        if (t == 40) { var m = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(100), v -> p.getUuid().equals(v.owner())); if (!m.isEmpty()) { p.teleport(w, m.get(0).getX() + 1.5, m.get(0).getY(), m.get(0).getZ(), 90, 10); } }
        if (t == 42) { var m = w.getClosestEntity(WarriorEntity.class, net.minecraft.entity.ai.TargetPredicate.createNonAttackable().ignoreVisibility(), p, p.getX(), p.getY(), p.getZ(), p.getBoundingBox().expand(20)); if (m != null) { p.teleport(w, m.getX() + 2, m.getY(), m.getZ(), 90, 0); p.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, m.getBoundingBox().getCenter()); } gg.dowcraft.apoc.kit.Become.ask(p); say.accept("took over"); }
        if (t == 80) { say.accept("later"); p.setInvulnerable(false); p.damage(w.getDamageSources().generic(), 100000); say.accept("after death"); }
        if (t == 120) { say.accept("end"); s.stop(false); }
    }

    /** Do the workers bring anything home by themselves? */
    static void work(MinecraftServer s, ServerPlayerEntity p, int t) {
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        ServerWorld w = s.getOverworld();
        if (t == 0) { p.setInvulnerable(true); c.tier = 3; for (int i = 0; i < 4; i++) DowWorld.spawnWorker(w, c.faction, c.army, p.getUuid(), -1, c.bases.get(0).add(8 + i, 1, 12), c.bases.get(0)).setGather(i); }
        if (t == 20) s.getTickManager().startSprint(30000);
        if (t % 1500 == 1400) { Play.log("WORK t{} store {}", t, c.store); for (var m : w.getEntitiesByClass(WorkerEntity.class, p.getBoundingBox().expand(200), v -> p.getUuid().equals(v.owner()))) Play.log("  gather {} at {} home {} bag {}", m.gather(), m.getBlockPos().toShortString(), c.bases.get(0).toShortString(), m.getMainHandStack()); }
        if (t == 15000) s.stop(false);
    }

    private static BlockPos box;
    private static StructureEntity gen;
    private static VehicleEntity car;
    private static WorkerEntity man;

    private static ChestBlockEntity chest(ServerWorld w, BlockPos p) { w.setBlockState(p, Blocks.CHEST.getDefaultState()); return (ChestBlockEntity) w.getBlockEntity(p); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 0) {
            p.setInvulnerable(true);
            var set = Match.settings();
            set.set(WorldOption.FOOD, 3); set.set(WorldOption.FUEL, 1); set.set(WorldOption.REDSTONE, 2); set.set(WorldOption.MINING, 1); set.set(WorldOption.BLOCK_SCALE, 6); set.set(WorldOption.BLOCK_COST, 3);
            for (WarriorEntity v : w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(200), v -> true)) v.discard();
            Sheets.RoleRow line = Sheets.ROLES.stream().filter(r -> r.faction().equals(race) && r.tier().equals("line")).findFirst().orElseThrow();
            DowWorld.spawnSquad(p, c, 0, line, c.bases.get(0).add(6, 1, 6));
            Sheets.PartRow g = Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("generator")).findFirst().orElseThrow();
            gen = DowWorld.spawnStructure(w, c.faction, c.army, g.id(), DowWorld.surface(w, c.bases.get(0).getX() - 20, c.bases.get(0).getZ()), 0, 1, p.getUuid(), -1);
            car = gg.dowcraft.DowCraft.VEHICLE.create(w);
            car.refreshPositionAndAngles(c.bases.get(0).getX() + 14, c.bases.get(0).getY() + 2, c.bases.get(0).getZ(), 0, 0);
            car.setup(java.util.stream.IntStream.range(0, Sheets.VEHICLES.size()).filter(i -> Sheets.VEHICLES.get(i).faction().equals(race)).findFirst().orElse(0), c.faction, VehicleEntity.AUTO, p.getUuid());
            w.spawnEntity(car);
            man = DowWorld.spawnWorker(w, c.faction, c.army, p.getUuid(), -1, c.bases.get(0).add(3, 1, 3), c.bases.get(0));
            man.setGather(3);
            Play.log("STORES mine iron {} tier {}", Provisions.may(man), c.tier);
            c.tier = 3;
            Play.log("STORES mine iron {} tier {}", Provisions.may(man), c.tier);
            box = c.bases.get(0).add(8, 6, 8);
            gg.dowcraft.apoc.net.Costs.serve(c.faction);
            Play.log("STORES price {}", gg.dowcraft.apoc.net.Costs.of(java.util.Map.of("dowcraft:requisition", 10), g.id(), g.ebps()));
            for (var r : Sheets.PARTS) if (r.faction().equals(race) && r.kind().equals("trainer")) Play.log("STORES {} {}", r.id(), gg.dowcraft.apoc.net.Costs.of(java.util.Map.of("dowcraft:requisition", 10), r.id(), r.ebps()));
            gg.dowcraft.apoc.net.Costs.done();
        }
        if (t > 0) car.setVelocity(0.05, car.getVelocity().y, t % 40 < 20 ? 0.05 : -0.05);
        List<WarriorEntity> men = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(200), v -> p.getUuid().equals(v.owner()));
        if (t % 1000 == 990) Play.log("STORES t{} men {} pace {} car {} gen fed {} chest {}", t, men.size(), men.isEmpty() ? 0 : Provisions.pace(men.get(0).getUuid()), Provisions.pace(car.getUuid()), Provisions.fed(gen.getUuid(), w.getTime()), w.getBlockEntity(box) instanceof ChestBlockEntity e ? java.util.stream.IntStream.range(0, 4).mapToObj(i -> e.getStack(i).toString()).toList() : "none");
        if (t == 14000) {
            ChestBlockEntity e = chest(w, box);
            e.setStack(0, new ItemStack(Items.BREAD, 20)); e.setStack(1, new ItemStack(Items.COAL, 20)); e.setStack(2, new ItemStack(Items.GOLDEN_APPLE, 5));
            chest(w, DowWorld.surface(w, gen.getBlockX() + (int) gen.footprint() / 2 + 2, gen.getBlockZ())).setStack(0, new ItemStack(Items.REDSTONE, 20));
        }
        if (t == 20) s.getTickManager().startSprint(30000);
        if (t == 24000) s.stop(false);
    }
}
