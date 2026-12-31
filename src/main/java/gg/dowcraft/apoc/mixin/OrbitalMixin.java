package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.world.Orbital;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A drop called from the war map lands where you clicked. */
@Mixin(value = Orbital.class, remap = false)
public abstract class OrbitalMixin {
    @WrapOperation(method = "call", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;surface", remap = false))
    private static BlockPos apoc$where(ServerWorld w, int x, int z, Operation<BlockPos> old) {
        return Mapped.target == null ? old.call(w, x, z) : old.call(w, Mapped.target.getX(), Mapped.target.getZ());
    }
}
