package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.entity.WarriorEntity;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** UA gives every soldier one of five heads and sets of trimmings; here it goes by who he is. */
@Mixin(targets = "gg.dowcraft.client.ModelRenderers$Warrior")
public abstract class WarriorLooksMixin {
    @ModifyExpressionValue(method = "render(Lgg/dowcraft/entity/WarriorEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
        at = @At(value = "INVOKE", target = "Ljava/util/List;of(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;", remap = false))
    private List<Object> apoc$face(List<Object> key, @Local(argsOnly = true) WarriorEntity e) {
        UaUnits.face = Math.floorMod(e.getUuid().hashCode(), 5);
        List<Object> l = new ArrayList<>(key);
        l.add(UaUnits.face);
        return l;
    }

    /** Your own hidden soldiers are drawn for you: only the enemy must not see them. */
    @ModifyExpressionValue(method = "render(Lgg/dowcraft/entity/WarriorEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
        at = @At(value = "INVOKE", target = "Lgg/dowcraft/entity/WarriorEntity;isInvisible()Z", remap = true))
    private boolean apoc$mine(boolean hidden, @Local(argsOnly = true) WarriorEntity e) {
        return hidden && e.faction() != gg.dowcraft.client.DowCraftClient.myFaction;
    }

    /** ...and see-through, so you know the enemy does not see them. */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "render(Lgg/dowcraft/entity/WarriorEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("HEAD"), argsOnly = true)
    private net.minecraft.client.render.VertexConsumerProvider apoc$faint(net.minecraft.client.render.VertexConsumerProvider v, WarriorEntity e) {
        gg.dowcraft.apoc.client.Ghosts.faint = e.isInvisible() && e.faction() == gg.dowcraft.client.DowCraftClient.myFaction;
        return gg.dowcraft.apoc.client.Ghosts.faint ? gg.dowcraft.apoc.client.Ghosts.faint(v, 110) : v;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "render(Lgg/dowcraft/entity/WarriorEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V", at = @At("RETURN"))
    private void apoc$solid(WarriorEntity e, float yaw, float tick, net.minecraft.client.util.math.MatrixStack m, net.minecraft.client.render.VertexConsumerProvider v, int light, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { gg.dowcraft.apoc.client.Ghosts.faint = false; }
}
