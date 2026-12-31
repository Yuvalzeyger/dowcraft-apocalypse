package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.apoc.world.Unstick;
import gg.dowcraft.entity.WarriorEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WarriorEntity.class, remap = false)
public abstract class WarriorMixin {
    /** Armies that fight on the same side leave each other alone. */
    @Inject(method = "isEnemy", at = @At("RETURN"), cancellable = true)
    private void apoc$sides(LivingEntity other, CallbackInfoReturnable<Boolean> cir) {
        if (other instanceof gg.dowcraft.entity.StructureEntity z && gg.dowcraft.apoc.kit.Fortress.asleep(z)) { cir.setReturnValue(false); return; }
        Boolean turned = Teams.turnedFoe((LivingEntity) (Object) this, other);
        if (gg.dowcraft.apoc.world.Stealth.unseen(other.getUuid())) { cir.setReturnValue(false); return; }
        if (turned != null) { cir.setReturnValue(turned); return; }
        int lord = gg.dowcraft.apoc.ai.Avatar.side(other.getUuid());
        if (lord >= 0) { int mine = ((WarriorEntity) (Object) this).faction(); cir.setReturnValue(lord != mine && !gg.dowcraft.apoc.ai.Commander.allied(mine, lord)); return; }
        if (cir.getReturnValue() && Teams.allied((LivingEntity) (Object) this, other)) cir.setReturnValue(false);
        if (!cir.getReturnValue() && other instanceof net.minecraft.entity.passive.IronGolemEntity g && gg.dowcraft.apoc.world.Villages.foe(g, ((WarriorEntity) (Object) this).faction())) cir.setReturnValue(true);
        if (!cir.getReturnValue()) { int ward = gg.dowcraft.apoc.world.Wards.of(other), mine = ((WarriorEntity) (Object) this).faction(); if (ward >= 0 && ward != mine && !Teams.allied(ward, mine) && gg.dowcraft.apoc.world.Wards.on()) cir.setReturnValue(true); }
        // an ambush holds its fire, and nobody sees it before he is close
        if (cir.getReturnValue() && ((LivingEntity) (Object) this).getCommandTags().contains("apoc_lurk")) cir.setReturnValue(false);
        if (cir.getReturnValue() && other.getCommandTags().contains("apoc_lurk") && other.squaredDistanceTo((LivingEntity) (Object) this) > 14 * 14) cir.setReturnValue(false);
        // daemons that belong to nobody fight beside Minecraft's monsters
        if (cir.getReturnValue() && gg.dowcraft.apoc.world.Keeps.wild((LivingEntity) (Object) this) && (gg.dowcraft.apoc.world.Wild.wild(other) || gg.dowcraft.apoc.world.Keeps.wild(other) || other instanceof net.minecraft.entity.mob.PiglinBruteEntity || other instanceof net.minecraft.entity.mob.PiglinEntity || other instanceof net.minecraft.entity.mob.EndermanEntity || other instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity)) cir.setReturnValue(false);
        if (cir.getReturnValue() && other instanceof gg.dowcraft.entity.StructureEntity s && gg.dowcraft.apoc.world.Wild.wild((LivingEntity) (Object) this) && !gg.dowcraft.apoc.world.Wild.prey(s)) cir.setReturnValue(false);
    }

    @Inject(method = "throwGrenade", at = @At("HEAD"), cancellable = true)
    private void apoc$grenade(LivingEntity target, double d, CallbackInfo ci) {
        if (!Match.allowedGrenades(((WarriorEntity) (Object) this).faction())) ci.cancel();
    }

    @Inject(method = "order", at = @At("HEAD"))
    private void apoc$aye(net.minecraft.util.math.BlockPos p, java.util.UUID target, CallbackInfo ci) { if (p != null || target != null) gg.dowcraft.apoc.world.Speech.answer((WarriorEntity) (Object) this, target != null ? "attack" : "move"); }

    @Inject(method = "followMe", at = @At("HEAD"))
    private void apoc$ayeSir(CallbackInfo ci) { gg.dowcraft.apoc.world.Speech.answer((WarriorEntity) (Object) this, "move"); }
}
