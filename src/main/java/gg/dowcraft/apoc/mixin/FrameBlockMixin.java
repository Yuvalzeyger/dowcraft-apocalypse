package gg.dowcraft.apoc.mixin;

import gg.dowcraft.block.FrameBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.EntityShapeContext;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A building's invisible walls keep people out, but never keep anyone in: if you're already inside one, it's not solid for you. */
@Mixin(FrameBlock.class)
public abstract class FrameBlockMixin {
    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void apoc$letOut(BlockState state, BlockView world, BlockPos pos, ShapeContext context, CallbackInfoReturnable<VoxelShape> cir) {
        if (!(context instanceof EntityShapeContext c) || c.getEntity() == null) return;
        Entity e = c.getEntity();
        Box b = e.getBoundingBox().contract(0.02);
        for (BlockPos p : BlockPos.iterate(BlockPos.ofFloored(b.minX, b.minY, b.minZ), BlockPos.ofFloored(b.maxX, b.maxY, b.maxZ)))
            if (world.getBlockState(p).getBlock() instanceof FrameBlock) { cir.setReturnValue(VoxelShapes.empty()); return; }
    }
}
