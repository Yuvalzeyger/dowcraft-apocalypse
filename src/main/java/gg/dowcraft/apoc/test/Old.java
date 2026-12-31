package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.kit.Skills;
import gg.dowcraft.apoc.world.Bodies;
import gg.dowcraft.apoc.world.Heavy;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;

/** Old-plan tasks of group 5: water classes, skills, bodies, lava, portals. -Dapoc.mode=old -Dapoc.race=0 */
final class Old {
    private static WarriorEntity eater, lord, mine, burning;
    private static float eaterWas;
    private static void log(String s, Object... o) { Play.log("OLD " + s, o); }
    private static int side(String race) { for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) return i; return -1; }
    private static String role(String race, String piece) { return Sheets.ROLES.stream().filter(x -> x.faction().equals(race) && x.id().contains(piece)).findFirst().map(Sheets.RoleRow::id).orElse(null); }
    private static WarriorEntity put(ServerWorld w, String race, String piece, BlockPos at, java.util.UUID owner) { String id = role(race, piece); if (id == null) { log("no role {} {}", race, piece); return null; } WarriorEntity e = Fix.put(w, side(race), id, at, owner); e.setAiDisabled(true); return e; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq, g = DowWorld.surface(w, h.getX() + 40, h.getZ() + 40);
        if (t == 2) {
            p.setInvulnerable(true);
            p.teleport(w, g.getX(), g.getY() + 1, g.getZ() - 6, 0, 0);
            for (String n : new String[] {"rhino", "land_raider", "predator", "chimera", "falcon", "dreadnought", "leman_russ", "devilfish", "razorback"}) Sheets.VEHICLES.stream().filter(v -> v.id().contains(n)).findFirst().ifPresent(v -> log("water {} class {}: {}", v.id(), Heavy.water(v.ebps()), Heavy.words(v.ebps())));
            for (String[] n : new String[][] {{"space_marines", "scout"}, {"space_marines", "terminator"}, {"space_marines", "techmarine"}, {"space_marines", "apothecary"}, {"necrons", "warrior"}, {"tyranids", "hormagaunt"}, {"orks", "nob"}, {"tau", "fire_warrior"}, {"eldar", "guardian"}, {"guard", "guardsmen"}}) { String id = role(n[0], n[1]); if (id != null) log("skills {} {}", id, Skills.of(Sheets.ROLES.stream().filter(x -> x.id().equals(id)).findFirst().get().ebps())); }
        }
        if (t == 40) {
            for (int i = 0; i < 3; i++) { WarriorEntity x = put(w, "guard", "guardsmen", g.add(i * 3, 1, 0), null); if (x != null) x.damage(w.getDamageSources().generic(), 9999); }
            WarriorEntity nw = put(w, "necrons", "basic_warrior", g.add(0, 1, 12), null); if (nw != null) nw.damage(w.getDamageSources().generic(), 9999);
            log("bodies after 4 deaths {}", Bodies.count());
        }
        if (t == 110) {
            eater = put(w, "tyranids", "hormagaunt", g.add(1, 1, 1), null);
            if (eater != null) { eater.setHealth(eater.getMaxHealth() * 0.5f); eaterWas = eater.getHealth(); }
            lord = put(w, "necrons", "necron_lord", g.add(2, 1, 12), null);
            mine = put(w, "space_marines", "tactical", p.getBlockPos().add(2, 0, 0), p.getUuid()); mine.setInvulnerable(true);
            BlockPos pool = g.add(-14, 0, 0);
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) w.setBlockState(pool.add(x, 0, z), Blocks.LAVA.getDefaultState());
            burning = Fix.put(w, side("space_marines"), role("space_marines", "tactical"), pool.up(), p.getUuid()); burning.setInvulnerable(true);
        }
        if (t == 200) {
            log("tyranid ate: health {} -> {} bodies {}", eaterWas, eater == null ? -1 : eater.getHealth(), Bodies.count());
            log("lava: he stood in it; now in lava {} at {} (pool at {})", burning.isInLava(), burning.getBlockPos().toShortString(), g.add(-14, 0, 0).toShortString());
            if (eater != null) eater.discard();
        }
        if (t == 300) {
            gg.dowcraft.apoc.world.Census.refresh();
            ServerWorld nether = s.getWorld(World.NETHER);
            log("portal: before, mine in {} ; nether exists {}", mine.getWorld().getRegistryKey().getValue(), nether != null);
            if (nether != null) p.teleportTo(new TeleportTarget(nether, new Vec3d(0.5, 80, 0.5), Vec3d.ZERO, 0, 0, TeleportTarget.NO_OP));
        }
        if (t == 420) { log("portal: after, me in {} ; my soldiers within 12 blocks of me there {}", p.getWorld().getRegistryKey().getValue(), p.getServerWorld().getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(12), x -> p.getUuid().equals(x.owner()) && x.isAlive()).size()); p.teleportTo(new TeleportTarget(w, Vec3d.ofBottomCenter(g.up()), Vec3d.ZERO, 0, 0, TeleportTarget.NO_OP)); }
        if (t == 900) {
            var lr = gg.dowcraft.apoc.world.Census.get(lord.getUuid());
            log("lord alive {} rec {} ebp {} owner {}", lord.isAlive(), lr != null, lr == null ? null : lr.ebp, lr == null ? null : lr.owner);
            log("necron: bodies {} warriors standing near the Lord {}", Bodies.count(), w.getEntitiesByClass(WarriorEntity.class, lord.getBoundingBox().expand(8), x -> x.isAlive() && x != lord).stream().map(x -> x.role().row().id() + " " + (int) (100 * x.getHealth() / x.getMaxHealth()) + "%").toList());
            log("END"); s.stop(false);
        }
    }
}
