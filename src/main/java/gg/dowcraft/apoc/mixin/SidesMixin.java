package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.Sides;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Sides.class, remap = false)
public abstract class SidesMixin {
    /** The mod blocks hits on your own side. The friendly fire option lets them through. */
    @Inject(method = "friendlyFire", at = @At("HEAD"), cancellable = true)
    private static void apoc$friendly(Entity a, Entity b, CallbackInfoReturnable<Boolean> cir) {
        if (Match.server() != null && Match.settings().on(WorldOption.FRIENDLY_FIRE)) cir.setReturnValue(false);
    }
}
