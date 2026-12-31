package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.entity.VehicleEntity;
import net.minecraft.block.Blocks;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Lanes on flat ground: a wood, a hill and a deep pool, and one machine in each lane that has to get through. */
final class Tread {
    private static final java.util.List<VehicleEntity> l = new java.util.ArrayList<>();

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        BlockPos o = p.getBlockPos();
        if (t == 0) {
            p.setInvulnerable(true);
            int y = o.getY(), lane = 0;
            for (String n : new String[] {"sm_imperator_titan", "land_raider", "rhino", "guard_vehicles_chimera", "tau_devilfish_troop_carrier"}) {
                int z0 = o.getZ() + 25 + lane * 22;
                for (int x = 16; x < 24; x++) for (int z = -7; z <= 7; z++) for (int h = 0; h < 6; h++) w.setBlockState(new BlockPos(o.getX() + x, y + h, z0 + z), h < 5 && (x + z) % 3 == 0 ? Blocks.OAK_LOG.getDefaultState() : h > 2 ? Blocks.OAK_LEAVES.getDefaultState() : Blocks.AIR.getDefaultState());
                for (int x = 30; x < 38; x++) for (int z = -8; z <= 8; z++) for (int h = 0; h < Math.min(x - 29, 4); h++) w.setBlockState(new BlockPos(o.getX() + x, y + h, z0 + z), Blocks.STONE.getDefaultState());
                for (int x = 44; x < 62; x++) for (int z = -9; z <= 9; z++) for (int h = -1; h > -4; h--) if (y + h > w.getBottomY()) w.setBlockState(new BlockPos(o.getX() + x, y + h, z0 + z), Blocks.WATER.getDefaultState());
                var row = Sheets.VEHICLES.stream().filter(v -> v.ebps().endsWith("/" + n + ".rgd")).findFirst().orElseThrow();
                VehicleEntity v = DowCraft.VEHICLE.create(w);
                v.setPosition(o.getX() + 4, y, z0);
                v.setup(row.index(), 0, VehicleEntity.AUTO, p.getUuid());
                w.spawnEntity(v);
                l.add(v);
                lane++;
            }
        }
        if (t == 40) for (VehicleEntity v : l) v.order(v.getBlockPos().add(70, 0, 0), null);
        if (t > 40 && t % 60 == 0) for (VehicleEntity v : l) Play.log("TREAD {} {}: x+{} z+{} y{} wet {} idle {} speed {} v {} target {} hp {}/{} dead {} o " + (v.orderPos() == null ? "-" : v.orderPos().toShortString()) + " hc " + v.horizontalCollision + " og " + v.isOnGround() + " yaw " + (int) v.getYaw() + " fwd " + v.forwardSpeed + " in " + w.getBlockState(v.getBlockPos().up(1)).getBlock(), t, v.row().id(), v.getBlockX() - o.getX(), v.getBlockZ() - o.getZ(), v.getBlockY() - o.getY(), v.isTouchingWater(), v.getNavigation().isIdle(), v.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED), String.format("%.3f", v.getVelocity().horizontalLength()), v.getTarget() == null ? "-" : v.getTarget().getName().getString(), (int) v.getHealth(), (int) v.getMaxHealth(), v.isRemoved());
        if (t == Integer.getInteger("apoc.long", 900)) s.stop(false);
    }
}
