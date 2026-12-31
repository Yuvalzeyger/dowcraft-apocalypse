package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.ai.Convoy;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Enemy armies cross a real sea in boats and by air, and drive over land. */
final class Voyage {
    private static BlockPos shore;
    private static double sx, sz;
    private static int[] f;
    private static final java.util.List<VehicleEntity> mine = new java.util.ArrayList<>();

    private static int late;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        if (t > 60 && shore != null && late == 0) {
            int k = 0;
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) if (w.shouldTickEntity(shore.add(x * 16, 0, z * 16))) k++;
            if (t % 100 == 0) Play.log("VOY chunks ready {} of 81, view {}", k, s.getPlayerManager().getViewDistance());
            if (k < 60 && t < 3000) return;
            late = t - 61;
        }
        t -= late;
        if (t == 0) {
            p.setInvulnerable(true);
            
            out:
            for (int r = 100; r < 6000; r += 60) for (int k = 0; k < 32; k++) {
                double x = Math.cos(k * Math.PI / 16) * r, z = Math.sin(k * Math.PI / 16) * r;
                if (Convoy.ocean(w, x, z)) continue;
                for (int d = 0; d < 8; d++) {
                    double ux = Math.cos(d * Math.PI / 4), uz = Math.sin(d * Math.PI / 4);
                    boolean ok = !Convoy.ocean(w, x + ux * 20, z + uz * 20) && !Convoy.ocean(w, x - ux * 40, z - uz * 40);
                    for (int q = 60; q <= 240 && ok; q += 20) ok = Convoy.ocean(w, x + ux * q, z + uz * q);
                    if (ok) { boolean low = true; for (int q = -40; q <= 0; q += 10) { w.getChunk((int) (x + ux * q) >> 4, (int) (z + uz * q) >> 4); BlockPos g = DowWorld.surface(w, (int) (x + ux * q), (int) (z + uz * q)); low &= g.getY() < 76 && w.getFluidState(g.down()).isEmpty(); } if (!low) continue; shore = DowWorld.surface(w, (int) x, (int) z); sx = x + ux * 150; sz = z + uz * 150; break out; }
                }
            }
            Play.log("VOY shore {} sea {} {}", shore, sx, sz);
            if (shore == null) { s.stop(false); return; }
            for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) w.setChunkForced((shore.getX() >> 4) + x, (shore.getZ() >> 4) + z, true);
            p.getAbilities().flying = p.getAbilities().allowFlying = true;
            p.teleport(w, shore.getX() + (sx - shore.getX()) * 0.25, 95, shore.getZ() + (sz - shore.getZ()) * 0.25, 0, 40);
        }
        if (t == 98 && shore != null) p.teleport(w, shore.getX() + (sx - shore.getX()) * 0.25, 95, shore.getZ() + (sz - shore.getZ()) * 0.25, 0, 40);
        if (t == 100) {
            var l = Commander.all(); f = new int[] {l.get(0), l.get(1), l.get(2)};
            if (!Boolean.getBoolean("apoc.quiet")) Play.log("VOY {}", Commander.march(w, f[0], 1, sx, sz, shore, 3));
            if (!Boolean.getBoolean("apoc.quiet")) Play.log("VOY {}", Commander.march(w, f[1], 6, sx + 30, sz, shore, 3));
            if (!Boolean.getBoolean("apoc.quiet")) Play.log("VOY {}", Commander.march(w, f[2], 3, shore.getX() - (sx - shore.getX()) * 0.9, shore.getZ() - (sz - shore.getZ()) * 0.9, shore, 3));
        }
        if (t == 150) {
            int i = 0;
            for (String n : new String[] {"guard_vehicles_chimera", "rhino", "tau_devilfish_troop_carrier", "sm_imperator_titan"}) {
                var row = gg.dowcraft.Sheets.VEHICLES.stream().filter(v -> v.ebps().endsWith("/" + n + ".rgd")).findFirst().orElse(null);
                if (row == null) { Play.log("SEA no {}", n); continue; }
                VehicleEntity v = gg.dowcraft.DowCraft.VEHICLE.create(w);
                BlockPos q = DowWorld.surface(w, shore.getX() + i * 7 - 10, shore.getZ() + i * 7);
                v.setPosition(q.getX(), q.getY(), q.getZ());
                v.setup(row.index(), 0, VehicleEntity.AUTO, p.getUuid());
                w.spawnEntity(v);
                mine.add(v);
                i++;
            }
        }
        if (t == 190 && mine.size() == 4) {
            java.util.List<java.util.List<Census.Rec>> pick = new java.util.ArrayList<>();
            pick.add(java.util.List.of(Census.get(mine.get(1).getUuid())));
            Play.log("SEA board: {} heavy {} titan {}", gg.dowcraft.apoc.kit.Hold.board(p, pick), gg.dowcraft.apoc.world.Heavy.superheavy(mine.get(3).row().ebps()), gg.dowcraft.apoc.world.Heavy.titan(mine.get(3).row().ebps()));
        }
        if (t == 400) for (VehicleEntity v : mine) if (v.isAlive() && !v.isRemoved()) v.order(BlockPos.ofFloored(sx, 63, sz), null);
        if (t > 150 && t % 100 == 0) for (VehicleEntity v : mine) Play.log("SEA {}: {} at {} hp {}/{} wet {} order {} aboard {} gone {}", t, v.row().id(), v.getBlockPos().toShortString(), (int) v.getHealth(), (int) v.getMaxHealth(), v.isTouchingWater(), v.orderPos() == null ? "-" : v.orderPos().toShortString(), gg.dowcraft.apoc.kit.Hold.used(v), v.isRemoved());
        if (t > 90 && t < 130 || t % 100 == 0) Play.log("VOY player {} at {}", t, p.getBlockPos().toShortString());
        if (t > 100 && t % 100 == 0) {
            if (t % 200 == 0) for (var e : w.iterateEntities()) if (e instanceof WarriorEntity x && x.owner() == null && x.objective() != null) Play.log("VOY man {} {} target {} idle {} leg {} speed {} on {} {}", x.getId(), x.getBlockPos().toShortString(), x.getTarget() == null ? "-" : x.getTarget().getName().getString() + " " + (int) x.distanceTo(x.getTarget()), x.getNavigation().isIdle(), x.objective().toShortString(), x.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED), w.getBlockState(x.getBlockPos().down()).getBlock(), gg.dowcraft.apoc.ai.Marcher.why(x.getUuid()));
            for (int x : f) Play.log("VOY {}: {} {}", t, x, Commander.marching(x));
            int boats = 0, full = 0, men = 0; String cars = "";
            for (var e : w.iterateEntities()) {
                if (e instanceof BoatEntity b && b.getCommandTags().contains("apoc_convoy")) { boats++; full += b.getPassengerList().size(); }
                if (e instanceof WarriorEntity) men++;
                if (e instanceof VehicleEntity v && v.getCommandTags().contains("apoc_convoy")) cars += v.row().id() + " y+" + (int) (v.getY() - DowWorld.surface(w, v.getBlockX(), v.getBlockZ()).getY()) + " d" + (int) Math.hypot(v.getX() - shore.getX(), v.getZ() - shore.getZ()) + " aboard " + gg.dowcraft.apoc.kit.Hold.used(v) + "; ";
            }
            Play.log("VOY {}: boats {} with {} | men {} | {}", t, boats, full, men, cars);
        }
        if (t == Integer.getInteger("apoc.long", 1200)) s.stop(false);
    }
}
