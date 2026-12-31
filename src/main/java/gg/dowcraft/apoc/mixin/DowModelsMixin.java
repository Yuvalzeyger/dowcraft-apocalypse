package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.client.DowModels;
import gg.dowcraft.dow.Whm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Units that came from UA move the way their own animation files say. */
@Mixin(value = DowModels.class, remap = false)
public abstract class DowModelsMixin {
    @Shadow public static Whm model(String path) { return null; }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "lambda$model$1", at = @At(value = "INVOKE", target = "Lgg/dowcraft/dow/Whm;parse([B)Lgg/dowcraft/dow/Whm;"))
    private static Whm apoc$borrow(Whm m, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) String path) { return UaUnits.ours(path) ? gg.dowcraft.apoc.files.Borrow.complete(path, m) : m; }

    /** In UA a part no animation turns on, but one turns off, is hidden. */
    @Inject(method = "visible", at = @At("HEAD"), cancellable = true)
    private static void apoc$visible(Whm m, Whm.Mesh mesh, java.util.List<Whm.Anim> layers, Whm.Anim base, Whm.Anim clip, float at, CallbackInfoReturnable<Boolean> cir) {
        if (!((gg.dowcraft.apoc.files.Borrow.Holder) (Object) m).apoc$isUa()) return;
        boolean named = false;
        for (Whm.Anim a : layers) {
            float[] v = a.vis.get(mesh.name);
            if (v == null || v.length < 2) continue;
            if (v[v.length - 1] >= 0.5f) { cir.setReturnValue(true); return; }
            named = true;
        }
        if (named && !m.turnedOn().contains(mesh.name)) cir.setReturnValue(false);
    }

    /** Your own hidden soldiers: the same texture on a layer that lets the world show through. */
    @Inject(method = "layer", at = @At("HEAD"), cancellable = true)
    private static void apoc$faint(net.minecraft.util.Identifier id, CallbackInfoReturnable<net.minecraft.client.render.RenderLayer> cir) {
        if (gg.dowcraft.apoc.client.Ghosts.faint) cir.setReturnValue(net.minecraft.client.render.RenderLayer.getEntityTranslucent(id));
    }

    @Inject(method = "clip", at = @At("HEAD"), cancellable = true)
    private static void apoc$clip(DowModels.Look look, String[] names, CallbackInfoReturnable<Whm.Anim> cir) {
        UaUnits.Clips c = UaUnits.lookByVis(look.model(), look.visLayers());
        if (c == null || names.length == 0) return;
        String n = names[0], want = n.startsWith("die") ? c.die() : n.startsWith("melee") ? c.melee() : n.startsWith("fire") ? c.fire() : n.startsWith("idle") ? c.idle() : null;
        apoc$use(look, want, cir);
    }

    @Inject(method = "runClip", at = @At("HEAD"), cancellable = true)
    private static void apoc$run(DowModels.Look look, CallbackInfoReturnable<Whm.Anim> cir) {
        UaUnits.Clips c = UaUnits.lookByVis(look.model(), look.visLayers());
        if (c != null) apoc$use(look, c.run(), cir);
    }

    private static void apoc$use(DowModels.Look look, String want, CallbackInfoReturnable<Whm.Anim> cir) {
        if (want == null) return;
        Whm m = model(look.model());
        if (m == null) return;
        if (m.animNames().contains(want)) cir.setReturnValue(m.anim(want));
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "drawWeapon", at = @At(value = "INVOKE", target = "Lgg/dowcraft/client/DowModels;weaponLayout(Lgg/dowcraft/dow/Whm;Lgg/dowcraft/client/DowModels$Posed;Ljava/lang/String;)Lorg/joml/Matrix4f;"))
    private static org.joml.Matrix4f apoc$together(org.joml.Matrix4f own, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 1) String mesh) {
        if (gg.dowcraft.apoc.client.HeldLook.follow && gg.dowcraft.apoc.client.HeldLook.layout != null) return gg.dowcraft.apoc.client.HeldLook.layout;
        // a glove has no blade to tell its front from its back: the base mod lays claws and fists the wrong way round
        if (own != null && mesh != null && gg.dowcraft.apoc.client.HeldLook.GLOVE.matcher(mesh.toLowerCase(java.util.Locale.ROOT)).find()) own = new org.joml.Matrix4f().rotateY((float) Math.PI).mul(own);
        return gg.dowcraft.apoc.client.HeldLook.layout = own;
    }
}
