package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.ai.Avatar;
import java.util.List;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.SleepManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Enemy commanders don't keep you from sleeping through the night. */
@Mixin(SleepManager.class)
public abstract class SleepMixin {
    @ModifyVariable(method = "update", at = @At("HEAD"), argsOnly = true)
    private List<ServerPlayerEntity> apoc$people(List<ServerPlayerEntity> l) { return l.stream().filter(p -> !Avatar.is(p)).toList(); }
}
