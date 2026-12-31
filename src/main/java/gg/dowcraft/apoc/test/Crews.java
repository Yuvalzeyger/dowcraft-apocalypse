package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.kit.Builders;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Crew;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The worker screen and the builder leaders. */
final class Crews {
    private static StructureEntity frame, hurt;
    private static VehicleEntity rhino;
    private static WarriorEntity tech;
    private static long began;
    private static final List<Long> took = new ArrayList<>();
    private static void log(String s, Object... o) { Play.log("CREW " + s, o); }

    private static String can(ServerPlayerEntity p) { List<String> l = new ArrayList<>(); for (int i = 1; i <= 4; i++) if (Crew.can(p.getUuid(), DowWorld.playerFaction(p), i)) l.add(Crew.JOBS[i]); return String.join(", ", l); }
    private static Sheets.PartRow part(String id) { return Sheets.PARTS.stream().filter(x -> x.id().equals(id)).findFirst().orElse(null); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            c.bankReq = c.bankPow = 9000;
            for (Sheets.RoleRow r : Sheets.ROLES) if (Builders.leader(r.ebps()) > 0) log("leader {} {} a second builds {} tier {}: {}", r.id(), UaUnits.repairs(r.ebps()), UaUnits.builds(r.ebps()), r.tier(), Builders.words(r.ebps()));
            log("remote in pocket {}", p.getInventory().contains(x -> x.isOf(Crew.REMOTE)));
            log("can at step 0: {}", can(p));
            log("iron: {}", Crew.move(p, c.faction, 3, true));
            Tech.know(p.getUuid(), race + "/" + Extra.WORK + 1); log("can at step 1: {}", can(p));
            Tech.know(p.getUuid(), race + "/" + Extra.WORK + 2); log("can at step 2: {}", can(p));
            for (int i = 0; i < 3; i++) { WorkerEntity k = DowCraft.WORKER.create(w); k.refreshPositionAndAngles(h.getX() + 6 + i, h.getY() + 1, h.getZ() + 6, 0, 0); k.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(k); }
            for (int i = 0; i < 5; i++) log("wood +: {}", Crew.move(p, c.faction, 1, true));
            log("jobs {}", w.getEntitiesByType(DowCraft.WORKER, x -> p.getUuid().equals(x.owner())).stream().map(WorkerEntity::gather).toList());
            log("wood -: {}", Crew.move(p, c.faction, 1, false));
            log("wall outside: {}", DowWorld.placeSite(p, part(race + ".dc_wall"), DowWorld.surface(w, h.getX() + 160, h.getZ()), 0));
            for (WorkerEntity k : w.getEntitiesByType(DowCraft.WORKER, x -> true)) k.discard();
        }
        if (t == 60) {
            BlockPos a = DowWorld.surface(w, h.getX() + 160, h.getZ());
            p.teleport(w, a.getX() + 3, a.getY() + 1, a.getZ(), 0, 0); p.setInvulnerable(true);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) w.setChunkForced((a.getX() >> 4) + x, (a.getZ() >> 4) + z, true);
        }
        if (t == 85) { BlockPos a = DowWorld.surface(w, h.getX() + 160, h.getZ()); w.getChunk(a); tech = Fix.put(w, c.faction, "space_marines.techmarine", DowWorld.surface(w, a.getX() + 4, a.getZ() + 4), p.getUuid()); tech.setInvulnerable(true); }
        if (t == 118 || t == 800) { var r = gg.dowcraft.apoc.world.Census.get(tech.getUuid()); log("seen {} tech alive {} removed {} hp {} rec {} kind {} live {} target {} role {}", Builders.seen, tech.isAlive(), tech.getRemovalReason(), tech.getHealth(), r != null, r == null ? null : r.kind, r != null && r.live != null, tech.getTarget(), tech.role() == null ? null : tech.role().row().id()); }
        if (t == 120) {
            BlockPos a = DowWorld.surface(w, h.getX() + 160, h.getZ());
            log("wall outside with him: {}", DowWorld.placeSite(p, part(race + ".dc_wall"), a, 0));
            log("barracks outside with him: {}", DowWorld.placeSite(p, part("space_marines.space_marine_barracks"), a.add(0, 0, 20), 0));
        }
        if (t == 130) {
            for (StructureEntity x : w.getEntitiesByClass(StructureEntity.class, p.getBoundingBox().expand(30), y -> !y.built())) frame = x;
            log("frame {}", frame == null ? null : frame.row().id());
        }
        if (t >= 130 && t <= 700 && t % 100 == 30 && frame != null) log("t{} frame done {} built {}", t, frame.progress(), frame.built());
        if (t == 700) {
            BlockPos a = tech.getBlockPos();
            hurt = DowWorld.spawnStructure(w, c.faction, 0, "space_marines.space_marine_barracks", DowWorld.surface(w, a.getX() + 12, a.getZ()), 0, 1, p.getUuid(), -1);
            if (hurt != null) hurt.setHealth(hurt.getMaxHealth() * 0.5f);
            rhino = DowCraft.VEHICLE.create(w);
            for (Sheets.VehicleRow v : Sheets.VEHICLES) if (v.id().contains("rhino") && v.faction().equals("space_marines")) { rhino.setup(v.index(), 0, VehicleEntity.AUTO, p.getUuid()); break; }
            BlockPos q = DowWorld.surface(w, a.getX() - 4, a.getZ());
            rhino.refreshPositionAndAngles(q.getX(), q.getY(), q.getZ(), 0, 0); w.spawnEntity(rhino);
            rhino.setHealth(rhino.getMaxHealth() * 0.4f);
        }
        if (t > 700 && t <= 1300 && t % 100 == 0) log("t{} rhino {}/{} barracks {}/{}", t, rhino.getHealth(), rhino.getMaxHealth(), hurt == null ? 0 : hurt.getHealth(), hurt == null ? 0 : hurt.getMaxHealth());
        if (t == 1310) {
            p.teleport(w, tech.getX() + 2, tech.getY(), tech.getZ(), 0, 0); p.setSneaking(true); p.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, new net.minecraft.item.ItemStack(Crew.REMOTE));
            rhino.setHealth(rhino.getMaxHealth()); hurt.setHealth(hurt.getMaxHealth());
            log("bless step 2: {} | hands {}", gg.dowcraft.apoc.kit.Bless.use(p, rhino), gg.dowcraft.apoc.kit.Bless.hands(tech.role().row().ebps(), p.getUuid(), c.faction));
            Tech.know(p.getUuid(), race + "/" + Extra.WORK + 3);
            log("bless building step 3: {}", gg.dowcraft.apoc.kit.Bless.use(p, hurt));
            ((gg.dowcraft.apoc.kit.Bless.Reload) rhino).apoc$reload(200);
        }
        if (t == 1330) { log("plain rhino reload after 20 ticks: {} of 200", ((gg.dowcraft.apoc.kit.Bless.Reload) rhino).apoc$reload()); log("by himself: gun x{}", gg.dowcraft.apoc.kit.Bless.gun(rhino.getUuid())); log("second thing: {}", gg.dowcraft.apoc.kit.Bless.use(p, hurt)); ((gg.dowcraft.apoc.kit.Bless.Reload) rhino).apoc$reload(200); }
        if (t == 1350) {
            log("blessed rhino reload after 20 ticks: {} of 200, gun x{}", ((gg.dowcraft.apoc.kit.Bless.Reload) rhino).apoc$reload(), gg.dowcraft.apoc.kit.Bless.gun(rhino.getUuid()));
            Tech.know(p.getUuid(), race + "/" + Extra.WORK + 4);
            log("bless building step 4: {} | hands {}", gg.dowcraft.apoc.kit.Bless.use(p, hurt), gg.dowcraft.apoc.kit.Bless.hands(tech.role().row().ebps(), p.getUuid(), c.faction));
            BlockPos b = hurt.getBlockPos(); tech.refreshPositionAndAngles(b.getX() - 5.5, b.getY(), b.getZ() + 0.5, 0, 0); rhino.refreshPositionAndAngles(b.getX() - 8.5, b.getY(), b.getZ() + 0.5, 0, 0);
            rhino.setHealth(rhino.getMaxHealth() * 0.5f); hurt.setHealth(hurt.getMaxHealth() * 0.5f);
        }
        if (t == 1380) log("step 4: gun x{} building x{} at its place x{} | both mended at once: rhino {} barracks {}", gg.dowcraft.apoc.kit.Bless.gun(rhino.getUuid()), gg.dowcraft.apoc.kit.Bless.work(hurt.getUuid()), gg.dowcraft.apoc.kit.Bless.workAt(hurt.getBlockPos()), rhino.getHealth() > rhino.getMaxHealth() * 0.5f + 0.5f, hurt.getHealth() > hurt.getMaxHealth() * 0.5f + 0.5f);
        if (t == 1381) { log("take off: {}", gg.dowcraft.apoc.kit.Bless.use(p, hurt)); log("again: {}", gg.dowcraft.apoc.kit.Bless.use(p, hurt)); log("take off rhino: {}", gg.dowcraft.apoc.kit.Bless.use(p, rhino)); }
        if (t == 1405) { log("not blessed again by himself: gun x{}", gg.dowcraft.apoc.kit.Bless.gun(rhino.getUuid())); log("by hand: {}", gg.dowcraft.apoc.kit.Bless.use(p, rhino)); tech.kill(); }
        if (t == 1430) { log("after his death: gun x{} building x{}", gg.dowcraft.apoc.kit.Bless.gun(rhino.getUuid()), gg.dowcraft.apoc.kit.Bless.work(hurt.getUuid())); log("END"); s.stop(false); }
    }
}
