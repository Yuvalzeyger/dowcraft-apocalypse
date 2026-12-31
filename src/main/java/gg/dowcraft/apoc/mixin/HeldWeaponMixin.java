package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.DowData;
import gg.dowcraft.apoc.client.HeldLook;
import gg.dowcraft.client.DowModels;
import gg.dowcraft.client.ModelRenderers;
import gg.dowcraft.dow.DowTex;
import gg.dowcraft.item.Items2;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The weapon in your hand is the one on UA's own model of that soldier. */
@Mixin(value = ModelRenderers.class, remap = false)
public abstract class HeldWeaponMixin {
    @ModifyExpressionValue(method = "drawWeapon", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Role;rangedMesh(I)Ljava/lang/String;"))
    private static String apoc$gun(String old, @Local(argsOnly = true) ItemStack s, @Local(argsOnly = true) net.minecraft.client.render.model.json.ModelTransformationMode mode) { return apoc$none(HeldLook.of(Items2.role(s), Items2.upgrade(s), false, old), mode); }

    @ModifyExpressionValue(method = "drawWeapon", at = @At(value = "INVOKE", target = "Lgg/dowcraft/DowData$Role;meleeMesh(I)Ljava/lang/String;"))
    private static String apoc$blade(String old, @Local(argsOnly = true) ItemStack s, @Local(argsOnly = true) net.minecraft.client.render.model.json.ModelTransformationMode mode) { return apoc$none(HeldLook.of(Items2.role(s), Items2.upgrade(s), true, old), mode); }

    /** A weapon whose piece UA's model does not show was drawn as the soldier's portrait. A plain weapon picture says what it is. */
    @ModifyExpressionValue(method = "drawWeapon", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Identifier;of(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/util/Identifier;", ordinal = 1, remap = true))
    private static net.minecraft.util.Identifier apoc$plain(net.minecraft.util.Identifier portrait, @Local(argsOnly = true) boolean ranged) { return net.minecraft.util.Identifier.of("dowcraft", "textures/gen/" + (ranged ? "ranged" : "melee") + ".png"); }

    /** Claws, teeth and warp fire are part of the body: nothing to hold. Only the hotbar shows a picture. */
    @org.spongepowered.asm.mixin.Unique
    private static String apoc$none(String mesh, net.minecraft.client.render.model.json.ModelTransformationMode mode) { return (mesh == null || mesh.length() < 2) && mode != net.minecraft.client.render.model.json.ModelTransformationMode.GUI ? "none" : mesh; }

    @WrapOperation(method = "drawWeapon", at = @At(value = "INVOKE", target = "Lgg/dowcraft/client/DowModels;drawWeapon(Ljava/lang/String;Ljava/lang/String;Lgg/dowcraft/dow/DowTex$Paint;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IIF)Z", remap = true))
    private static boolean apoc$pieces(String model, String mesh, DowTex.Paint paint, MatrixStack m, VertexConsumerProvider v, int light, int over, float size, Operation<Boolean> op) {
        if (mesh != null && mesh.equals("none")) return true;
        if (mesh != null && mesh.contains("|")) { model = mesh.substring(0, mesh.indexOf('|')); mesh = mesh.substring(mesh.indexOf('|') + 1); }
        if (mesh == null || !mesh.contains("+")) return op.call(model, mesh, paint, m, v, light, over, size);
        String[] l = mesh.split("\\+");
        HeldLook.layout = null;
        HeldLook.follow = false;
        if (!op.call(model, l[0], paint, m, v, light, over, size)) return false;
        HeldLook.follow = true;
        try { for (int i = 1; i < l.length; i++) op.call(model, l[i], paint, m, v, light, over, size); } finally { HeldLook.follow = false; }
        return true;
    }
}
