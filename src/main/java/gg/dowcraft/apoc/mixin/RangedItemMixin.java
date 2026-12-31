package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.DowData;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.item.DowRangedItem;
import gg.dowcraft.item.Items2;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DowRangedItem.class)
public abstract class RangedItemMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void apoc$setUp(net.minecraft.world.World w, net.minecraft.entity.player.PlayerEntity p, net.minecraft.util.Hand h, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.util.TypedActionResult<ItemStack>> cir) {
        if (!(p instanceof net.minecraft.server.network.ServerPlayerEntity s) || gg.dowcraft.apoc.ai.Avatar.is(s)) return;
        ItemStack stack = p.getStackInHand(h);
        DowData.Role r = Items2.role(stack);
        if (r == null || r.ranged() == null || gg.dowcraft.item.Ammo.reloading(p) || gg.dowcraft.item.Ammo.loaded(stack) <= 0 || gg.dowcraft.apoc.kit.Guns.ready(s, r.row(), Items2.upgrade(stack))) return;
        cir.setReturnValue(net.minecraft.util.TypedActionResult.fail(stack));
    }

    @ModifyExpressionValue(method = {"use", "appendTooltip"}, at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Role;shotCooldown()I", remap = false))
    private int apoc$pace(int n, @Local DowData.Role r, @Local ItemStack stack) { return r == null ? n : gg.dowcraft.apoc.kit.Guns.pace(r.row(), Items2.upgrade(stack), n); }

    @ModifyExpressionValue(method = "appendTooltip", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Role;mcShot()F", remap = false))
    private float apoc$shot(float old, @Local(argsOnly = true) ItemStack stack) {
        DowData.Role r = Items2.role(stack);
        float n = r == null ? -1 : Scale.shown(r, Items2.upgrade(stack));
        return n > 0 ? n : old;
    }

    /** UA's own sound of the gun is enough. */
    @com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "use", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;playSound(Lnet/minecraft/entity/player/PlayerEntity;DDDLnet/minecraft/sound/SoundEvent;Lnet/minecraft/sound/SoundCategory;FF)V"))
    private boolean apoc$quiet(net.minecraft.world.World w, net.minecraft.entity.player.PlayerEntity p, double x, double y, double z, net.minecraft.sound.SoundEvent s, net.minecraft.sound.SoundCategory c, float v, float h, @Local(argsOnly = true) net.minecraft.entity.player.PlayerEntity user) { return !gg.dowcraft.apoc.files.Flash.loud(user); }
}
