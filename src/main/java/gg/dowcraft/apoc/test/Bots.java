package gg.dowcraft.apoc.test;

import gg.dowcraft.world.DowWorld;
import io.github.zoyluo.aibot.entity.AIPlayerEntity;
import io.github.zoyluo.aibot.goal.Goal;
import io.github.zoyluo.aibot.goal.GoalExecutor;
import io.github.zoyluo.aibot.manager.AIPlayerManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Can the AIBot bodies live here: gather, craft, build, and how much do they cost? */
final class Bots {
    private static final List<AIPlayerEntity> all = new ArrayList<>();
    private static int step;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        if (t == 0) p.setInvulnerable(true);
        if (t == 20) for (int i = 0; i < Integer.getInteger("apoc.bots", 1); i++) {
            BlockPos at = DowWorld.surface(w, p.getBlockX() + 12 + i * 6, p.getBlockZ() + 12);
            AIPlayerManager.INSTANCE.spawn(s, "Bot" + i, w, Vec3d.ofBottomCenter(at), 0, 0, GameMode.SURVIVAL).ifPresent(all::add);
        }
        if (t < 40) return;
        for (AIPlayerEntity b : all) if (t % 20 == 0 && !GoalExecutor.INSTANCE.hasActivePlan(b)) {
            Goal[] g = {new Goal.HavePickaxeTier(1), new Goal.HavePickaxeTier(2), new Goal.Stockpile(Items.COBBLESTONE, 64), new Goal.HaveItem(Items.IRON_INGOT, 3), new Goal.Food(4)};
            Play.log("BOT {} last {} next {} -> {}", b.getName().getString(), GoalExecutor.INSTANCE.lastResult(b).map(Object::toString).orElse("-"), g[step % g.length], GoalExecutor.INSTANCE.submit(b, g[step % g.length]));
            step++;
        }
        if (t % 200 == 0) {
            for (AIPlayerEntity b : all) {
                StringBuilder inv = new StringBuilder();
                for (int i = 0; i < b.getInventory().size(); i++) { ItemStack x = b.getInventory().getStack(i); if (!x.isEmpty()) inv.append(x.getCount()).append(' ').append(x.getItem()).append(", "); }
                Play.log("BOT t{} {} at {} hp {} food {} | {} | {}", t, b.getName().getString(), b.getBlockPos().toShortString(), b.getHealth(), b.getHungerManager().getFoodLevel(), GoalExecutor.INSTANCE.describeActiveStep(b), inv);
            }
            Play.log("BOT load {} ms", s.getAverageTickTime());
        }
        if (t == Integer.getInteger("apoc.until", 6000)) s.stop(false);
    }
}
