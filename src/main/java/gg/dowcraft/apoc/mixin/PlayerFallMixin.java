package gg.dowcraft.apoc.mixin;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PlayerEntity.class, priority = 900)
public abstract class PlayerFallMixin {
    @Inject(method = "dropInventory", at = @At("HEAD"))
    private void apoc$fall(CallbackInfo ci) { if ((Object) this instanceof ServerPlayerEntity p) gg.dowcraft.apoc.world.Kept.fall(p); }
}
