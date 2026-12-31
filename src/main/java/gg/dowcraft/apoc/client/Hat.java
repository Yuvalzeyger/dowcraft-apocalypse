package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.mixin.ModelCalls;
import gg.dowcraft.client.DowModels;
import gg.dowcraft.dow.DowTex;
import gg.dowcraft.dow.Whm;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.VillagerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.util.Identifier;

/** An Imperial governor wears a commissar's cap. It is cut from the model in your own Dawn of War folder: the triangles above the brow. */
final class Hat extends FeatureRenderer<VillagerEntity, VillagerResemblingModel<VillagerEntity>> {
    private static final String MODEL = "art/ebps/races/imperial_guard/troops/commissar.whm";
    private static float[] pos, nrm, uv;
    private static String paint;
    private static boolean looked;

    private Hat(FeatureRendererContext<VillagerEntity, VillagerResemblingModel<VillagerEntity>> c) { super(c); }

    @SuppressWarnings("unchecked")
    static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, r, helper, ctx) -> { if (r instanceof VillagerEntityRenderer v) helper.register(new Hat((FeatureRendererContext<VillagerEntity, VillagerResemblingModel<VillagerEntity>>) (Object) v)); });
    }

    private static void cut(Whm m) {
        looked = true;
        Whm.Mesh body = null;
        for (Whm.Mesh x : m.meshes.values()) if (body == null || x.vertexCount() > body.vertexCount()) body = x;
        if (body == null) return;
        float top = 0;
        for (int i = 1; i < body.pos.length; i += 3) top = Math.max(top, body.pos[i]);
        List<Integer> keep = new ArrayList<>();
        for (Whm.Material k : body.mats) for (int i = 0; i + 2 < k.indices.length; i += 3) {
            float lo = 9, hi = 0;
            for (int j = 0; j < 3; j++) { float y = body.pos[k.indices[i + j] * 3 + 1]; lo = Math.min(lo, y); hi = Math.max(hi, y); }
            // the cap is the upper sixth of the man; its peak dips a little lower
            if (lo > top - 0.42f && hi > top - 0.36f) { for (int j = 0; j < 3; j++) keep.add(k.indices[i + j]); paint = k.name; }
        }
        pos = new float[keep.size() * 3];
        nrm = new float[keep.size() * 3];
        uv = new float[keep.size() * 2];
        for (int i = 0; i < keep.size(); i++) {
            int v = keep.get(i);
            for (int j = 0; j < 3; j++) { pos[i * 3 + j] = body.pos[v * 3 + j] - (j == 1 ? top - 0.37f : 0); nrm[i * 3 + j] = body.nrm[v * 3 + j]; }
            for (int j = 0; j < 2; j++) uv[i * 2 + j] = body.uv[v * 2 + j];
        }
    }

    @Override
    public void render(MatrixStack m, VertexConsumerProvider v, int light, VillagerEntity e, float limb, float dist, float delta, float age, float yaw, float pitch) {
        if (e.isInvisible() || e.getCustomName() == null || !e.getCustomName().getString().equals("Imperial Governor")) return;
        try {
            Whm w = DowModels.model(MODEL);
            if (w == null) return;
            if (!looked) cut(w);
            if (pos == null || pos.length == 0) return;
            DowData.Faction f = DowData.faction("guard");
            DowTex.Paint p = f == null ? null : DowModels.paint(f.army(0));
            Map<String, Identifier> t = ModelCalls.textures(MODEL, w, p);
            if (t == null || t.isEmpty()) return;
            VertexConsumer c = v.getBuffer(RenderLayer.getEntityCutoutNoCull(t.getOrDefault(paint, t.values().iterator().next())));
            m.push();
            ((net.minecraft.client.render.entity.model.ModelWithHead) getContextModel()).getHead().rotate(m);
            // from the soldier's metres to a villager's big head: feet up, facing the other way
            m.translate(0, -0.46f, 0.02f);
            m.scale(2.35f, -2.05f, -2.35f);
            var at = m.peek();
            for (int i = 0; i < pos.length / 3; i++) for (int k = 0; k < (i % 3 == 2 ? 2 : 1); k++)
                c.vertex(at, pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]).color(-1).texture(uv[i * 2], uv[i * 2 + 1]).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(at, nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]);
            m.pop();
        } catch (RuntimeException | LinkageError x) { pos = new float[0]; looked = true; }
    }
}
