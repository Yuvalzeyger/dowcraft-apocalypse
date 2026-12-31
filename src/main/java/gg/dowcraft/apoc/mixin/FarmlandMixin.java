package gg.dowcraft.apoc.mixin;

import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.FarmlandBlock;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Builders and troops don't trample the fields. */
@Mixin(FarmlandBlock.class)
public abstract class FarmlandMixin {
    @Inject(method = "onLandedUpon", at = @At("HEAD"), cancellable = true)
    private void apoc$careful(World w, BlockState s, BlockPos p, Entity e, float d, CallbackInfo ci) {
        if (e instanceof WorkerEntity || e instanceof WarriorEntity) ci.cancel();
    }
}
