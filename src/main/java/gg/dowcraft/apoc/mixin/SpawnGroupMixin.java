package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import net.minecraft.entity.SpawnGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rule MOB_COUNT: twice as many of Minecraft's own mobs may be about (monsters, animals, fish). */
@Mixin(SpawnGroup.class)
public abstract class SpawnGroupMixin {
    @Inject(method = "getCapacity", at = @At("RETURN"), cancellable = true)
    private void apoc$more(CallbackInfoReturnable<Integer> cir) {
        if (Match.server() != null && Match.settings().get(WorldOption.MOB_COUNT) > 0) cir.setReturnValue(cir.getReturnValue() * 2);
    }
}
