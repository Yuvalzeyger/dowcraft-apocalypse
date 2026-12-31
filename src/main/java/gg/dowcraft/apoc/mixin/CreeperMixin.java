package gg.dowcraft.apoc.mixin;

import net.minecraft.entity.mob.CreeperEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreeperEntity.class)
public abstract class CreeperMixin {
    @Inject(method = "explode", at = @At("HEAD"))
    private void apoc$blast(CallbackInfo ci) { gg.dowcraft.apoc.world.Creepers.blast((CreeperEntity) (Object) this); }
}
