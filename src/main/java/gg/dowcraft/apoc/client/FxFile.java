package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Img;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Reads Dawn of War's effect scripts: rings, sprays, beams, trails, and combos of them. */
final class FxFile {
    enum Style { RING, SPRAY, BEAM, TRAIL, COMBO }

    /** A value that changes over an effect's life. Each key is a time from 0 to 1, then the values. */
    record Curve(float[] t, float[][] v) {
        float at(float u) { return at(u, 0); }
        float at(float u, int k) {
            if (t.length == 0) return 0;
            int i = 0;
            while (i < t.length - 1 && t[i + 1] <= u) i++;
            float a = v[i].length > k ? v[i][k] : 0;
            if (i == t.length - 1 || u <= t[i]) return a;
            float b = v[i + 1].length > k ? v[i + 1][k] : 0, d = t[i + 1] - t[i];
            return d <= 1e-6f ? b : a + (b - a) * (u - t[i]) / d;
        }
    }

    static final class Def {
        Style style;
        final Map<String, Object> p = new HashMap<>();
        final Map<String, Curve> curves = new HashMap<>();
        final List<Def> kids = new ArrayList<>();
        Def particle, birth, death;
        Img tex;
        boolean add;
        int wide = 256;
        net.minecraft.util.Identifier id;

        float num(String k, float d) { return p.get(k) instanceof Double n ? n.floatValue() : d; }
        float c(String k, float u, int i, float d) { Curve c = curves.get(k); return c == null || c.t.length == 0 ? d : c.at(u, i); }
    }

    private static final Def NONE = new Def();
    private static final Map<String, Def> defs = new HashMap<>();
    private static final Map<String, Img> images = new HashMap<>();
    private static final Map<String, Integer> wide = new HashMap<>();
    private static Map<String, String> index;

    private FxFile() {}

    /** Effects and textures are named without their folder, so the folder has to be known. Slow the first time; never on the game's own thread. */
    private static synchronized Map<String, String> index() {
        if (index != null) return index;
        Map<String, String> m = new HashMap<>();
        for (String s : DowFiles.list("art/fx/")) m.put(s.substring(s.lastIndexOf('/') + 1), s);
        Path r = UaFiles.root();
        if (r != null) for (String d : new String[] {"Data_Addons", "data_addons", "Data", "data"}) {
            Path f = r.resolve(d).resolve("art").resolve("fx");
            if (!Files.isDirectory(f)) continue;
            Path base = r.resolve(d);
            try (Stream<Path> s = Files.walk(f)) { s.filter(Files::isRegularFile).forEach(x -> m.put(x.getFileName().toString().toLowerCase(Locale.ROOT), base.relativize(x).toString().replace('\\', '/').toLowerCase(Locale.ROOT))); } catch (IOException ignored) {}
        }
        return index = m;
    }

    static synchronized Def get(String name) {
        String n = name.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("\\.lua$", "").replaceAll("^data:", "");
        Def d = load(n, 0);
        return d == NONE ? null : d;
    }

    /** A mark on the ground: a picture that lies flat, comes up, stays a while and fades. */
    static synchronized Def decal(gg.dowcraft.apoc.files.UaEvents.Part p) {
        String n = p.get("decal").replace('\\', '/').toLowerCase(Locale.ROOT);
        float in = p.num("decal_fade_in", 0.1f), stay = Math.min(9, p.num("decal_lifetime", 4)), out = Math.min(3, p.num("decal_fade_out", 1)), all = Math.max(0.2f, in + stay + out), px = p.num("decal_texel_size", 0.03f);
        Def d = defs.computeIfAbsent("decal " + n + " " + in + " " + stay + " " + out + " " + px, k -> {
            Def x = new Def();
            x.style = Style.RING;
            x.tex = image("art/decals/" + n, false);
            if (x.tex == null) return NONE;
            x.wide = wide.getOrDefault("art/decals/" + n, 256);
            x.p.put("billboard", 0d); x.p.put("duration", (double) all);
            x.curves.put("radius", new Curve(new float[] {0}, new float[][] {{Math.min(14, x.wide * px / 2)}}));
            x.curves.put("colour", new Curve(new float[] {0, in / all, (in + stay) / all, 1}, new float[][] {{255, 255, 255, 0}, {255, 255, 255, 235}, {255, 255, 255, 235}, {255, 255, 255, 0}}));
            return x;
        });
        return d == NONE ? null : d;
    }

