package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.kit.Ascend;
import gg.dowcraft.apoc.kit.Fortress;
import gg.dowcraft.apoc.kit.Garrison;
import gg.dowcraft.apoc.kit.Warp;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Champions turning into greater daemons (race 1), the Monolith that wakes up (race 5), and computer armies in their bunkers (race 0). */
final class Rise {
    private static WarriorEntity man, second;
    private static StructureEntity hq, bunker;
    private static VehicleEntity fort;
    private static int slot;

    private static void log(String s, Object... a) { Play.log("RISE " + s, a); }
    private static Sheets.RoleRow role(String id) { return Sheets.ROLES.stream().filter(r -> r.id().endsWith("." + id)).findFirst().orElse(null); }
    private static WarriorEntity put(ServerWorld w, int f, String id, BlockPos at, java.util.UUID owner) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        e.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        e.setup(f, 0, DowData.localSlot(role(id)), owner);
        if (owner == null) e.setHome(at);
        w.spawnEntity(e);
        return e;
    }
    private static List<List<Census.Rec>> one(net.minecraft.entity.Entity e) { return List.of(new ArrayList<>(List.of(Census.get(e.getUuid())))); }
    private static String who(WarriorEntity m) { return m == null ? "none" : m.baseRole().row().id() + " hp " + Math.round(m.getHealth()) + "/" + Math.round(m.getMaxHealth()) + " wide " + m.getWidth() + " tags " + m.getCommandTags() + " sbp " + (Census.get(m.getUuid()) == null ? "-" : Census.get(m.getUuid()).sbp); }
    private static String me(ServerPlayerEntity p) { return DowWorld.playerRole(p).row().id() + " hp " + Math.round(p.getHealth()) + "/" + Math.round(p.getMaxHealth()) + " tags " + p.getCommandTags(); }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 0) { c.bankReq = 90000; c.bankPow = 90000; c.tier = 5; p.teleport(w, h.getX() + 12, h.getY() + 1, h.getZ() + 12, 0, 0); }
        if (race.equals("chaos")) chaos(w, p, c, h, t); else if (race.equals("necrons")) necrons(w, p, c, h, t); else if (Boolean.getBoolean("apoc.foe")) foe(w, p, h, t); else bunkers(w, p, c, h, t);
        if (t == 1450) s.stop(false);
    }

    private static void chaos(ServerWorld w, ServerPlayerEntity p, DowState.Choice c, BlockPos h, int t) {
        Tech.Item gd = Tech.named("UA_chaos_gd_research");
        BlockPos at = DowWorld.surface(w, h.getX() + 24, h.getZ() + 24);
        if (t == 10) {
            for (Sheets.RoleRow r : Sheets.ROLES) { var x = Ascend.of(r.ebps()); if (x != null) log("rite {} -> {} by {} ({} s, {} m, {}-{})", r.id(), Ascend.target(x, DowData.faction(r.faction()) == null ? 0 : Sheets.FACTIONS.indexOf(Sheets.FACTIONS.stream().filter(f -> f.id().equals(r.faction())).findFirst().get())) == null ? "NOBODY " + x.to() : Ascend.target(x, Sheets.FACTIONS.indexOf(Sheets.FACTIONS.stream().filter(f -> f.id().equals(r.faction())).findFirst().get())).id(), Ascend.research(x) == null ? "NO RESEARCH " + x.research() : Ascend.research(x).name(), x.seconds(), x.radius(), x.low(), x.high()); }
            log("research {} at {} needs {} costs {}/{}", gd.name(), gd.at(), gd.needs(), gd.req(), gd.power());
            man = put(w, c.faction, "chaos_lord_khorne", at, p.getUuid());
            second = put(w, c.faction, "chaos_lord_khorne", at.add(8, 0, 0), p.getUuid());
            put(w, 0, "space_marine_tactical_bolter", at.add(0, 0, 9), null);
        }
        if (t == 30) { log("before {}", who(man)); log("without research: {}", Ascend.order(p, one(man))); Tech.know(p.getUuid(), gd.id()); man.setHealth(man.getMaxHealth() / 2); log("with research: {}", Ascend.order(p, one(man))); log("second: {}", Ascend.order(p, one(second))); }
        if (t == 210) { log("after {}", who(man)); log("second now: {}", Ascend.order(p, one(second))); for (WarriorEntity e : w.getEntitiesByClass(WarriorEntity.class, man.getBoundingBox().expand(40), e -> e.owner() == null)) log("marine at {} hp {}", (int) e.distanceTo(man), e.getHealth()); }
        if (t == 220) { man.damage(w.getDamageSources().genericKill(), 99999); }
        if (t == 230) { log("fallen, research still there: {}", Tech.of(p.getUuid()).contains(gd.id())); Tech.know(p.getUuid(), gd.id()); slot = DowData.localSlot(role("chaos_lord_nurgle")); c.slot = slot; log("me {}", me(p)); log("myself: {}", Ascend.order(p, List.of())); }
        if (t == 420) log("me after {} slot {}", me(p), c.slot);
        if (t == 430) p.kill();
        if (t == 440) { log("me dead: slot back {} research {}", c.slot == slot, Tech.of(p.getUuid()).contains(gd.id())); }
        if (t == 450) { p.networkHandler.player = p.getServer().getPlayerManager().respawnPlayer(p, false, net.minecraft.entity.Entity.RemovalReason.KILLED); }
        // the enemy does the same, if Khorne's champion of army 1 knows how; here his army is the Daemons
        if (t == 460) {
            var r = Ascend.of(role("daemon_lord").ebps());
            int f = Commander.all().stream().filter(x -> Sheets.FACTIONS.get(x).id().equals("daemons")).findFirst().orElse(-1);
            log("daemon army {} research {}", f, Ascend.research(r) == null ? null : Ascend.research(r).id());
            if (f < 0) return;
            Commander.learn(f, Ascend.research(r).id());
            man = put(w, f, "daemon_lord", at, null);
            put(w, c.faction, "chaos_lord_khorne", at.add(12, 0, 0), p.getUuid());
        }
        if (t == 680) { log("enemy after {}", who(man)); if (man != null) man.damage(w.getDamageSources().genericKill(), 99999); }
        if (t == 690) { log("enemy research after death {}", Commander.techs()); w.getServer().stop(false); }
    }

    private static void necrons(ServerWorld w, ServerPlayerEntity p, DowState.Choice c, BlockPos h, int t) {
        if (t == 5) {
            for (Sheets.VehicleRow v : Sheets.VEHICLES) { var l = Warp.of(v.ebps()); if (l != null) log("leap {} {} far {} setup {} again {} need {} harm {}-{} in {}", v.id(), v.kind(), l.far(), l.setup(), l.again(), l.need(), l.low(), l.high(), l.radius()); }
            for (Sheets.RoleRow v : Sheets.ROLES) { var l = Warp.of(v.ebps()); if (l != null && l.summon()) log("summon {} far {}", v.id(), l.far()); }
            hq = (StructureEntity) Census.all().stream().filter(r -> r.kind == Census.Kind.BUILDING && p.getUuid().equals(r.owner) && r.ebp.equals("monolith")).findFirst().orElseThrow().live;
            for (String b : new String[] {"necron_summoning_core", "necron_greater_summoning_core", "necron_summoning_core_big"}) DowWorld.spawnStructure(w, c.faction, c.army, Blueprints.building(b, c.faction).id(), DowWorld.surface(w, h.getX() - 40, h.getZ() + 25 * b.length() - 600), 0, 1, p.getUuid(), -1);
            Sheets.VehicleRow v = Sheets.VEHICLES.stream().filter(x -> Fortress.is(x.ebps())).findFirst().orElseThrow();
            log("row {} kind {} class {} needs {} cost {} trained by {}", v.id(), v.kind(), v.vclass(), v.needs(), v.cost(), hq.row().trains().indexOf(v.id()));
        }
        int i = hq == null ? -1 : hq.row().trains().indexOf(Sheets.VEHICLES.stream().filter(x -> Fortress.is(x.ebps())).findFirst().get().id());
        if (t == 20) { hq.setHealth(hq.getMaxHealth() * 0.3f); log("weak: {}", Fortress.refuse(p, hq, i)); hq.setHealth(hq.getMaxHealth() * 0.7f); gg.dowcraft.apoc.world.Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.SLOW_RESEARCH, 0.05); log("rules {} missing {} built {}", gg.dowcraft.apoc.world.Match.refuse(p, hq.row(), 2, i), missing(p, c, hq.row().trains().get(i)), hq.built()); DowWorld.hqAction(p, hq.getId(), 2, i); log("after bank {} time {} seats {} cost {}", c.bankPow, gg.dowcraft.apoc.world.Match.settings().on(gg.dowcraft.apoc.rules.WorldOption.TRAIN_TIME), Fortress.write(), gg.dowcraft.apoc.net.Costs.of(DowData.vehicleRow(hq.row().trains().get(i)).cost(), "", "")); log("queue {} twice: {}", gg.dowcraft.apoc.world.Training.list(c.faction), Fortress.refuse(p, hq, i)); }
        if (t == 25) for (var e : w.iterateEntities()) if (e instanceof VehicleEntity v) log("vehicle {} at {} owner {}", v.row().id(), v.getBlockPos(), v.owner());
        if (t >= 30 && fort == null && t % 10 == 0) {
            fort = w.getEntitiesByClass(VehicleEntity.class, hq.getBoundingBox().expand(60), Fortress::is).stream().findFirst().orElse(null);
            if (fort != null) log("t{} awake at {} hq {} asleep {} hp {}/{} frame block {} enemy sees hq {} stands {}", t, fort.getBlockPos(), hq.getBlockPos(), Fortress.asleep(hq), fort.getHealth(), fort.getMaxHealth(), w.getBlockState(hq.getBlockPos().add(2, 1, 0)), hq.canHit(), Census.get(hq.getUuid()) != null);
        }
        if (t == 400) { log("third: {}", Fortress.refuse(p, hq, i)); log("hurt asleep {}", hq.damage(w.getDamageSources().generic(), 50)); log("too far {}", Warp.start(fort, h.add(120, 0, 0))); BlockPos to = DowWorld.surface(w, h.getX() + 60, h.getZ() + 30); put(w, 0, "space_marine_tactical_bolter", to.add(7, 0, 0), null); log("jump {}", Warp.start(fort, to)); }
        if (t == 480 || t == 540) log("t{} fortress at {} busy {}", t, fort.getBlockPos(), Warp.busy(fort));
        if (t == 545) log("again {}", Warp.start(fort, h.add(30, 0, 0)));
        if (t == 550) { man = put(w, c.faction, "necron_basic_warrior", DowWorld.surface(w, h.getX() + 5, h.getZ() + 40), p.getUuid()); }
        if (t == 560) { p.setPitch(30); log("warrior at {}: {}", man.getBlockPos(), Warp.order(p, one(man))); }
        if (t == 610) { log("warrior now {} fortress {}", man.getBlockPos(), fort.getBlockPos()); p.teleport(w, fort.getX() + 14, fort.getY(), fort.getZ(), 0, 0); log("open {} from {} blocks", Fortress.open(p, fort), (int) p.distanceTo(hq)); int k = -1; for (int j = 0; j < hq.row().trains().size(); j++) if (hq.row().trains().get(j).endsWith("necron_basic_warrior")) k = j; if (k < 0) { log("NO warrior in {} of {}; necron roles {}", hq.row().trains(), hq.row().id(), gg.dowcraft.Sheets.ROLES.stream().filter(x -> x.faction().equals("necrons")).map(x -> x.id()).toList()); w.getServer().stop(false); return; } DowWorld.hqAction(p, hq.getId(), 2, k); log("training {} k {} trains {} close {}", gg.dowcraft.apoc.world.Training.list(c.faction), k, gg.dowcraft.apoc.world.Match.refuse(p, hq.row(), 2, k) + " " + missing2(p, c, hq.row().trains().get(k)), Fortress.close(p, hq)); }
        if (t == 660 || t == 900) for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && p.getUuid().equals(r.owner)) log("troop {} at {} {}", r.ebp, (int) r.x, (int) r.z);
        if (t == 910) { p.startRiding(fort, true); w.getChunkManager().updatePosition(p); fort.damage(w.getDamageSources().genericKill(), 1e9f); }
        if (t == 1000 || t == 1100) log("fallen {} asleep {} seen {} hit {} hp {}/{} framed block {}", !fort.isAlive(), Fortress.asleep(hq), !hq.isInvisible(), hq.canHit(), hq.getHealth(), hq.getMaxHealth(), w.getBlockState(hq.getBlockPos().add(2, 1, 0)));
        if (t == 1110) { log("rise again: {}", Fortress.refuse(p, hq, i)); w.getServer().stop(false); }
    }

    private static String missing(ServerPlayerEntity p, DowState.Choice c, String id) { var v = DowData.vehicleRow(id); Tech.ask(Tech.of(p.getUuid())); Tech.ask(p); return v + " " + Tech.missing("necrons", v.needs(), Tech.built(p), c.tier) + " bank " + c.bankReq + "/" + c.bankPow; }

    private static String missing2(ServerPlayerEntity p, DowState.Choice c, String id) { var v = DowData.roleRow(id); Tech.ask(Tech.of(p.getUuid())); Tech.ask(p); return v.needs() + " lacks " + Tech.missing("necrons", v.needs(), Tech.built(p), c.tier) + " cost " + v.cost(); }

    private static int inside() { var n = Garrison.write(); return n.getKeys().stream().mapToInt(k -> n.getList(k, 10).size()).sum(); }

    /** An enemy champion does it by himself. */
    /** A Necron enemy whose fortress walks. */
    private static void bones(ServerWorld w, ServerPlayerEntity p, BlockPos h, int t) {
        if (t == 5) { p.setInvulnerable(true); hq = DowWorld.spawnStructure(w, 5, 0, Blueprints.building("monolith", 5).id(), DowWorld.surface(w, h.getX() + 60, h.getZ() + 60), 0, 1, null, -1); }
        if (t == 30) { fort = DowCraft.VEHICLE.create(w); fort.refreshPositionAndAngles(hq.getX() + 30, hq.getY(), hq.getZ(), 0, 0); fort.setup(Sheets.VEHICLES.stream().filter(x -> Fortress.is(x.ebps())).findFirst().get().index(), 0, VehicleEntity.AUTO, null); w.spawnEntity(fort); log("asleep before {}", Fortress.asleep(hq)); }
        if (t == 80) log("asleep {} fort {} hq {}", Fortress.asleep(hq), fort.getBlockPos(), hq.getBlockPos());
        if (t == 90) fort.damage(w.getDamageSources().genericKill(), 1e9f);
        if (t == 260) { log("fallen {} asleep {}", !fort.isAlive(), Fortress.asleep(hq)); w.getServer().stop(false); }
    }

    private static void foe(ServerWorld w, ServerPlayerEntity p, BlockPos h, int t) {
        if (Integer.getInteger("apoc.picked", 0) == 32) { bones(w, p, h, t); return; }
        Tech.Item gd = Tech.named("UA_chaos_gd_research");
        if (t == 5) {
            log("armies {}", gg.dowcraft.apoc.ai.Commander.techs().keySet());
            p.setInvulnerable(true);
            man = put(w, 1, "chaos_lord_khorne", DowWorld.surface(w, h.getX() + 34, h.getZ() + 12), null);
            man.setInvulnerable(true);
        }
        if (t == 150) { log("without research {}", who(man)); gg.dowcraft.apoc.ai.Commander.learn(1, gd.id()); log("has it {}", gg.dowcraft.apoc.ai.Commander.techs().get(1).contains(gd.id())); man.setInvulnerable(true); }
        if (t > 150 && t % 60 == 0 && t < 500) log("t{} {} busy", t, who(man));
        if (t == 500) { man.setInvulnerable(false); man.damage(w.getDamageSources().genericKill(), 99999); }
        if (t == 520) { log("fallen, research still there {}", gg.dowcraft.apoc.ai.Commander.techs().get(1).contains(gd.id())); w.getServer().stop(false); }
    }

    private static void bunkers(ServerWorld w, ServerPlayerEntity p, DowState.Choice c, BlockPos h, int t) {
        BlockPos at = DowWorld.surface(w, h.getX() + 10, h.getZ() + 70);
        if (t == 5) {
            p.setInvulnerable(true);
            bunker = DowWorld.spawnStructure(w, 4, 0, Blueprints.building("guard_infantry", 4).id(), at, 0, 1, null, -1);
            for (int i = 0; i < 24; i++) put(w, 4, "guard_infantry_guardsmen", DowWorld.surface(w, at.getX() + 12 + i % 6 * 2, at.getZ() + 10 + i / 6 * 2), null);
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE); p.teleport(w, h.getX() + 14, h.getY() + 1, h.getZ() + 20, 0, 0);
        }
        if (t == 200) log("quiet: inside {}", inside());
        if (t == 205) { man = put(w, c.faction, "space_marine_tactical_bolter", at.add(-30, 0, 0), p.getUuid()); man.setAiDisabled(true); man.setInvulnerable(true); }
        if (t > 205 && t < 900 && t % 60 == 0) log("t{} bunker {} {} marine {} {} foe near: inside {} men {} outside {}", t, bunker.isAlive(), bunker.getHealth(), man.isAlive(), man.isRemoved() ? "" + man.getRemovalReason() : "" + man.getBlockPos(), inside(), Garrison.men(4, at), w.getEntitiesByClass(WarriorEntity.class, bunker.getBoundingBox().expand(80), e -> e.faction() == 4).size());
        if (t == 900) { second = put(w, c.faction, "space_marine_tactical_bolter", at.add(-14, 0, 0), p.getUuid()); second.setAiDisabled(true); for (WarriorEntity e : w.getEntitiesByClass(WarriorEntity.class, bunker.getBoundingBox().expand(80), e -> e.faction() == 4)) e.discard(); }
        if (t > 900 && t < 1100 && t % 40 == 0) log("bunker shoots: marine {} hp {}", second.isAlive(), second.getHealth());
        if (t == 1100) { man.discard(); second.discard(); }
        if (t > 1100 && t % 200 == 0) log("t{} foe gone: inside {} outside {}", t, inside(), w.getEntitiesByClass(WarriorEntity.class, bunker.getBoundingBox().expand(80), e -> e.faction() == 4).size());
    }
}
