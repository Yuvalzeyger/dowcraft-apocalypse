package gg.dowcraft.apoc.client;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;

/** Makes one unit by its id, for the test pictures. */
final class Lineup {
    private Lineup() {}

    static LivingEntity make(ServerWorld w, String id, int up) {
        if (id.startsWith("minecraft:")) return (LivingEntity) net.minecraft.registry.Registries.ENTITY_TYPE.get(net.minecraft.util.Identifier.of(id)).create(w);
        String race = id.substring(0, id.indexOf('.'));
        int f = 0;
        for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) f = i;
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals(id)) {
            WarriorEntity e = DowCraft.WARRIOR.create(w);
            e.setup(f, 0, DowData.localSlot(r), null);
            if (up >= 0) e.setUpgrades(r.upgrades().get(up).melee() ? -1 : up, r.upgrades().get(up).melee() ? up : -1);
            return e;
        }
        for (Sheets.VehicleRow r : Sheets.VEHICLES) if (r.id().equals(id)) {
            VehicleEntity v = DowCraft.VEHICLE.create(w);
            v.setup(r.index(), 0, VehicleEntity.AUTO, null);
            return v;
        }
        return null;
    }
}