    private static Def load(String name, int depth) {
        String base = name.substring(name.lastIndexOf('/') + 1);
        if (base.isBlank() || depth > 8) return NONE;
        Def d = defs.get(name);
        if (d != null) return d;
        byte[] b = name.contains("/") ? UaFiles.read((name.startsWith("art/") ? "" : "art/fx/") + name + ".lua") : null;
        if (b == null) { String p = index().get(base + ".lua"); b = p == null ? null : UaFiles.read(p); }
        if (b == null) { defs.put(name, NONE); return NONE; }
        defs.put(name, NONE); // an effect that calls itself stops here
        try { d = file(new String(b, java.nio.charset.StandardCharsets.ISO_8859_1), depth); } catch (RuntimeException e) { d = NONE; }
        defs.put(name, d);
        return d;
    }

    // ---- the script

    private static Def file(String s, int depth) {
        Tok t = new Tok(s);
        String top = t.next();
        t.next(); // =
        Object v = t.value();
        Map<String, Map<?, ?>> parts = new HashMap<>();
        if (top.equals("fxtypes") && v instanceof List<?> l) {
            for (Object x : l) if (x instanceof Map<?, ?> m && m.get("fx") instanceof Map<?, ?> f) parts.putIfAbsent(String.valueOf(m.get("effect")).toLowerCase(Locale.ROOT), f);
        } else if (v instanceof Map<?, ?> m) parts.put("root", m);
        Def d = make(parts, "root", depth);
        return d == null ? NONE : d;
    }

    private static Def child(Map<String, Map<?, ?>> parts, String at, Object name, int depth) {
        if (!(name instanceof String s) || s.isBlank()) return null;
        String n = s.toLowerCase(Locale.ROOT).replace('\\', '/').replaceAll("\\.lua$", "");
        if (parts.containsKey(at + ">" + n) && depth < 8) return make(parts, at + ">" + n, depth + 1);
        Def d = load(n, depth + 1);
        return d == NONE ? null : d;
    }

    private static Def make(Map<String, Map<?, ?>> parts, String key, int depth) {
        Map<?, ?> f = parts.get(key);
        if (f == null) return null;
        Def d = new Def();
        try { d.style = Style.valueOf(String.valueOf(f.get("style")).replace("STYLE_", "")); } catch (IllegalArgumentException e) { return null; }
        float[] times = null;
        if (f.get("frames") instanceof Map<?, ?> m && m.get("timeStart") instanceof List<?> l) times = floats(l);
        if (f.get("properties") instanceof Map<?, ?> m) for (Object o : m.values()) {
            if (!(o instanceof Map<?, ?> p)) continue;
            String n = String.valueOf(p.get("name")).toLowerCase(Locale.ROOT), type = String.valueOf(p.get("type"));
            Object v = p.get("value");
            if (type.contains("ARRAY")) d.curves.put(n, curve(v, times));
            else if (v != null) d.p.put(n, v);
        }
        if (d.style == Style.COMBO) for (int i = 1; i <= 8; i++) { Def k = child(parts, key, d.p.get("fx" + i), depth); if (k != null) d.kids.add(k); }
        d.particle = child(parts, key, d.p.get("particle_fx"), depth);
        d.birth = child(parts, key, d.p.get("birthspawn_fx"), depth);
        d.death = child(parts, key, d.p.get("spawn_fx"), depth);
        d.add = d.num("blending", 1) >= 2;
        if (d.p.get("texture") instanceof String s && !s.isBlank()) d.tex = image(s, d.add);
        return d;
    }

