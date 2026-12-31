package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Outer;
import gg.dowcraft.apoc.world.Travel;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

/** Lets the armies fight it out at high speed and reports, then visits the Nether and the End. */
final class War {
    private static final int FAST = Integer.getInteger("apoc.fast", 20);
    private static BlockPos second;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld(), n = s.getWorld(World.NETHER), e = s.getWorld(World.END);
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (t == 0) p.setInvulnerable(true);
        if (t < Integer.getInteger("apoc.war", 1200)) for (int i = 0; i < FAST; i++) { Commander.tick(w, st, Match.settings()); }
        if (t % 200 == 99) { var ch = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid()); int[] rt = gg.dowcraft.apoc.world.Income.rate.get(p.getUuid()); Play.log("TACTICS steps {} casts {} joins {} moves {} errors {}", gg.dowcraft.apoc.ai.Tactics.steps, gg.dowcraft.apoc.ai.Tactics.casts, gg.dowcraft.apoc.ai.Tactics.joins, gg.dowcraft.apoc.ai.Tactics.moves, gg.dowcraft.apoc.ai.Tactics.errors);
 Play.log("BANK t={} {}|{} rate {}", t, ch == null ? 0 : ch.bankReq, ch == null ? 0 : ch.bankPow, rt == null ? "-" : rt[0] + "|" + rt[1]); }
        if (t == 640) Commander.minds(st).forEach(l -> Play.log("MIND {}", l));
        if (t == 700) for (var a : Commander.built().entrySet()) Play.log("CAPS {} squads {} vehicles {} income {} {} mods {}", a.getKey(), gg.dowcraft.apoc.world.Match.squadCap(a.getKey(), false), gg.dowcraft.apoc.world.Match.squadCap(a.getKey(), true), gg.dowcraft.apoc.world.Match.incomeMul(a.getKey(), false), gg.dowcraft.apoc.world.Match.incomeMul(a.getKey(), true), a.getValue());
        if (t == 1500 || t == 2900) { java.util.Map<String, Integer> m = new java.util.TreeMap<>(); for (gg.dowcraft.apoc.world.Census.Rec r : gg.dowcraft.apoc.world.Census.all()) if (r.kind == gg.dowcraft.apoc.world.Census.Kind.WORKER && r.owner == null && r.live instanceof gg.dowcraft.entity.WorkerEntity k) m.merge(gg.dowcraft.Sheets.FACTIONS.get(k.faction()).id() + ": " + (k.gather() > 0 ? "gathering" : k.building() ? "building" : gg.dowcraft.apoc.world.Jobs.doing(k).isEmpty() ? "idle" : gg.dowcraft.apoc.world.Jobs.doing(k)), 1, Integer::sum); Play.log("AIWORK {}", m); int torches = 0; for (gg.dowcraft.world.DowState.Base b : gg.dowcraft.world.DowWorld.state(s).bases) for (net.minecraft.util.math.BlockPos q : net.minecraft.util.math.BlockPos.iterate(b.pos.add(-30, -4, -30), b.pos.add(30, 8, 30))) if (s.getOverworld().isChunkLoaded(q) && s.getOverworld().getBlockState(q).isOf(net.minecraft.block.Blocks.TORCH)) torches++; Play.log("AIWORK torches at their bases {}", torches); }
        if (t == 1500) for (int f = 0; f < gg.dowcraft.Sheets.FACTIONS.size(); f++) if (Commander.purse(f) != null) Play.log("TRADE {} mood {} | {} | bread x{} tnt x{}", gg.dowcraft.Sheets.FACTIONS.get(f).id(), Commander.mood(f), gg.dowcraft.apoc.world.Trade.wants(f), gg.dowcraft.apoc.world.Trade.wish(f, net.minecraft.item.Items.BREAD), gg.dowcraft.apoc.world.Trade.wish(f, net.minecraft.item.Items.TNT));
        if (t % 100 == 99) Play.log("LOAD t={} {} ms a tick, {} armies, {} entities", t, String.format("%.1f", s.getAverageTickTime()), Commander.all().size(), Play.count());
        if (t % 200 == 100 && t < 1300) { Commander.report(st).forEach(l -> Play.log("t={}m {}", t * FAST / 60, l)); Play.log("units {} mine {} points mine {}", Play.count(), c.bases, st.points.stream().filter(q -> q.owner == c.faction).count()); }
        if (t == 1210) {
            second = c.hq.add(400, 0, 0);
            w.getChunk(second);
            second = DowWorld.surface(w, second.getX(), second.getZ());
            DowWorld.spawnStructure(w, c.faction, c.army, "space_marines.space_marine_hq", second, 0, 1, p.getUuid(), -1);
            c.bases.add(second);
            p.refreshPositionAndAngles(c.hq.getX() + 12, c.hq.getY(), c.hq.getZ(), 0, 0);
            for (WarriorEntity v : w.getEntitiesByClass(WarriorEntity.class, new Box(p.getBlockPos()).expand(150), v -> v.owner() == null)) v.discard();
        }
        if (t == 1230) Play.log("travel from {}: {} now at {}", c.hq, Travel.go(p, second), p.getBlockPos());
        if (t == 1240 && n != null) { p.teleport(n, p.getX() / 8, 80, p.getZ() / 8, 0, 0); Play.log("in the Nether at {}", p.getBlockPos()); }
        if (t > 1240 && t < 2600 && t % 200 == 0 && p.getWorld() == n) { if (t % 400 == 0) Play.log("chunks near {} surface {}", java.util.stream.IntStream.range(-6, 7).filter(i -> n.isChunkLoaded((p.getBlockX() >> 4) + i, p.getBlockZ() >> 4)).count(), DowWorld.surface(n, p.getBlockX() + 20, p.getBlockZ())); if (true) Play.log("nether points {} built {} daemons {} at {}", Outer.points().size(), Outer.points().stream().filter(q -> q.pos.getY() > -9000).count(), n.getEntitiesByClass(WarriorEntity.class, new Box(p.getBlockPos()).expand(100), v -> true).size(), p.getBlockPos()); }
        if (t == 1700 && Outer.nether(0) | Outer.nether(1) | Outer.nether(2)) for (int i = 0; i < 3; i++) if (Outer.nether(i)) { BlockPos q = Outer.posOf(st, i); Play.log("citadel planned at {}", q); p.teleport(n, q.getX() + 60, 80, q.getZ(), 0, 0); n.getChunkManager().updatePosition(p); }
        if (t == 2580) for (int i = 0; i < st.bases.size(); i++) if (Outer.nether(i)) { BlockPos q = Outer.posOf(st, i); Play.log("citadel {} buildings {} troops {}", q, n.getEntitiesByClass(StructureEntity.class, new Box(q).expand(60), x -> true).size(), n.getEntitiesByClass(WarriorEntity.class, new Box(q).expand(60), x -> true).size());
            for (StructureEntity x : n.getEntitiesByClass(StructureEntity.class, new Box(q).expand(60), x -> x.part().equals("hq"))) x.damage(n.getDamageSources().genericKill(), 1e9f);
            Play.log("citadel destroyed: chaos defeated {}", st.bases.get(i).defeated); }
        if (t == 2600 && e != null) { p.teleport(e, 1200, 90, 0, 0, 0); }
        if (t > 2600 && t % 100 == 0) { Play.log("end points {}", Outer.points().stream().filter(q -> q.pos.getY() > -9000).count()); p.refreshPositionAndAngles(p.getX() + 60, 90, p.getZ(), 0, 0); if (p.getWorld() == e) e.getChunkManager().updatePosition(p); }
        if (t == 3000) { Commander.report(st).forEach(l -> Play.log("end {}", l)); Play.log("save {} chars", Commander.write().toString().length() + Outer.write().toString().length()); s.stop(false); }
    }
}
