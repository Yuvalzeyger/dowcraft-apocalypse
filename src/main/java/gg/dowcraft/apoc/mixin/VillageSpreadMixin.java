package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.dowcraft.apoc.world.BigVillages;
import net.minecraft.world.gen.chunk.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.gen.chunk.placement.StructurePlacement;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** One village in 39 by 39 chunks instead of 34 by 34: a quarter fewer. */
@Mixin(RandomSpreadStructurePlacement.class)
public abstract class VillageSpreadMixin {
    @ModifyExpressionValue(method = {"getStartChunk", "getSpacing"}, at = @At(value = "FIELD", target = "Lnet/minecraft/world/gen/chunk/placement/RandomSpreadStructurePlacement;spacing:I", opcode = Opcodes.GETFIELD))
    private int apoc$apart(int n) { return BigVillages.on && ((PlacementAccess) (StructurePlacement) (Object) this).apoc$salt() == 10387312 ? n + 5 : n; }
}
