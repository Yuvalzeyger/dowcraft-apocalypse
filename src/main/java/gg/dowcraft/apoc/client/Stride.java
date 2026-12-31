package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.mixin.ModelCalls;
import gg.dowcraft.apoc.world.Sizes;
import gg.dowcraft.client.DowModels;
import gg.dowcraft.dow.Whm;
import gg.dowcraft.entity.VehicleEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** Walkers put their feet down: the walk runs with the ground they cover, not with the clock. So a titan takes few, slow, enormous steps. */
public final class Stride {
    private static final Map<String, Float> length = new HashMap<>();
    private record Walk(double x, double z, double gone, long seen) {}
    private static final Map<Integer, Walk> walks = new HashMap<>();

    private Stride() {}

    /** Blocks covered by one round of this clip, 0 for things without feet. Twice the reach of a foot, front to back. */
    private static float length(String model, Whm m, Whm.Anim a) {
        return length.computeIfAbsent(model + "|" + a.name, k -> {
            float most = 0;
            for (int b = 0; b < m.bones.size(); b++) {
                String n = m.bones.get(b).name.toLowerCase(java.util.Locale.ROOT);
                if (!n.matches(".*(foot|toe|heel|ankle).*")) continue;
                float lo = 1e9f, hi = -1e9f;
                for (int i = 0; i < 24; i++) { Matrix4f[] p = ModelCalls.pose(m, a, i / 24f); lo = Math.min(lo, p[b].m32()); hi = Math.max(hi, p[b].m32()); }
                most = Math.max(most, hi - lo);
            }
            float l = most < 0.15f ? 0 : most * 2 * DowModels.SCALE * Sizes.DRAW;
            if (l > 0) Apocalypse.LOG.info("{} covers {} blocks in a walk of {} s", model, l, a.duration);
            return l;
        });
    }

    // ---- giant steps

    /** UA's titans shuffle: their feet move three blocks under a body of fifty. Here the legs swing as far as something that tall would. */
    private static final Map<String, Whm.Anim> giant = new HashMap<>();

    public static Whm.Anim clip(VehicleEntity v, DowModels.Look look, Whm.Anim a) {
        try {
            if (a == null || v.row() == null || !gg.dowcraft.apoc.world.Heavy.superheavy(v.row().ebps()) || a != DowModels.runClip(look)) return a;
            Whm m = DowModels.model(look.model());
            return m == null ? a : giant.computeIfAbsent(look.model() + "|" + a.name, k -> {
                float reach = length(look.model(), m, a) / 2, want = v.getHeight() * 0.2f;
                if (reach <= 0 || want <= reach * 1.15f) return a;
                Whm.Anim b = swing(m, a, Math.min(3.2f, want / reach));
                Apocalypse.LOG.info("{}: steps of {} blocks instead of {}", look.model(), length(look.model(), m, b) / 2, reach);
                return b;
            });
        } catch (RuntimeException e) { return a; }
    }

