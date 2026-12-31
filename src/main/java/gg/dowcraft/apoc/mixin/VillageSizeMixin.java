package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.dowcraft.apoc.world.BigVillages;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.pool.StructurePool;
import net.minecraft.world.gen.structure.JigsawStructure;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(JigsawStructure.class)
public abstract class VillageSizeMixin {
    @Shadow @Final private RegistryEntry<StructurePool> startPool;

    @Unique private boolean apoc$village() { return BigVillages.on && startPool.getKey().map(k -> k.getValue().getPath().startsWith("village/")).orElse(false); }

    @ModifyExpressionValue(method = "getStructurePosition", at = @At(value = "FIELD", target = "Lnet/minecraft/world/gen/structure/JigsawStructure;size:I", opcode = Opcodes.GETFIELD))
    private int apoc$streets(int n) { return apoc$village() ? n + 3 : n; }

    @ModifyExpressionValue(method = "getStructurePosition", at = @At(value = "FIELD", target = "Lnet/minecraft/world/gen/structure/JigsawStructure;maxDistanceFromCenter:I", opcode = Opcodes.GETFIELD))
    private int apoc$reach(int n) { return apoc$village() ? 112 : n; }
}
