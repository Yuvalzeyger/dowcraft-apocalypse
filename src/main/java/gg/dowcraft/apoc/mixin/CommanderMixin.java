package gg.dowcraft.apoc.mixin;

import gg.dowcraft.world.Commander;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The commander view's Reinforce and Leader buttons, at UA's price: the mod's own took a twenty-fifth of it. */
@Mixin(value = Commander.class, remap = false)
public abstract class CommanderMixin {
    @Inject(method = "squadCost", at = @At("HEAD"), cancellable = true)
    private static void apoc$full(ServerPlayerEntity p, Map<String, Integer> dow, CallbackInfoReturnable<Map<String, Integer>> cir) { cir.setReturnValue(dow); }

    @Inject(method = "squads", at = @At("HEAD"), cancellable = true)
    private static void apoc$squads(ServerPlayerEntity p, List<Entity> units, boolean leader, CallbackInfo ci) { gg.dowcraft.apoc.kit.Squads.buttons(p, units, leader); ci.cancel(); }

    /** The first of a squad stands for all of it, so leaders come last. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "state", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerWorld;getEntitiesByType(Lnet/minecraft/util/TypeFilter;Ljava/util/function/Predicate;)Ljava/util/List;", remap = true))
    private static List<gg.dowcraft.entity.WarriorEntity> apoc$men(List<gg.dowcraft.entity.WarriorEntity> l) { l = new java.util.ArrayList<>(l); l.sort(java.util.Comparator.comparing(gg.dowcraft.entity.WarriorEntity::leader)); return l; }
}