    private static Whm.Anim swing(Whm m, Whm.Anim a, float times) {
        int n = m.bones.size(), S = 24;
        boolean[] foot = new boolean[n], leg = new boolean[n];
        int[] under = new int[n];
        for (int i = n - 1; i >= 0; i--) {
            foot[i] = m.bones.get(i).name.toLowerCase(java.util.Locale.ROOT).matches(".*(foot|toe|heel).*");
        }
        // a leg starts where the way up from a foot reaches a bone that carries feet on both sides
        java.util.List<java.util.Set<Integer>> ups = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) if (foot[i]) { java.util.Set<Integer> l = new java.util.LinkedHashSet<>(); for (int b = i; b >= 0; b = m.bones.get(b).parent) l.add(b); ups.add(l); }
        Matrix4f[] rest = ModelCalls.pose(m, a, 0);
        for (int b = 0; b < n; b++) {
            boolean left = false, right = false;
            int k = 0;
            for (int i = 0; i < n; i++) if (foot[i]) { if (ups.get(k++).contains(b)) { if (rest[i].m30() < 0) left = true; else right = true; } }
            under[b] = left && right ? 2 : left || right ? 1 : 0;
        }
        for (int b = 0; b < n; b++) { if (under[b] == 1) leg[b] = true; else if (under[b] == 0) for (int q = m.bones.get(b).parent; q >= 0; q = m.bones.get(q).parent) if (under[q] == 1) { leg[b] = true; break; } }
        Whm.Anim out = new Whm.Anim();
        out.name = a.name + "_giant";
        out.duration = a.duration;
        out.vis = a.vis;
        out.bones = new HashMap<>(a.bones);
        for (int b = 0; b < n; b++) {
            Whm.Track t = a.bones.get(m.bones.get(b).name);
            if (!leg[b] || t == null) continue;
            Whm.Track u = new Whm.Track();
            u.posKeys = t.posKeys.clone();
            u.rotKeys = t.rotKeys.clone();
            int p = u.posKeys.length / 4, r = u.rotKeys.length / 5;
            if (p > 1) for (int c = 1; c < 4; c++) { float mid = 0; for (int i = 0; i < p; i++) mid += u.posKeys[i * 4 + c] / p; for (int i = 0; i < p; i++) u.posKeys[i * 4 + c] = mid + (u.posKeys[i * 4 + c] - mid) * times; }
            if (r > 1) {
                org.joml.Quaternionf[] q = new org.joml.Quaternionf[r];
                org.joml.Vector4f sum = new org.joml.Vector4f();
                for (int i = 0; i < r; i++) {
                    q[i] = new org.joml.Quaternionf(u.rotKeys[i * 5 + 1], u.rotKeys[i * 5 + 2], u.rotKeys[i * 5 + 3], u.rotKeys[i * 5 + 4]);
                    float d = i == 0 ? 1 : q[0].x * q[i].x + q[0].y * q[i].y + q[0].z * q[i].z + q[0].w * q[i].w;
                    if (d < 0) q[i].set(-q[i].x, -q[i].y, -q[i].z, -q[i].w);
                    sum.add(q[i].x, q[i].y, q[i].z, q[i].w);
                }
                org.joml.Quaternionf mid = new org.joml.Quaternionf(sum.x, sum.y, sum.z, sum.w).normalize(), back = new org.joml.Quaternionf(mid).conjugate();
                for (int i = 0; i < r; i++) {
                    org.joml.AxisAngle4f d = new org.joml.AxisAngle4f(new org.joml.Quaternionf(back).mul(q[i]).normalize());
                    float turn = d.angle > (float) Math.PI ? d.angle - 2 * (float) Math.PI : d.angle;
                    org.joml.Quaternionf x = new org.joml.Quaternionf(mid).mul(new org.joml.Quaternionf().rotationAxis(turn * times, d.x, d.y, d.z)).normalize();
                    u.rotKeys[i * 5 + 1] = x.x; u.rotKeys[i * 5 + 2] = x.y; u.rotKeys[i * 5 + 3] = x.z; u.rotKeys[i * 5 + 4] = x.w;
                }
            }
            out.bones.put(m.bones.get(b).name, u);
        }
        // the foot that stands stays on the ground: the whole body rides up and down instead
        int root = -1;
        for (int b = 0; b < n && root < 0; b++) if (under[b] == 2) root = b;
        if (root < 0) return out;
        float floor = 1e9f;
        float[] low = new float[S + 1];
        for (int i = 0; i <= S; i++) {
            Matrix4f[] was = ModelCalls.pose(m, a, Math.min(0.9999f, i / (float) S)), now = ModelCalls.pose(m, out, Math.min(0.9999f, i / (float) S));
            low[i] = 1e9f;
            for (int b = 0; b < n; b++) if (foot[b]) { floor = Math.min(floor, was[b].m31()); low[i] = Math.min(low[i], now[b].m31()); }
        }
        Whm.Track old = out.bones.get(m.bones.get(root).name), t = new Whm.Track();
        t.rotKeys = old == null ? new float[0] : old.rotKeys;
        t.posKeys = new float[(S + 1) * 4];
        Whm.Bone bone = m.bones.get(root);
        // up, in the space of the bone this one hangs from
        org.joml.Matrix4f par = bone.parent < 0 ? new org.joml.Matrix4f() : new org.joml.Matrix4f(rest[bone.parent]).invert();
        org.joml.Vector3f up = par.transformDirection(new org.joml.Vector3f(0, 1, 0));
        for (int i = 0; i <= S; i++) {
            float at = Math.min(0.9999f, i / (float) S);
            Matrix4f world = ModelCalls.pose(m, a, at)[root];
            org.joml.Vector3f p = new org.joml.Matrix4f(par).transformPosition(new org.joml.Vector3f(world.m30(), world.m31() + floor - low[i], world.m32()));
            t.posKeys[i * 4] = i / (float) S; t.posKeys[i * 4 + 1] = p.x; t.posKeys[i * 4 + 2] = p.y; t.posKeys[i * 4 + 3] = p.z;
        }
        out.bones.put(bone.name, t);
        return out;
    }

    /** The moment of the walk this vehicle is in, or the given one when it has no feet. */
    public static float phase(VehicleEntity v, DowModels.Look look, Whm.Anim a, float delta, float now) {
        try {
            if (a == null || a != DowModels.runClip(look) && !a.name.endsWith("_giant")) return now;
            Whm m = DowModels.model(look.model());
            float l = m == null ? 0 : length(look.model(), m, a);
            if (l <= 0) return now;
            double x = MathHelper.lerp(delta, v.lastRenderX, v.getX()), z = MathHelper.lerp(delta, v.lastRenderZ, v.getZ());
            Walk w = walks.get(v.getId());
            long t = v.getWorld().getTime();
            if (w == null || t - w.seen > 100 || Math.hypot(x - w.x, z - w.z) > 16) w = new Walk(x, z, 0, t);
            Vec3d f = Vec3d.fromPolar(0, v.bodyYaw);
            double d = Math.hypot(x - w.x, z - w.z);
            if ((x - w.x) * f.x + (z - w.z) * f.z < 0) d = -d;
            // each time a foot of something huge comes down, you hear it
            if (l > 9 && Math.floor(w.gone / l * 2) != Math.floor((w.gone + d) / l * 2)) v.getWorld().playSound(x, v.getY(), z, net.minecraft.sound.SoundEvents.ENTITY_GENERIC_EXPLODE.value(), net.minecraft.sound.SoundCategory.NEUTRAL, Math.min(4, l / 5), 0.5f, false);
            w = new Walk(x, z, w.gone + d, t);
            if (walks.size() > 400) walks.clear();
            walks.put(v.getId(), w);
            return (float) MathHelper.floorMod(w.gone / l, 1.0);
        } catch (RuntimeException e) { return now; }
    }
}
