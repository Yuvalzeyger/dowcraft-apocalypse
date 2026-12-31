package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Avatar;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Commanders who walk: do they come, work, wall in and shoot? */
final class Lords {
    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Base b = st.bases.get(0);
        if (t == 0) p.setInvulnerable(true);
        if (t < 700 && t % 2 == 0) for (int i = 0; i < 6; i++) gg.dowcraft.apoc.ai.Commander.tick(w, gg.dowcraft.world.DowWorld.state(s), gg.dowcraft.apoc.world.Match.settings());
        if (t == 20) p.teleport(w, b.pos.getX() + 70, 140, b.pos.getZ() + 70, 0, 0);
        if (t == 200) for (var q : w.getPlayers()) if (Avatar.is(q)) q.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.COBBLESTONE, 64));
        if (t == 201) for (var q : w.getPlayers()) if (Avatar.is(q)) for (int i = 0; i < 6; i++) q.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.COBBLESTONE, 64));
        if (t % 300 == 0) {
            Avatar.report().forEach(l -> Play.log("LORD t{} {}", t, l));
            int n = 0;
            if (w.isChunkLoaded(b.pos)) for (BlockPos q : BlockPos.iterate(b.pos.add(-25, -6, -25), b.pos.add(25, 9, 25))) if (w.getBlockState(q).isOf(Blocks.COBBLESTONE)) n++;
            Play.log("LORD t{} base {} cobble {} load {} ms, me {}", t, b.pos.toShortString(), n, String.format("%.1f", s.getAverageTickTime()), (int) p.getHealth());
        }
        int end = Integer.getInteger("apoc.until", 7000);
        if (t == end - 1200) { p.setInvulnerable(false); for (var q : w.getPlayers()) if (Avatar.is(q)) { p.teleport(w, q.getX() + 9, q.getY() + 1, q.getZ(), 0, 0); break; } }
        if (t == end - 500) for (var q : java.util.List.copyOf(w.getPlayers())) if (Avatar.is(q)) { for (int i = 0; i < 400 && q.isAlive(); i++) { q.timeUntilRegen = 0; q.damage(w.getDamageSources().playerAttack(p), 50); } Play.log("LORD killed {} alive {}", q.getName().getString(), q.isAlive()); }
        if (t == end) s.stop(false);
    }
}
