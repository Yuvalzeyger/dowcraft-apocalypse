package gg.dowcraft.apoc.files;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.dow.DowFiles;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reads the Ultimate Apocalypse folder. UA's own files come first, in the order its .module file gives
 * (Data, then Data_Addons), and anything it doesn't have falls through to the Dawn of War archives.
 * Nothing is ever written there.
 */
public final class UaFiles {
    private static final Charset DOW = StandardCharsets.ISO_8859_1;
    private static final String[] LAYERS = {"data", "data_addons"};
    private static final String[] FOLDERS = {"scar", "attrib/sbps", "attrib/ebps", "attrib/racebps", "attrib/addons", "attrib/research", "attrib/abilities", "attrib/weapon", "ai/core", "ai/races", "sound/music"};
    private static Path root;
    private static boolean looked;
    private static final Map<String, Path> index = new HashMap<>();
    private static final Map<Integer, String> text = new HashMap<>();

    private UaFiles() {}

    public static synchronized Path root() {
        if (!looked) {
            looked = true;
            find();
        }
        return root;
    }

    public static boolean ready() {
        return root() != null;
    }

    private static void find() {
        List<Path> places = new ArrayList<>();
        try { places.add(Path.of(ApocConfig.uaDir)); } catch (RuntimeException ignored) {}
        String env = System.getenv("DOWCRAFT_UA_DIR");
        if (env != null && !env.isBlank()) places.add(0, Path.of(env));
        if (DowFiles.ready() && DowFiles.root() != null) {
            try (Stream<Path> s = Files.list(DowFiles.root())) {
                s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("ultimateapocalypse")).sorted().forEach(places::add);
            } catch (IOException ignored) {}
        }
        for (Path p : places) {
            if (child(child(p, "data"), "scar") != null) {
                root = p;
                break;
            }
        }
        if (root == null) {
            Apocalypse.LOG.warn("Ultimate Apocalypse not found (looked in {}). Its match rules are off; set ua_dir in config/dowcraft-apocalypse.json", places);
            return;
        }
        long t = System.nanoTime();
        for (String layer : LAYERS) {
            Path base = child(root, layer);
            if (base == null) continue;
            for (String f : FOLDERS) {
                Path dir = base;
                for (String part : f.split("/")) dir = child(dir, part);
                if (dir != null) add(base, dir);
            }
        }
        loadText();
        Apocalypse.LOG.info("Ultimate Apocalypse found at {}: {} files, {} text lines, {} ms", root, index.size(), text.size(), (System.nanoTime() - t) / 1_000_000);
    }

    private static void add(Path base, Path dir) {
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(Files::isRegularFile).forEach(p -> {
                String key = base.relativize(p).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                index.putIfAbsent(key, p);
            });
        } catch (IOException e) {
            Apocalypse.LOG.warn("Could not list {}", dir, e);
        }
    }

    /** A child folder or file whatever its capital letters are. */
    static Path child(Path dir, String name) {
        if (dir == null) return null;
        Path exact = dir.resolve(name);
        if (Files.exists(exact)) return exact;
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().equalsIgnoreCase(name)).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    private static void loadText() {
        Path dir = child(child(root, "locale"), "english");
        if (dir == null) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(q -> q.toString().toLowerCase(Locale.ROOT).endsWith(".ucs")).sorted().toList()) {
                byte[] b = Files.readAllBytes(p);
                boolean wide = b.length > 1 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xfe;
                String all = wide ? new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE) : new String(b, StandardCharsets.UTF_8);
                for (String line : all.split("\r?\n")) {
                    int cut = 0;
                    while (cut < line.length() && Character.isDigit(line.charAt(cut))) cut++;
                    if (cut == 0 || cut > 9 || cut >= line.length()) continue;
                    text.putIfAbsent(Integer.parseInt(line.substring(0, cut)), line.substring(cut).trim());
                }
            }
        } catch (IOException e) {
            Apocalypse.LOG.warn("Could not read UA's text files", e);
        }
    }

    private static String norm(String path) {
        return path.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    public static boolean exists(String path) {
        root();
        return ours(path) != null || index.containsKey(norm(path)) || DowFiles.exists(norm(path));
    }

    public static byte[] read(String path) {
        byte[] b = own(path);
        return b != null ? b : DowFiles.read(norm(path));
    }

    /** In UA's folder itself. */
    public static boolean has(String path) {
        root();
        String p = norm(path);
        return index.containsKey(p) || art(p) != null;
    }

    private static List<String> slow;

    /** This add-on's own match rules, written the way UA's are and kept in the jar. */
    private static synchronized List<String> slow() {
        if (slow == null) try (var in = UaFiles.class.getResourceAsStream("/apoc_rules/index.txt")) {
            slow = in == null ? List.of() : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).toList();
        } catch (IOException e) { slow = List.of(); }
        return slow;
    }

    private static String ours(String path) {
        String p = norm(path);
        if (!p.startsWith("scar/winconditions/slow_") && !p.startsWith("scar/winconditions/our_")) return null;
        String n = p.substring("scar/winconditions/".length()), id = n.replace("_local.lua", "").replace(".scar", "");
        return slow().contains(id) && !n.equals(id) ? "/apoc_rules/" + n : null;
    }

    /** Text from UA's own lists, or null. */
    public static String ownText(String id) {
        root();
        String n = id.startsWith("$") ? id.substring(1) : id;
        try { return text.get(Integer.parseInt(n.trim())); } catch (NumberFormatException e) { return null; }
    }

    /** Only from UA's folder. */
    public static byte[] own(String path) {
        root();
        String mine = ours(path);
        if (mine != null) try (var in = UaFiles.class.getResourceAsStream(mine)) { return in.readAllBytes(); } catch (IOException e) { return null; }
        Path p = index.get(norm(path));
        if (p == null) p = art(norm(path));
        if (p == null) return null;
        try {
            return Files.readAllBytes(p);
        } catch (IOException e) {
            Apocalypse.LOG.warn("Could not read {}", p, e);
            return null;
        }
    }

    private static final Map<String, java.util.Optional<Path>> art = new java.util.concurrent.ConcurrentHashMap<>();

    /** Models, textures and icons: too many to list, so each one is looked for when it is needed. */
    private static Path art(String path) {
        if (!path.startsWith("art/") && !path.startsWith("sound/") && !path.startsWith("ai/") || root == null) return null;
        return art.computeIfAbsent(path, k -> {
            for (int i = 0; i <= LAYERS.length; i++) {
                // the Tyranids' own art lives in a mod of its own beside UA's
                Path p = i < LAYERS.length ? child(root, LAYERS[i]) : root.getParent() == null ? null : child(child(root.getParent(), "Tyranids_Art"), "Data");
                if (p == null) continue;
                Path direct = p.resolve(k);
                if (Files.isRegularFile(direct)) return java.util.Optional.of(direct);
                for (String part : k.split("/")) if ((p = child(p, part)) == null) break;
                if (p != null) return java.util.Optional.of(p);
            }
            return java.util.Optional.empty();
        }).orElse(null);
    }

    /** What lies in one of UA's art folders. */
    public static List<String> folder(String dir) {
        root();
        List<String> l = new ArrayList<>();
        String d = norm(dir).replaceAll("/+$", "");
        if (root != null) for (String layer : LAYERS) {
            Path p = child(root, layer);
            for (String part : d.split("/")) if ((p = child(p, part)) == null) break;
            if (p == null) continue;
            try (Stream<Path> s = Files.list(p)) { s.filter(Files::isRegularFile).forEach(x -> { String n = d + "/" + x.getFileName().toString().toLowerCase(Locale.ROOT); if (!l.contains(n)) l.add(n); }); } catch (IOException ignored) {}
        }
        l.sort(null);
        return l;
    }

    /** The folders in one of UA's folders. */
    public static List<String> folders(String dir) {
        root();
        java.util.Set<String> l = new java.util.TreeSet<>();
        if (root != null) for (String layer : LAYERS) {
            Path p = child(root, layer);
            for (String part : norm(dir).split("/")) if ((p = child(p, part)) == null) break;
            if (p != null) try (Stream<Path> s = Files.list(p)) { s.filter(Files::isDirectory).forEach(x -> l.add(x.getFileName().toString().toLowerCase(Locale.ROOT))); } catch (IOException ignored) {}
        }
        return new ArrayList<>(l);
    }

    public static String source(String path) {
        byte[] b = read(path);
        return b == null ? null : new String(b, DOW);
    }

    /** UA files under a folder, as lower-case paths. */
    public static List<String> list(String folder) {
        root();
        String f = norm(folder);
        List<String> out = new ArrayList<>();
        for (String k : index.keySet()) if (k.startsWith(f)) out.add(k);
        for (String id : slow()) for (String e : new String[] {".scar", "_local.lua"}) if (("scar/winconditions/" + id + e).startsWith(f)) out.add("scar/winconditions/" + id + e);
        out.sort(null);
        return out;
    }

    /** Text by number ("$60100", "60100") from UA first, then the base game. Plain text comes back as it is. */
    public static String text(String id) {
        if (id == null) return "";
        root();
        String n = id.startsWith("$") ? id.substring(1) : id;
        if (n.isEmpty()) return "";
        for (int i = 0; i < n.length(); i++) if (!Character.isDigit(n.charAt(i))) return id;
        if (n.length() > 9) return id;
        String t = text.get(Integer.parseInt(n));
        if (t == null) t = DowFiles.text("$" + n);
        return t == null ? "" : t;
    }
}
