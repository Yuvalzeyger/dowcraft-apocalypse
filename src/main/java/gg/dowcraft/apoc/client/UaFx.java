package gg.dowcraft.apoc.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import gg.dowcraft.apoc.client.FxFile.Def;
import gg.dowcraft.apoc.client.FxFile.Style;
import gg.dowcraft.apoc.files.UaEvents;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.RelicAudio;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sound.sampled.AudioFormat;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.sound.AbstractSoundInstance;
import net.minecraft.client.sound.AudioStream;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundLoader;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.entity.Entity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Shows and plays UA's own events: its effect scripts, textures and sounds, read from the player's copy of the game. */
public final class UaFx {
    private static final int MOST = 3500;

    private static final class Live {
        Def d;
        double x, y, z, vx, vy, vz;
        Entity on;
        float age, life, scale, spin, eps, owed, grow = 1;
        boolean once;
        /** Which way a beam lies when it does not move. Null: straight up, as UA draws pillars of light. */
        Vec3d aim;
    }
    private static Vec3d pointing;

    private static final ExecutorService loader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "UA effects"); t.setDaemon(true); return t; });
    private static final List<Live> live = new ArrayList<>();
    private static final Random random = new Random();
    private static long last;
    private static int pictures;
    public static int shown, heard, drawn;

    private UaFx() {}

    public static void clear() { live.clear(); }
    public static int alive() { return live.size(); }

    /** Set around a call of play: the way the thing points (a muzzle flash along its barrel). */
    public static Vec3d aim;

    public static void play(String event, Vec3d at, Entity on, float scale) {
        Vec3d way = aim;
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null || c.player.getPos().squaredDistanceTo(at) > 260 * 260) return;
        loader.execute(() -> {
            List<Object[]> ready = new ArrayList<>();
            List<byte[]> sounds = new ArrayList<>();
            for (UaEvents.Part p : UaEvents.get(event)) {
                if (!p.get("fx").isBlank() || !p.get("footfall_fx").isBlank()) { Def d = FxFile.get(p.get("fx").isBlank() ? p.get("footfall_fx") : p.get("fx")); if (d != null) ready.add(new Object[] {d, p}); }
                if (!p.get("decal").isBlank()) { Def d = FxFile.decal(p); if (d != null) ready.add(new Object[] {d, p}); }
                if (!p.get("sound").isBlank() && (p.num("sound_percent", 100) >= 100 || random.nextFloat() * 100 < p.num("sound_percent", 100))) { byte[] b = sound(p.get("sound")); if (b != null) sounds.add(b); }
            }
            List<RelicAudio.Pcm> pcm = new ArrayList<>();
            for (byte[] b : sounds) try { pcm.add(RelicAudio.decode(b)); } catch (RuntimeException ignored) {}
            c.execute(() -> {
                if (c.world == null) return;
                for (Object[] o : ready) {
                    UaEvents.Part p = (UaEvents.Part) o[1];
                    float r = p.num("spawn_radius", 0) > 0 ? 0 : Math.max(p.num("marker_variance_x", 0), 0);
                    pointing = way;
                    try { add((Def) o[0], at.x + (random.nextFloat() * 2 - 1) * r, at.y, at.z + (random.nextFloat() * 2 - 1) * r, on, (p.get("decal").isBlank() ? Math.max(0.05f, p.num("fx_scale", 1)) * scale : 1), false); } finally { pointing = null; }
                    shown++;
                }
                for (RelicAudio.Pcm q : pcm) { c.getSoundManager().play(new Voice(q, at)); heard++; }
            });
        });
    }

    // ---- sound

    private static byte[] sound(String name) {
        String n = "sound/" + name.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("^data:", "").replaceAll("^sound/", "").replaceAll("\\.(fda|con|rat)$", "");
        byte[] b = UaFiles.read(n + ".fda");
        if (b != null) return b;
        List<String> l = new ArrayList<>(DowFiles.list(n + "/"));
        l.addAll(UaFiles.list(n + "/"));
        l.addAll(UaFiles.folder(n));
        l.removeIf(s -> !s.endsWith(".fda"));
        return l.isEmpty() ? null : UaFiles.read(l.get(random.nextInt(l.size())));
    }

    private static final class Voice extends AbstractSoundInstance {
        final RelicAudio.Pcm pcm;

        Voice(RelicAudio.Pcm pcm, Vec3d at) {
            super(Identifier.of("dowcraft", "dow_voice"), SoundCategory.PLAYERS, SoundInstance.createRandom());
            this.pcm = pcm;
            volume = 4;
            x = at.x; y = at.y; z = at.z;
        }

        @Override public CompletableFuture<AudioStream> getAudioStream(SoundLoader l, Identifier id, boolean repeat) { return CompletableFuture.completedFuture(new Stream(pcm)); }
    }

    private static final class Stream implements AudioStream {
        final RelicAudio.Pcm p;
        int i;
        Stream(RelicAudio.Pcm p) { this.p = p; }
        @Override public AudioFormat getFormat() { return new AudioFormat(p.rate(), 16, 1, true, false); }
        @Override public ByteBuffer read(int size) {
            int ch = Math.max(1, p.channels()), n = Math.min(size / 2, (p.samples().length - i) / ch);
            if (n <= 0) return null;
            ByteBuffer b = org.lwjgl.BufferUtils.createByteBuffer(n * 2);
            for (int k = 0; k < n; k++) { int s = 0; for (int q = 0; q < ch; q++) s += p.samples()[i++]; b.putShort((short) (s / ch)); }
            return b.flip();
        }
        @Override public void close() {}
    }

    // ---- life

    private static void add(Def d, double x, double y, double z, Entity on, float scale, boolean bit) { add(d, x, y, z, 0, 0, 0, on, scale, 1, bit, 0); }

    private static void add(Def d, double x, double y, double z, double vx, double vy, double vz, Entity on, float scale, float grow, boolean bit, int depth) {
        if (d == null || depth > 6 || live.size() > MOST) return;
        if (d.style == Style.COMBO) { for (Def k : d.kids) add(k, x, y, z, vx, vy, vz, on, scale, grow, bit, depth + 1); return; }
        Live l = new Live();
        l.d = d; l.on = on; l.aim = pointing;
        double ox = on == null ? 0 : on.getX(), oy = on == null ? 0 : on.getY(), oz = on == null ? 0 : on.getZ();
        l.x = x - ox; l.y = y - oy; l.z = z - oz;
        l.vx = vx; l.vy = vy; l.vz = vz;
        l.scale = scale; l.grow = grow;
        float t = d.num(d.style == Style.SPRAY ? "emitter_duration" : "duration", 1);
        l.life = MathHelper.clamp(t, 0.05f, 12);
        l.spin = d.num("spinrandom", 0) > 0 ? random.nextFloat() * MathHelper.TAU : 0;
        l.eps = random.nextFloat() * 2 - 1;
        live.add(l);
        if (d.birth != null) add(d.birth, x, y, z, vx, vy, vz, on, scale, grow, bit, depth + 1);
    }

    private static void step(float dt) {
        for (int i = live.size() - 1; i >= 0; i--) {
            if (i >= live.size()) continue;
            Live l = live.get(i);
            Def d = l.d;
            float u = l.age / l.life;
            l.x += l.vx * dt; l.y += l.vy * dt; l.z += l.vz * dt;
            if (l.on != null && l.on.isRemoved()) { l.x += l.on.getX(); l.y += l.on.getY(); l.z += l.on.getZ(); l.on = null; }
            double ox = l.on == null ? 0 : l.on.getX(), oy = l.on == null ? 0 : l.on.getY(), oz = l.on == null ? 0 : l.on.getZ();
            if (d.style == Style.SPRAY && d.particle != null) {
                // a very short life still gives its particles, all at once
                l.owed += Math.min(400, d.c("emitter_rate", u, 0, 0)) * dt;
                int n = Math.min(60, (int) l.owed);
                l.owed -= n;
                float dev = d.c("emitter_deviation", u, 0, 0) * MathHelper.RADIANS_PER_DEGREE, sp = d.c("particle_speed", u, 0, 0) * l.scale;
                for (int k = 0; k < n; k++) {
                    double px = l.x + (d.c("emitter_offset", u, 0, 0) + (random.nextFloat() - 0.5f) * d.c("emitter_volume", u, 0, 0)) * l.scale;
                    double py = l.y + (d.c("emitter_offset", u, 1, 0) + (random.nextFloat() - 0.5f) * d.c("emitter_volume", u, 1, 0)) * l.scale;
                    double pz = l.z + (d.c("emitter_offset", u, 2, 0) + (random.nextFloat() - 0.5f) * d.c("emitter_volume", u, 2, 0)) * l.scale;
                    double a = random.nextFloat() * MathHelper.TAU, t = dev * Math.sqrt(random.nextFloat());
                    double vx = Math.sin(t) * Math.cos(a), vy = Math.cos(t), vz = Math.sin(t) * Math.sin(a);
                    if (d.num("emitter_direction", 0) > 0) { // straight away from the middle
                        double qx = px - l.x, qy = Math.max(0, py - l.y), qz = pz - l.z, q = Math.sqrt(qx * qx + qy * qy + qz * qz);
                        if (q > 0.01) { vx = qx / q; vy = qy / q; vz = qz / q; }
                    }
                    add(d.particle, px + ox, py + oy, pz + oz, vx * sp + l.vx * d.num("emitter_inheritvelocity", 0), vy * sp + l.vy * d.num("emitter_inheritvelocity", 0), vz * sp + l.vz * d.num("emitter_inheritvelocity", 0), l.on, l.scale, l.grow * d.c("particle_scale", u, 0, 1), true, 1);
                    if (((int) d.num("particle_dynamics", 0) & 2) != 0 && !live.isEmpty()) live.get(live.size() - 1).once = true;
                }
            }
            if (l.once) l.vy -= 9.81 * dt;
            l.age += dt;
            if (l.age >= l.life) {
                live.remove(l);
                if (d.death != null) add(d.death, l.x + ox, l.y + oy, l.z + oz, 0, 0, 0, l.on, l.scale, l.grow, true, 2);
            }
        }
    }

    // ---- drawing

    private static Identifier picture(Def d) {
        if (d.id != null || d.tex == null) return d.id;
        NativeImage n = new NativeImage(d.tex.w, d.tex.h, false);
        for (int y = 0; y < d.tex.h; y++) for (int x = 0; x < d.tex.w; x++) { int c = d.tex.px[y * d.tex.w + x]; n.setColor(x, y, c & 0xff00ff00 | (c & 255) << 16 | c >> 16 & 255); }
        NativeImageBackedTexture t = new NativeImageBackedTexture(n);
        t.setFilter(true, false);
        t.bindTexture();
        com.mojang.blaze3d.platform.GlStateManager._texParameter(3553, 10242, 10497);
        d.id = MinecraftClient.getInstance().getTextureManager().registerDynamicTexture("apoc_fx_" + pictures++, t);
        return d.id;
    }

    public static void draw(WorldRenderContext c) {
        long now = System.nanoTime();
        float dt = MathHelper.clamp((now - last) / 1e9f, 0, 0.1f);
        last = now;
        if (live.isEmpty() || MinecraftClient.getInstance().world == null) { if (MinecraftClient.getInstance().world == null) live.clear(); return; }
        if (!MinecraftClient.getInstance().isPaused()) step(dt);
        Vec3d cam = c.camera().getPos();
        Quaternionf face = c.camera().getRotation();
        float td = c.tickCounter().getTickDelta(false);
        Map<Identifier, List<Live>> add = new HashMap<>(), mix = new HashMap<>();
        for (Live l : live) { if (l.d.style == Style.SPRAY) continue; Identifier i = picture(l.d); if (i != null) (l.d.add ? add : mix).computeIfAbsent(i, k -> new ArrayList<>()).add(l); }
        if (add.isEmpty() && mix.isEmpty()) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.set(c.positionMatrix());
        RenderSystem.applyModelViewMatrix();
        Map<Entity, Vec3d> where = new IdentityHashMap<>();
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 0) RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE_MINUS_SRC_ALPHA);
            else RenderSystem.blendFunc(GlStateManager.SrcFactor.ONE, GlStateManager.DstFactor.ONE);
            for (var e : (pass == 0 ? mix : add).entrySet()) {
                RenderSystem.setShaderTexture(0, e.getKey());
                BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
                for (Live l : e.getValue()) {
                    Vec3d o = l.on == null ? Vec3d.ZERO : where.computeIfAbsent(l.on, x -> x.getLerpedPos(td));
                    quad(b, l, o.x - cam.x, o.y - cam.y, o.z - cam.z, face, pass == 1);
                }
                BuiltBuffer q = b.endNullable();
                if (q != null) { BufferRenderer.drawWithGlobalProgram(q); drawn++; }
            }
        }
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private static void quad(BufferBuilder b, Live l, double ox, double oy, double oz, Quaternionf face, boolean light) {
        Def d = l.d;
        float u = Math.min(1, l.age / l.life), s = l.scale * l.grow;
        int r, g, bl, a;
        String col = d.style == Style.TRAIL ? "colourhead" : "colour";
        r = (int) MathHelper.clamp(d.c(col, u, 0, 255), 0, 255); g = (int) MathHelper.clamp(d.c(col, u, 1, 255), 0, 255); bl = (int) MathHelper.clamp(d.c(col, u, 2, 255), 0, 255); a = (int) MathHelper.clamp(d.c(col, u, 3, 255), 0, 255);
        if (light) { if (r + g + bl < 6) return; a = 255; } else if (a < 4) return;
        float x = (float) (l.x + ox + d.c("offset", u, 0, 0) * s), y = (float) (l.y + oy + d.c("offset", u, 1, 0) * s), z = (float) (l.z + oz + d.c("offset", u, 2, 0) * s);
        Vector3f p = new Vector3f();
        if (d.style == Style.RING) {
            float w = (d.c("radius", u, 0, 1) + l.eps * d.num("radiusepsilon", 0)) * s;
            if (w <= 0.005f) return;
            float turn = l.spin + d.c("spinz", u, 0, d.c("spin", u, 0, 0)) * l.age * MathHelper.TAU * 0.25f;
            boolean flat = d.num("billboard", 1) < 1;
            for (int k = 0; k < 4; k++) {
                double t = turn + Math.PI / 4 + k * Math.PI / 2;
                float px = (float) (Math.cos(t) * w * 1.4142), py = (float) (Math.sin(t) * w * 1.4142);
                if (flat) p.set(px, 0.06f, py); else face.transform(p.set(px, py, 0));
                b.vertex(x + p.x, y + p.y, z + p.z).texture(k == 0 || k == 3 ? 1 : 0, k < 2 ? 0 : 1).color(r, g, bl, a);
            }
            return;
        }
        // beams stand on their spot, trails lie behind what moves
        float len = (d.c("length", u, 0, d.num("length", 1)) + l.eps * d.num("lengthepsilon", 0)) * s, w = (d.c("width", u, 0, d.num("width", 0.3f)) + l.eps * d.num("widthepsilon", 0)) * s / 2;
        if (len <= 0.01f || w <= 0.003f) return;
        Vector3f dir = new Vector3f(0, 1, 0);
        double sp = Math.sqrt(l.vx * l.vx + l.vy * l.vy + l.vz * l.vz);
        if (sp > 0.05) dir.set((float) (l.vx / sp), (float) (l.vy / sp), (float) (l.vz / sp));
        else if (l.aim != null) dir.set((float) l.aim.x, (float) l.aim.y, (float) l.aim.z);
        if (d.style == Style.TRAIL) dir.negate();
        Vector3f side = new Vector3f(x, y, z).cross(dir);
        if (side.lengthSquared() < 1e-6f) side.set(1, 0, 0);
        side.normalize(w);
        float rep = Math.max(0.01f, d.c("texture_u_repeat", u, 0, 1)), off = d.c("texture_u_offset", u, 0, 0);
        b.vertex(x - side.x, y - side.y, z - side.z).texture(off, 0).color(r, g, bl, a);
        b.vertex(x + side.x, y + side.y, z + side.z).texture(off, 1).color(r, g, bl, a);
        b.vertex(x + side.x + dir.x * len, y + side.y + dir.y * len, z + side.z + dir.z * len).texture(off + rep, 1).color(r, g, bl, a);
        b.vertex(x - side.x + dir.x * len, y - side.y + dir.y * len, z - side.z + dir.z * len).texture(off + rep, 0).color(r, g, bl, a);
    }
}
