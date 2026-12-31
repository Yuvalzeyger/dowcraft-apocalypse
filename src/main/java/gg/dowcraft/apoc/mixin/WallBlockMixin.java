package gg.dowcraft.apoc.mixin;

import gg.dowcraft.block.WallBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Base blocks come in the colours of twelve races, not nine, and every race can be there twice. */
@Mixin(value = WallBlock.class, remap = false)
public abstract class WallBlockMixin {
    @ModifyConstant(method = "<clinit>", constant = @Constant(intValue = 8))
    private static int apoc$races(int n) { return 23; }
}
