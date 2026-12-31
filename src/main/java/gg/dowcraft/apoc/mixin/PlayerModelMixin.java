package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import gg.dowcraft.apoc.client.ApocClient;
import gg.dowcraft.client.DowCraftClient;
import gg.dowcraft.client.ModelRenderers;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;

/** The mod only dresses yourself as your soldier. Your friends and the enemy commanders who walk the land get their UA models too. */
@Mixin(value = ModelRenderers.class, remap = false)
public abstract class PlayerModelMixin {
    @WrapMethod(method = "drawPlayer")
    private static boolean apoc$cast(AbstractClientPlayerEntity p, float t, MatrixStack m, VertexConsumerProvider v, int light, Operation<Boolean> op) {
        if (p == net.minecraft.client.MinecraftClient.getInstance().player) return op.call(p, t, m, v, light);
        int[] c = ApocClient.cast.get(p.getUuid());
        if (c == null) return false;
        int f = DowCraftClient.myFaction, a = DowCraftClient.myArmy, s = DowCraftClient.mySlot, r = DowCraftClient.myRangedUp, b = DowCraftClient.myMeleeUp;
        DowCraftClient.myFaction = c[0]; DowCraftClient.myArmy = c[1]; DowCraftClient.mySlot = c[2]; DowCraftClient.myRangedUp = -1; DowCraftClient.myMeleeUp = -1;
        try { return op.call(p, t, m, v, light); }
        finally { DowCraftClient.myFaction = f; DowCraftClient.myArmy = a; DowCraftClient.mySlot = s; DowCraftClient.myRangedUp = r; DowCraftClient.myMeleeUp = b; }
    }
}