    private static float[] floats(List<?> l) { float[] a = new float[l.size()]; for (int i = 0; i < a.length; i++) a[i] = l.get(i) instanceof Double x ? x.floatValue() : 0; return a; }

    private static Curve curve(Object v, float[] times) {
        if (v instanceof List<?> l) {
            float[] a = floats(l);
            if (times != null) { int n = Math.min(times.length, a.length); float[][] r = new float[n][]; for (int i = 0; i < n; i++) r[i] = new float[] {a[i]}; return new Curve(java.util.Arrays.copyOf(times, n), r); }
            int n = a.length / 2;
            float[] t = new float[n];
            float[][] r = new float[n][];
            for (int i = 0; i < n; i++) { t[i] = a[i * 2]; r[i] = new float[] {a[i * 2 + 1]}; }
            return new Curve(t, r);
        }
        if (v instanceof Map<?, ?> m) {
            List<String> k = m.keySet().stream().map(String::valueOf).sorted().toList();
            List<float[]> rows = new ArrayList<>();
            for (String x : k) if (m.get(x) instanceof List<?> l) rows.add(floats(l));
            int n = times == null ? rows.size() : Math.min(times.length, rows.size());
            float[] t = new float[n];
            float[][] r = new float[n][];
            for (int i = 0; i < n; i++) { float[] q = rows.get(i); t[i] = times != null ? times[i] : q.length > 0 ? q[0] : 0; r[i] = times != null ? q : java.util.Arrays.copyOfRange(q, Math.min(1, q.length), q.length); }
            return new Curve(t, r);
        }
        return new Curve(new float[0], new float[0][]);
    }

    private static final class Tok {
        final String s;
        int i;
        Tok(String s) { this.s = s; }

