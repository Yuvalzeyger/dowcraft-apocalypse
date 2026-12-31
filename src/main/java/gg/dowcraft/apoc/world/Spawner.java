package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.Locale;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** /spawn: any soldier, vehicle or building where you look, for free. Creative mode and operators only. */
public final class Spawner {
    private Spawner() {}

    private static int side(String race) { for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) return i; return -1; }

    /** mine: yours to command, on your side. Otherwise it belongs to nobody and fights for its own race. */
    public static String spawn(ServerPlayerEntity p, String what, int count, boolean mine) {
        ServerWorld w = p.getServerWorld();
        String id = what.toLowerCase(Locale.ROOT);
        HitResult h = p.raycast(64, 0, false);
        BlockPos at = h.getType() == HitResult.Type.BLOCK ? ((BlockHitResult) h).getBlockPos().up() : DowWorld.surface(w, p.getBlockX() + 3, p.getBlockZ() + 3);
        java.util.UUID owner = mine ? p.getUuid() : null;
        Sheets.RoleRow role = Sheets.ROLES.stream().filter(r -> r.id().equals(id)).findFirst().orElse(Sheets.ROLES.stream().filter(r -> r.id().contains(id)).findFirst().orElse(null));
        Sheets.VehicleRow car = Sheets.VEHICLES.stream().filter(r -> r.id().equals(id)).findFirst().orElse(Sheets.VEHICLES.stream().filter(r -> r.id().contains(id)).findFirst().orElse(null));
        Sheets.PartRow part = Sheets.PARTS.stream().filter(r -> r.id().equals(id)).findFirst().orElse(Sheets.PARTS.stream().filter(r -> r.id().contains(id)).findFirst().orElse(null));
        // the exact name wins; else soldiers before vehicles before buildings
        boolean exactCar = car != null && car.id().equals(id), exactPart = part != null && part.id().equals(id), exactRole = role != null && role.id().equals(id);
        if (role != null && (exactRole || !exactCar && !exactPart)) {
            int f = side(role.faction()), n = 0;
            for (int i = 0; i < count; i++) {
                WarriorEntity e = DowCraft.WARRIOR.create(w);
                if (e == null) break;
                e.refreshPositionAndAngles(at.getX() + 0.5 + i % 6, at.getY(), at.getZ() + 0.5 + i / 6, p.getYaw(), 0);
                e.setup(f, 0, DowData.localSlot(role), owner);
                if (owner == null) e.setHome(at);
                w.spawnEntity(e);
                n++;
            }
            return "Spawned " + n + " x " + role.id() + (mine ? "" : " (wild)") + ".";
        }
        if (car != null && (exactCar || !exactPart)) {
            int f = side(car.faction()), n = 0;
            for (int i = 0; i < Math.min(count, 12); i++) {
                VehicleEntity v = DowCraft.VEHICLE.create(w);
                if (v == null) break;
                v.refreshPositionAndAngles(at.getX() + 0.5 + (i % 4) * 7, at.getY(), at.getZ() + 0.5 + (i / 4) * 7, p.getYaw(), 0);
                v.setup(car.index(), gg.dowcraft.apoc.files.Twins.paint(f, 0), VehicleEntity.AUTO, owner);
                w.spawnEntity(v);
                n++;
            }
            return "Spawned " + n + " x " + car.id() + (mine ? "" : " (wild)") + ".";
        }
        if (part != null) {
            int f = side(part.faction());
            StructureEntity s = DowWorld.spawnStructure(w, f, 0, part.id(), at, 0, 1, owner, -1);
            return s == null ? "That building could not be set down there." : "Built " + part.id() + (mine ? "" : " (wild)") + ".";
        }
        return "Nothing is called \"" + what + "\". Type /spawn and a few letters: the list shows every soldier, vehicle and building.";
    }
}
