package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Zone;
import gg.dowcraft.entity.WorkerEntity;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Builders gather only inside the control area. */
@Mixin(targets = "gg.dowcraft.entity.WorkerEntity$GatherGoal", remap = false)
public abstract class GatherMixin {
    @Shadow @Final WorkerEntity this$0;
    @Shadow private BlockPos target;

    @Inject(method = "tree", at = @At("HEAD"), cancellable = true)
    private void apoc$inside(BlockPos p, CallbackInfoReturnable<Boolean> cir) {
        if (this$0.getServer() != null && !Zone.has(this$0.getServer(), this$0.owner(), p)) cir.setReturnValue(false);
    }

    @Inject(method = "find", at = @At("RETURN"))
    private void apoc$dig(CallbackInfo ci) {
        if (target != null && this$0.getServer() != null && !Zone.has(this$0.getServer(), this$0.owner(), target)) target = null;
        if (target != null && this$0.getServer() != null && this$0.owner() != null && !gg.dowcraft.apoc.world.Provisions.may(this$0)) target = null;
    }

    /** Chopping and digging go as fast as their tools are good. */
    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = "tick", constant = {@org.spongepowered.asm.mixin.injection.Constant(intValue = 80), @org.spongepowered.asm.mixin.injection.Constant(intValue = 240)})
    private int apoc$tools(int ticks) { return (int) Math.max(10, Math.round(ticks / (gg.dowcraft.apoc.world.Workers.pace(this$0.owner(), this$0.faction()) * gg.dowcraft.apoc.kit.Builders.foreman(this$0, this$0.owner(), this$0.faction()) * gg.dowcraft.apoc.world.Trees.worker(this$0.owner(), this$0.faction(), gg.dowcraft.apoc.world.Trees.Effect.GATHER)))); }

    /** What they bring home depends on what they have learned. */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lgg/dowcraft/world/DowWorld;store(Lnet/minecraft/server/MinecraftServer;Ljava/util/UUID;Lnet/minecraft/item/Item;I)V", remap = true), remap = true)
    private void apoc$bring(net.minecraft.server.MinecraftServer s, java.util.UUID owner, net.minecraft.item.Item item, int n, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> op) {
        gg.dowcraft.apoc.world.Workers.bring(s, this$0, owner, item, n);
    }
}
