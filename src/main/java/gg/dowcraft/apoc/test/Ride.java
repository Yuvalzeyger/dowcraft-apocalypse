package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.kit.Delivery;
import gg.dowcraft.apoc.kit.Hold;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** Squads get in a Rhino and out again, Terminators don't fit, and a delivery flies past. */
final class Ride {
    private static VehicleEntity car;

    private static int men(ServerPlayerEntity p) { return (int) Census.all().stream().filter(r -> r.live instanceof WarriorEntity w && p.getUuid().equals(w.owner()) && !w.isRemoved()).count(); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        if (t == 5) {
            for (var v : Sheets.VEHICLES) if (Sheets.FLIGHT.stream().anyMatch(x -> x.kind().equals(v.kind()))) Play.log("BAY {} {} {}", v.id(), v.kind(), Hold.room(v.ebps()));
            p.setInvulnerable(true);
            DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
            int k = 0, i = 0;
            for (var r : Sheets.ROLES) if (r.faction().equals("space_marines") && (r.id().endsWith("tactical_bolter") || r.id().endsWith("scout_marine") || r.id().endsWith(".terminator"))) DowWorld.spawnSquad(p, c, i++, r, DowWorld.surface(w, p.getBlockX() + 8, p.getBlockZ() + 5 * k++));
            int n = Sheets.VEHICLES.stream().filter(v -> v.ebps().endsWith("/rhino.rgd")).findFirst().orElseThrow().index();
            car = DowCraft.VEHICLE.create(w);
            car.setPosition(p.getX() + 22, DowWorld.surface(w, p.getBlockX() + 22, p.getBlockZ()).getY(), p.getZ());
            car.setup(n, 0, VehicleEntity.AUTO, p.getUuid());
            w.spawnEntity(car);
        }
        if (t == 60) {
            List<List<Census.Rec>> l = new ArrayList<>();
            var m = new java.util.TreeMap<Integer, List<Census.Rec>>();
            for (Census.Rec r : Census.all()) if (r.live instanceof WarriorEntity x && p.getUuid().equals(x.owner())) m.computeIfAbsent(r.squad, q -> new ArrayList<>()).add(r);
            Play.log("RIDE {} squads, {} men, car {} room {}: {}", m.size(), men(p), car.row().id(), Hold.room(car), Hold.board(p, new ArrayList<>(m.values())));
        }
        if (t == 400) Play.log("RIDE aboard {} of {}, men outside {}", Hold.used(car), Hold.room(car), men(p));
        if (t == 410) {
            var n = new net.minecraft.nbt.NbtCompound();
            car.writeNbt(n);
            ((Hold.Bay) car).apoc$cargo(1);
            ((Hold.Bay) car).apoc$cargo().setStack(3, new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND, 7));
            car.writeNbt(n);
            VehicleEntity two = DowCraft.VEHICLE.create(w);
            two.readNbt(n);
            Play.log("RIDE cargo read back {} chests {} aboard {}", ((Hold.Bay) two).apoc$cargo().getStack(3), ((Hold.Bay) two).apoc$chests(), Hold.used(two));
            Play.log("RIDE saved with it: {}", n.getList("apoc_bay", 10).size());
            car.kill();
        }
        if (t == 440) {
            Play.log("RIDE after the wreck: {} men, items {}", men(p), w.getEntitiesByClass(net.minecraft.entity.ItemEntity.class, p.getBoundingBox().expand(60), i -> true).stream().map(i -> i.getStack().toString()).toList());
            Play.log("FLY {} s", Delivery.send(0, p.getBlockPos().add(-120, 0, 30), p.getBlockPos().add(120, 0, 30), () -> Play.log("FLY landed"), "a friend", true));
        }
        if (t > 440 && t % 60 == 0) w.getEntitiesByClass(VehicleEntity.class, p.getBoundingBox().expand(200, 200, 200), v -> v.getCommandTags().contains("apoc_delivery")).forEach(v -> Play.log("FLY {} at {} {} {}", v.row().id(), (int) (v.getX() - p.getX()), (int) (v.getY() - p.getY()), (int) (v.getZ() - p.getZ())));
        if (t == 900) { Delivery.send(0, p.getBlockPos().add(-100, 0, 30), p.getBlockPos().add(100, 0, 30), () -> Play.log("FLY wrong"), "a friend", true); }
        if (t == 1000) w.getEntitiesByClass(VehicleEntity.class, p.getBoundingBox().expand(200, 200, 200), v -> v.getCommandTags().contains("apoc_delivery")).forEach(VehicleEntity::kill);
        if (t == 1200) { Play.log("FLY busy {}", Delivery.busy(0)); s.stop(false); }
    }
}
