package gg.dowcraft.apoc.files;

import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Whm;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Lends a model the animations it takes from other models' files. Many of UA's units are built that way. */
public final class Borrow {
    /** What a model file gets besides its own animations. */
    public interface Holder { void apoc$lend(Map<String, Whm.Anim> more); void apoc$fromUa(); boolean apoc$isUa(); }

    private static final Map<String, Optional<Whm>> sources = new ConcurrentHashMap<>();

    private Borrow() {}

    private static final byte[] MESH = "FOLDMSLC".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    /** A copy of a model file whose mesh folders carry another name, so the reader passes over them. */
    static byte[] bare(byte[] b) {
        byte[] c = b.clone();
        for (int i = 0; i + 8 <= c.length; i++) { boolean m = true; for (int j = 0; j < 8 && m; j++) m = c[i + j] == MESH[j]; if (m) c[i + 4] = 'X'; }
        return c;
    }

    /** Fills in the borrowed animations of a model that has just been read. */
    public static Whm complete(String path, Whm m) { if (m != null) ((Holder) (Object) m).apoc$fromUa(); return complete(path, m, 0); }

    private static Whm complete(String path, Whm m, int depth) {
        if (m == null || depth > 3 || !ApocConfig.uaUnits) return m;
        Whe w = Whe.of(path);
        if (w == null || w.borrowed.isEmpty()) return m;
        Map<String, Whm.Anim> more = new HashMap<>();
        w.borrowed.forEach((name, from) -> {
            if (m.animNames().contains(name) || from[0].equals(path)) return;
            Whm s = sources.computeIfAbsent(from[0], k -> Optional.empty()).orElse(null);
            if (s == null) {
                byte[] b = UaFiles.own(from[0]);
                if (b == null) b = DowFiles.read(from[0]);
                if (b == null) return;
                // only its animations are wanted: its meshes are skipped (some base-game models have meshes the reader cannot take, and one such file must not cost the borrower its own model)
                try { s = complete(from[0], Whm.parse(bare(b)), depth + 1); } catch (RuntimeException e) { gg.dowcraft.apoc.Apocalypse.LOG.warn("No animations could be borrowed from {}: {}", from[0], e.toString()); s = null; }
                sources.put(from[0], Optional.ofNullable(s));
            }
            Whm.Anim a = s == null ? null : s.anim(from[1]);
            if (a != null) more.put(name, a);
        });
        if (!more.isEmpty()) ((Holder) (Object) m).apoc$lend(more);
        return m;
    }
}