        char peek() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '-' && s.startsWith("--", i)) { while (i < s.length() && s.charAt(i) != '\n') i++; }
                else if (Character.isWhitespace(c)) i++;
                else return c;
            }
            throw new IllegalStateException("end");
        }

        String next() {
            char c = peek();
            int a = i;
            if (c == '"') { i++; while (s.charAt(i) != '"') { if (s.charAt(i) == '\\') i++; i++; } i++; return s.substring(a, i); }
            if ("{}=,;".indexOf(c) >= 0) { i++; return String.valueOf(c); }
            while (i < s.length() && "{}=,;\" \t\r\n".indexOf(s.charAt(i)) < 0) i++;
            return s.substring(a, i);
        }

        Object value() {
            String t = next();
            if (!t.equals("{")) {
                if (t.startsWith("\"")) return t.substring(1, t.length() - 1).replace("\\\\", "\\");
                try { return Double.valueOf(t); } catch (NumberFormatException e) { return t.equals("true") ? 1d : t.equals("false") ? 0d : t; }
            }
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            List<Object> l = new ArrayList<>();
            while (true) {
                char c = peek();
                if (c == '}') { i++; break; }
                if (c == ',' || c == ';') { i++; continue; }
                int back = i;
                if (c != '{' && c != '"') { String k = next(); if (peek() == '=') { i++; m.put(k, value()); continue; } i = back; }
                l.add(value());
            }
            return m.isEmpty() ? l : m;
        }
    }

    // ---- pictures

    private static Img image(String name, boolean add) {
        String n = name.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("^data:", "").replaceAll("\\.(tga|dds|rtx|jpg)$", "");
        return images.computeIfAbsent(n + add, k -> {
            Img i = null;
            String base = n.substring(n.lastIndexOf('/') + 1);
            for (String e : new String[] {".dds", ".tga", ".rtx"}) {
                byte[] b = n.startsWith("art/") ? UaFiles.read(n + e) : null;
                if (b == null) { String p = index().get(base + e); b = p == null ? null : UaFiles.read(p); }
                if (b == null) continue;
                try { i = e.equals(".dds") ? dds(b) : e.equals(".tga") ? Img.tga(b) : gg.dowcraft.dow.DowTex.rtx(b, 512); } catch (RuntimeException x) { i = null; }
                if (i != null) break;
            }
            if (i == null) return null;
            wide.put(n, i.w);
            i = i.scaledTo(256);
            // light is added to the picture: what is see-through must be black
            if (add) for (int q = 0; q < i.px.length; q++) { int c = i.px[q], a = c >>> 24; i.px[q] = 0xff000000 | (c >> 16 & 255) * a / 255 << 16 | (c >> 8 & 255) * a / 255 << 8 | (c & 255) * a / 255; }
            return i;
        });
    }

    private static int s(byte[] b, int o) { return b[o] & 255 | (b[o + 1] & 255) << 8; }
    private static int w(byte[] b, int o) { return s(b, o) | s(b, o + 2) << 16; }

    static Img dds(byte[] b) {
        int h = w(b, 12), w = w(b, 16), k = w(b, 84), o = 128;
        Img m = new Img(w, h);
        if (k == 0) {
            int n = w(b, 88) / 8;
            for (int i = 0; i < w * h; i++, o += n) m.px[i] = (n > 3 ? (b[o + 3] & 255) << 24 : 0xff000000) | (b[o + 2] & 255) << 16 | (b[o + 1] & 255) << 8 | b[o] & 255;
            return m;
        }
        int kind = k == 0x31545844 ? 1 : k == 0x33545844 ? 3 : k == 0x35545844 ? 5 : 0;
        if (kind == 0) return null;
        int[] c = new int[4], a = new int[8];
        for (int y = 0; y < h; y += 4) for (int x = 0; x < w; x += 4) {
            int start = o;
            if (kind != 1) o += 8;
            int p = s(b, o), q = s(b, o + 2), bits = w(b, o + 4);
            o += 8;
            c[0] = rgb(p); c[1] = rgb(q);
            boolean four = kind != 1 || p > q;
            c[2] = four ? mix(c[0], c[1], 2, 1) : mix(c[0], c[1], 1, 1);
            c[3] = four ? mix(c[0], c[1], 1, 2) : 0;
            long ab = 0;
            if (kind == 5) {
                a[0] = b[start] & 255; a[1] = b[start + 1] & 255;
                for (int i = 2; i < 8; i++) a[i] = a[0] > a[1] ? ((8 - i) * a[0] + (i - 1) * a[1]) / 7 : i < 6 ? ((6 - i) * a[0] + (i - 1) * a[1]) / 5 : i == 6 ? 0 : 255;
                for (int i = 0; i < 6; i++) ab |= (b[start + 2 + i] & 255L) << 8 * i;
            } else if (kind == 3) for (int i = 0; i < 8; i++) ab |= (b[start + i] & 255L) << 8 * i;
            for (int i = 0; i < 16; i++) {
                int px = x + i % 4, py = y + i / 4;
                if (px >= w || py >= h) continue;
                int v = c[bits >>> i * 2 & 3], al = kind == 1 ? (!four && (bits >>> i * 2 & 3) == 3 ? 0 : 255) : kind == 5 ? a[(int) (ab >>> i * 3 & 7)] : (int) (ab >>> i * 4 & 15) * 17;
                m.px[py * w + px] = al << 24 | v & 0xffffff;
            }
        }
        return m;
    }

    private static int rgb(int v) { return (v >> 11 & 31) * 255 / 31 << 16 | (v >> 5 & 63) * 255 / 63 << 8 | (v & 31) * 255 / 31; }
    private static int mix(int a, int b, int p, int q) { int r = 0; for (int s = 0; s <= 16; s += 8) r |= ((a >> s & 255) * p + (b >> s & 255) * q) / (p + q) << s; return r; }
}
