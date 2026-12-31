package gg.dowcraft.apoc.files;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** UA's event files: what is seen and heard when something happens. Each part is an effect, a sound or a mark on the ground. */
public final class UaEvents {
    /** One part. Keys are the file's own: fx, sound, fx_scale, spawn_radius ... */
    public record Part(Map<String, String> keys) {
        public String get(String k) { return keys.getOrDefault(k, ""); }
        public float num(String k, float d) { try { return Float.parseFloat(get(k).trim()); } catch (NumberFormatException e) { return d; } }
    }

    private static final Map<String, List<Part>> all = new ConcurrentHashMap<>();

    private UaEvents() {}

    public static String path(String name) {
        String n = name.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("^data:", "").replaceAll("\\.events$", "");
        return (n.startsWith("art/") ? "" : "art/events/") + n + ".events";
    }

    public static List<Part> get(String name) {
        if (name != null && name.startsWith(Flash.MARK)) { int i = name.indexOf('|'); Part p = i < 0 ? null : inside(name.substring(Flash.MARK.length(), i)).get(name.substring(i + 1)); return p == null ? List.of() : List.of(p); }
        return name == null || name.isBlank() ? List.of() : all.computeIfAbsent(path(name), p -> {
            byte[] b = UaFiles.read(p);
            if (b == null) return List.of();
            try { return parse(b); } catch (RuntimeException e) { return List.of(); }
        });
    }

    private static final Map<String, Map<String, Part>> trees = new ConcurrentHashMap<>();

    /** The events in an animation tree (.whe), by name. */
    public static Map<String, Part> inside(String whe) {
        return trees.computeIfAbsent(whe, p -> {
            byte[] b = UaFiles.read(p);
            Map<String, Part> m = new java.util.LinkedHashMap<>();
            if (b != null) try { parse(b, m); } catch (RuntimeException e) { /* what was read so far counts */ }
            return m;
        });
    }

    /** Is there something to see or hear? */
    public static boolean real(String name) { return get(name).stream().anyMatch(p -> !p.get("fx").isBlank() || !p.get("sound").isBlank()); }

    private static List<Part> parse(byte[] b) { return parse(b, null); }

    private static List<Part> parse(byte[] b, Map<String, Part> names) {
        List<Part> l = new ArrayList<>();
        ByteBuffer f = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        byte[] tag = "DATAEVNT".getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i + 24 < b.length; i++) {
            int k = 0;
            while (k < 8 && b[i + k] == tag[k]) k++;
            if (k < 8) continue;
            int size = f.getInt(i + 12), p = i + 20 + f.getInt(i + 16), end = p + size;
            int n = f.getInt(p);
            p += 4;
            Map<String, String> m = new java.util.HashMap<>();
            for (int j = 0; j < n; j++) {
                int a = f.getInt(p);
                String key = str(b, p + 4, a);
                p += 4 + a;
                int c = f.getInt(p);
                m.put(key.toLowerCase(Locale.ROOT), str(b, p + 4, c));
                p += 4 + c;
            }
            l.add(new Part(m));
            if (names != null) names.putIfAbsent(str(b, i + 20, f.getInt(i + 16)).toLowerCase(Locale.ROOT), new Part(m));
            i = Math.max(i, Math.min(end, b.length) - 1);
        }
        return List.copyOf(l);
    }

    private static String str(byte[] b, int at, int n) { String s = new String(b, at, n, StandardCharsets.ISO_8859_1); int z = s.indexOf(0); return z < 0 ? s : s.substring(0, z); }
}
