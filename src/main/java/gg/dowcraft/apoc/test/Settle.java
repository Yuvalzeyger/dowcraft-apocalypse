package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Enemy commanders found bases: once by numbers, once in front of a player. */
final class Settle {
    private static int who = -1, seen = -1;
    private static BlockPos goal;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        if (t == 0) { p.setInvulnerable(true); p.changeGameMode(net.minecraft.world.GameMode.CREATIVE); p.getAbilities().flying = true; }
        if (t < 900 && goal == null) for (int i = 0; i < 20; i++) Commander.tick(w, st, Match.settings());
        if (t % 100 == 0) Play.log("SETTLE t{} bases {}", t, st.bases.stream().map(b -> b.faction + (b.defeated ? "x" : "") + "@" + b.pos.toShortString() + " built " + b.built).toList());
        if (t > 300 && goal == null) for (int f : Commander.all()) {
            BlockPos g = Commander.settling(f, false);
            if (g != null) { goal = g; who = f; seen = t; p.teleport(w, g.getX() + 40, 130, g.getZ() + 40, 0, 0); Play.log("SETTLE {} goes to {}", f, g); break; }
        }
        if (goal != null && t % 100 == 0) {
            Commander.settling(who, true);
            Box b = new Box(goal.withY(90)).expand(70, 80, 70);
            Play.log("SETTLE site: buildings {} workers {}", w.getEntitiesByClass(StructureEntity.class, b, x -> !x.isWall()).stream().map(x -> x.row().id() + " " + (x.built() ? "done" : (int) (100 * x.getHealth() / x.getMaxHealth()) + "%")).toList(), w.getEntitiesByClass(WorkerEntity.class, b, x -> x.isAlive()).stream().map(x -> x.getBlockPos().toShortString()).toList());
        }
        if (seen > 0 && t == seen + 1500) s.getTickManager().startSprint(8000);
        if (seen > 0 && t == seen + 9000 || seen < 0 && t == 2000) s.stop(false);
    }
}
