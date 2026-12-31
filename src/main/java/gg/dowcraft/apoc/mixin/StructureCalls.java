package gg.dowcraft.apoc.mixin;

import gg.dowcraft.entity.StructureEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The invisible blocks that make a building solid. */
@Mixin(value = StructureEntity.class, remap = false)
public interface StructureCalls {
    @Invoker("frame") void apoc$frame(ServerWorld w, boolean on);
    @Accessor("framed") void apoc$framed(boolean on);
}
