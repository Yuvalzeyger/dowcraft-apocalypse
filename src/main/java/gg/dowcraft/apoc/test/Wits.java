package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.ai.Oracle;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Plays the General's tricks one after another against the test player's base. */
final class Wits {
    private static final String[] TRICKS = System.getProperty("apoc.tricks", "tunnel,ambush,camp,pincer,feint,flank,night").split(",");
    private static int at = -1, since;
    private static BlockPos home;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (home == null) home = c.bases.get(0);
        BlockPos hq = home;
        if (c.bases.isEmpty()) c.bases.add(home);
        if (t == 0) { p.setInvulnerable(true); Match.settings().set(WorldOption.WITS, 3); p.refreshPositionAndAngles(hq.getX() + 6, hq.getY() + 1, hq.getZ() + 6, 0, 0); }
        if (t < 300) { for (int i = 0; i < 25; i++) Commander.tick(w, st, Match.settings()); return; }
        if (t == 300) { Commander.minds(st).forEach(l -> Play.log("WITS {}", l)); Play.log("WITS {}", Oracle.state()); }
        if (TRICKS[0].equals("mine")) { mine(w, st, p, c, t); return; }
        if (at < 0 || t - since > (TRICKS[at].equals("fort") ? 7000 : 2400) || Commander.trial(w, st, c.faction, null).equals("none") && t - since > (TRICKS[at].matches("camp|mines|fort") ? TRICKS[at].equals("fort") ? 6900 : 2300 : 100)) {
            if (at >= 0) Play.log("WITS {} over after {}", TRICKS[at], t - since);
            if (++at >= TRICKS.length) { Commander.minds(st).forEach(l -> Play.log("WITS {}", l)); Play.log("WITS {}", Oracle.state()); s.stop(false); return; }
            since = t;
            Play.log("WITS start {}: {}", TRICKS[at], Commander.trial(w, st, c.faction, TRICKS[at]));
        }
        if ((t - since) % 100 == 60) Play.log("WITS {} t{} {} | mine {} ", TRICKS[at], t - since, Commander.trial(w, st, c.faction, null), w.getEntitiesByClass(WarriorEntity.class, new Box(hq).expand(80), v -> p.getUuid().equals(v.owner())).size());
        if (TRICKS[at].equals("ambush") && t - since == 900) { BlockPos g = Commander.spot(); if (g != null) { p.teleport(w, g.getX() + 60, 100, g.getZ(), 0, 0); p.getAbilities().flying = false; } }
        if (TRICKS[at].equals("ambush") && t - since == 1200) { BlockPos g = Commander.spot(); if (g != null) { BlockPos q = DowWorld.surface(w, g.getX(), g.getZ()); p.teleport(w, q.getX(), q.getY(), q.getZ(), 0, 0); } }
        if (TRICKS[at].equals("camp") && t - since == 1000) { BlockPos g = Commander.camp(c.faction); if (g != null) p.teleport(w, g.getX() + 60, 100, g.getZ(), 0, 0); }
        if (TRICKS[at].equals("camp") && t - since == 1600) { BlockPos g = Commander.camp(c.faction); if (g != null) Play.log("WITS camp at {}: {}", g, w.getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, new Box(g).expand(30), v -> true).stream().map(v -> v.row().id() + " " + v.getBlockPos().toShortString()).toList()); }
        if (TRICKS[at].equals("mines") && t - since > 500 && t - since % 100 < 2300 && (t - since) % 100 == 0) {
            Play.log("WITS plates {}", Commander.plates().size());
            if (t - since >= 700 && !Commander.plates().isEmpty()) { BlockPos q = Commander.plates().iterator().next(); p.refreshPositionAndAngles(q.getX() + 0.5, q.getY(), q.getZ() + 0.5, 0, 0); }
        }
        if (TRICKS[at].equals("fort") && Commander.trialFort != null) {
            BlockPos q = st.points.get(Commander.trialPoint).pos;
            if (t - since == 100) p.refreshPositionAndAngles(q.getX() + 60, 80, q.getZ(), 0, 0);
            if (t - since > 100 && (t - since) % 300 == 0) { int n = 0; for (BlockPos b : BlockPos.iterate(q.add(-18, -4, -18), q.add(18, 24, 18))) if (w.getBlockState(b).isOf(gg.dowcraft.apoc.plan.Houses.stone(st.points.get(Commander.trialPoint).owner).getBlock()) || w.getBlockState(b).isIn(net.minecraft.registry.tag.BlockTags.WALLS)) n++; Play.log("WITS fort {} stone {}", w.getEntitiesByClass(gg.dowcraft.entity.StructureEntity.class, new Box(q).expand(30), v -> true).stream().map(v -> v.row().id() + (v.built() ? "" : " going up " + Math.round(v.progress() * 1000) / 10.0 + "% at " + v.getBlockPos().toShortString() + " men " + w.getEntitiesByClass(gg.dowcraft.entity.WorkerEntity.class, new Box(q).expand(90), k -> k.faction() == v.faction()).stream().map(k -> k.getBlockPos().toShortString() + k.getCommandTags()).toList())).toList(), n); }
        }
        if (t - since == 2300) p.refreshPositionAndAngles(hq.getX() + 6, hq.getY() + 1, hq.getZ() + 6, 0, 0);
    }

    private static java.util.UUID man;

    /** The player's own deep strike: Terminators from the barracks, or what the race has. */
    private static void mine(ServerWorld w, DowState st, ServerPlayerEntity p, DowState.Choice c, int t) {
        String race = gg.dowcraft.Sheets.FACTIONS.get(c.faction).id();
        if (t == 305) Match.settings().set(WorldOption.GLOBAL_REACH, 0);
        if (t == 310) for (var b : gg.dowcraft.Sheets.PARTS) { if (!b.faction().equals(race) || man != null) continue; var g = gg.dowcraft.apoc.kit.Strike.gate(b.ebps()); if (g == null) continue;
            for (var r : gg.dowcraft.Sheets.ROLES) if (r.faction().equals(race) && gg.dowcraft.apoc.kit.Strike.can(g, r.ebps())) {
                DowWorld.spawnStructure(w, c.faction, c.army, b.id(), DowWorld.surface(w, home.getX() - 22, home.getZ()), 0, 1, p.getUuid(), -1);
                DowWorld.spawnSquad(p, c, 0, r, DowWorld.surface(w, home.getX() - 10, home.getZ() + 8));
                for (WarriorEntity v : w.getEntitiesByClass(WarriorEntity.class, new Box(home).expand(60), v -> v.baseRole() != null && v.baseRole().row() == r)) man = v.getUuid();
                Play.log("MINE {} from {} men {}", r.id(), b.id(), man);
                break;
            } }
        if (t == 400 || t == 401) {
            java.util.List<gg.dowcraft.apoc.world.Census.Rec> l = new java.util.ArrayList<>();
            for (var r : gg.dowcraft.apoc.world.Census.all()) if (r.live instanceof WarriorEntity v && w.getEntity(man) instanceof WarriorEntity m && v.squad() == m.squad()) l.add(r);
            Play.log("MINE {} men: {}", l.size(), gg.dowcraft.apoc.kit.Strike.order(p, java.util.List.of(l), home.add(150, 0, 40)));
        }
        if (t % 40 == 0 && t > 400 && w.getEntity(man) instanceof WarriorEntity m) Play.log("MINE t{} at {} hidden {} ai off {}", t, m.getBlockPos().subtract(home).toShortString(), m.isInvisible(), m.isAiDisabled());
        if (t == 800) p.getServer().stop(false);
    }
}
