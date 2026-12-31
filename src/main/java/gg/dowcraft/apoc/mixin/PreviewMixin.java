package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.Sheets;
import gg.dowcraft.client.Preview;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Preview.class, remap = false)
public abstract class PreviewMixin {
    /** The outline is green on a point, where the listening post belongs. */
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lgg/dowcraft/entity/Placement;problem(Lnet/minecraft/world/World;ILnet/minecraft/util/math/BlockPos;)Ljava/lang/String;", remap = true))
    private static String apoc$point(String s, @Local Sheets.PartRow row, @Local net.minecraft.util.math.BlockPos at) {
        return s != null && row != null && row.kind().equals("listening_post") && gg.dowcraft.apoc.world.Zone.flag(MinecraftClient.getInstance().world, at) ? null : s;
    }
}
