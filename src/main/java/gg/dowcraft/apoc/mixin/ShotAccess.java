package gg.dowcraft.apoc.mixin;

import gg.dowcraft.entity.WarriorEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = WarriorEntity.class, remap = false)
public interface ShotAccess {
    @Accessor("shotCooldown") int apoc$wait();
    @Accessor("shotCooldown") void apoc$wait(int n);
}
