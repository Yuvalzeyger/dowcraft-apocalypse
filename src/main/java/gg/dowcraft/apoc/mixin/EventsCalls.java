package gg.dowcraft.apoc.mixin;

import gg.dowcraft.world.Events;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets us ask the base mod for one more roaming champion. */
@Mixin(value = Events.class, remap = false)
public interface EventsCalls {
    @Invoker("spawnBoss")
    static boolean spawnBoss(ServerWorld w, ServerPlayerEntity p) { throw new AssertionError(); }
}
