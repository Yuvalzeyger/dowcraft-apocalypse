package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Match;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import gg.dowcraft.apoc.world.Sizes;
import gg.dowcraft.entity.VehicleEntity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @ModifyVariable(method = "damage", at = @At("HEAD"), argsOnly = true)
    private float apoc$damage(float amount, DamageSource source) {
        return Match.damage((LivingEntity) (Object) this, source, amount);
    }

    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void apoc$truce(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) { if (gg.dowcraft.apoc.world.Keeps.truce((LivingEntity) (Object) this, source)) cir.setReturnValue(false); }

    @Inject(method = "onDeath", at = @At("HEAD"))
    private void apoc$soul(DamageSource source, CallbackInfo ci) { gg.dowcraft.apoc.tech.Stock.died((LivingEntity) (Object) this); gg.dowcraft.apoc.world.Quests.died((LivingEntity) (Object) this, source); gg.dowcraft.apoc.world.Deeds.died((LivingEntity) (Object) this, source); gg.dowcraft.apoc.world.Bodies.fell((LivingEntity) (Object) this); gg.dowcraft.apoc.world.Biomass.died((LivingEntity) (Object) this, source); gg.dowcraft.apoc.world.Feats.died((LivingEntity) (Object) this); gg.dowcraft.apoc.world.Wards.died((LivingEntity) (Object) this); gg.dowcraft.apoc.world.Villages.died((LivingEntity) (Object) this, source); gg.dowcraft.apoc.kit.Arms.killed((LivingEntity) (Object) this, source.getAttacker()); gg.dowcraft.apoc.tech.Gear.fell((LivingEntity) (Object) this); }

    /** Vehicles are as big to hit as UA says they are, not all the same box. */
    @Inject(method = "getBaseDimensions", at = @At("HEAD"), cancellable = true)
    private void apoc$size(EntityPose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if ((Object) this instanceof VehicleEntity v) { EntityDimensions d = Sizes.of(v); if (d != null) cir.setReturnValue(d); }
        if ((Object) this instanceof gg.dowcraft.entity.WarriorEntity w) { EntityDimensions d = Sizes.of(w); if (d != null) cir.setReturnValue(d); }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void apoc$measure(CallbackInfo ci) {
        if ((Object) this instanceof VehicleEntity v && (v.age == 2 || v.age == 40)) v.calculateDimensions();
        if ((Object) this instanceof gg.dowcraft.entity.WarriorEntity w && (w.age == 2 || w.age == 40)) w.calculateDimensions();
    }
}
