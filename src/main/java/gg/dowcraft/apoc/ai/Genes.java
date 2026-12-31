package gg.dowcraft.apoc.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.apoc.Apocalypse;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.fabricmc.loader.api.FabricLoader;

/**
 * What the enemy commanders have learnt, for all worlds. Every race keeps a handful of characters: how bold, greedy, sly and patient a commander is.
 * A match picks one and changes it a little; those who do well live on. Next to that, every race remembers how each of its tricks went against people.
 */
public final class Genes {
    /** 1 is what UA's Apex AI does. */
    public static final String[] NAMES = {"bold", "greedy", "sly", "patient", "tanks", "builder"};
    private static final double[] LOW = {0.6, 0.5, 0.3, 0.6, 0.4, 0.4}, HIGH = {1.7, 2.5, 3, 1.8, 2.5, 2.5};
    private static final int POOL = 8;
    /** How each race fights in the stories: bold, greedy, sly, patient, tanks, builder. A race's first commander is like this. */
    private static final Map<String, double[]> RACE = Map.ofEntries(
        Map.entry("orks", new double[] {1.5, 1.4, 0.5, 0.6, 1.2, 0.6}), Map.entry("eldar", new double[] {0.9, 0.9, 2.2, 1.4, 0.7, 0.6}),
        Map.entry("dark_eldar", new double[] {1.1, 0.8, 2.6, 0.8, 0.7, 0.4}), Map.entry("space_marines", new double[] {1.2, 0.9, 1, 1, 1, 0.9}),
        Map.entry("chaos", new double[] {1.4, 1.1, 1.1, 0.8, 1, 0.7}), Map.entry("guard", new double[] {0.7, 1.1, 0.5, 1.5, 1.7, 2}),
        Map.entry("necrons", new double[] {0.9, 1.2, 0.4, 1.8, 1.1, 1.1}), Map.entry("tau", new double[] {0.7, 1.5, 1.4, 1.3, 1.5, 1.2}),
        Map.entry("sisters", new double[] {1.3, 0.9, 0.5, 0.9, 0.9, 1.1}), Map.entry("tyranids", new double[] {1.6, 2, 1.3, 0.6, 0.6, 0.4}),
        Map.entry("daemons", new double[] {1.6, 0.9, 1.4, 0.7, 0.6, 0.4}), Map.entry("inquisition", new double[] {1.1, 0.7, 1.6, 1.3, 0.8, 1.1}));

    private static One first(String race) { One o = new One(); double[] g = RACE.get(race); if (g != null) System.arraycopy(g, 0, o.g, 0, g.length); return o; }

    public static final class One {
        public final double[] g = {1, 1, 1, 1, 1, 1};
        /** How it did, 1 is average, and over how many matches. */
        public double fit = 1;
        public int n;
        public double bold() { return g[0]; }
        public double greedy() { return g[1]; }
        public double sly() { return g[2]; }
        public double patient() { return g[3]; }
        public double tanks() { return g[4]; }
        public double builder() { return g[5]; }
        One copy() { One o = new One(); System.arraycopy(g, 0, o.g, 0, g.length); o.fit = fit; o.n = 0; return o; }
        /** In words, for people who ask. */
        public String words() {
            List<String> l = new ArrayList<>();
            String[][] w = {{"careful", "bold"}, {"modest", "greedy for land"}, {"straightforward", "sly"}, {"hasty", "patient"}, {"infantry first", "tanks first"}, {"few defences", "a fort builder"}};
            for (int i = 0; i < g.length; i++) { double m = g[i]; if (m < 0.8) l.add(w[i][0]); else if (m > 1.25) l.add(w[i][1]); }
            return l.isEmpty() ? "by the book" : String.join(", ", l);
        }
    }

    static final class Lesson { double n, mean; }

    private static final Map<String, List<One>> pools = new HashMap<>();
    private static final Map<String, Lesson> lessons = new HashMap<>();
    private static final Map<String, List<String>> notes = new HashMap<>();
    private static final Random rnd = new Random();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static boolean loaded, changed;

    private Genes() {}

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-memory.json"); }

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        // what came with the mod first, then what this computer learnt
        try (var in = Genes.class.getResourceAsStream("/apoc_memory.json")) { if (in != null) read(new InputStreamReader(in, StandardCharsets.UTF_8)); } catch (Exception e) { Apocalypse.LOG.warn("Memory of the mod: {}", e.toString()); }
        if (Files.exists(file())) try (Reader r = Files.newBufferedReader(file())) { read(r); } catch (Exception e) { Apocalypse.LOG.warn("Can't read the commanders' memory, starting over: {}", e.toString()); }
    }

    private static void read(Reader r) {
        JsonObject o = GSON.fromJson(r, JsonObject.class);
        if (o == null) return;
        if (o.has("characters")) for (var e : o.getAsJsonObject("characters").entrySet()) {
            List<One> l = new ArrayList<>();
            for (JsonElement x : e.getValue().getAsJsonArray()) {
                JsonObject j = x.getAsJsonObject();
                One g = new One();
                for (int i = 0; i < NAMES.length; i++) if (j.has(NAMES[i])) g.g[i] = Math.max(LOW[i], Math.min(HIGH[i], j.get(NAMES[i]).getAsDouble()));
                g.fit = j.get("score").getAsDouble();
                g.n = j.get("matches").getAsInt();
                l.add(g);
            }
            if (!l.isEmpty()) pools.put(e.getKey(), l);
        }
        if (o.has("tricks")) for (var e : o.getAsJsonObject("tricks").entrySet()) {
            Lesson l = new Lesson();
            l.n = e.getValue().getAsJsonObject().get("tries").getAsDouble();
            l.mean = e.getValue().getAsJsonObject().get("score").getAsDouble();
            lessons.put(e.getKey(), l);
        }
        if (o.has("notes")) for (var e : o.getAsJsonObject("notes").entrySet()) { List<String> l = new ArrayList<>(); e.getValue().getAsJsonArray().forEach(x -> l.add(x.getAsString())); notes.put(e.getKey(), l); }
    }

    public static synchronized void save() {
        if (!changed) return;
        changed = false;
        JsonObject o = new JsonObject(), c = new JsonObject(), t = new JsonObject(), m = new JsonObject();
        pools.forEach((race, l) -> {
            JsonArray a = new JsonArray();
            for (One g : l) {
                JsonObject j = new JsonObject();
                for (int i = 0; i < NAMES.length; i++) j.addProperty(NAMES[i], Math.round(g.g[i] * 1000) / 1000.0);
                j.addProperty("score", Math.round(g.fit * 1000) / 1000.0);
                j.addProperty("matches", g.n);
                a.add(j);
            }
            c.add(race, a);
        });
        lessons.forEach((k, l) -> { JsonObject j = new JsonObject(); j.addProperty("tries", Math.round(l.n * 100) / 100.0); j.addProperty("score", Math.round(l.mean * 1000) / 1000.0); t.add(k, j); });
        notes.forEach((k, l) -> { JsonArray a = new JsonArray(); l.forEach(a::add); m.add(k, a); });
        o.addProperty("about", "What enemy commanders learnt in all your worlds. Delete this file and they forget it.");
        o.add("characters", c);
        o.add("tricks", t);
        o.add("notes", m);
        try { Files.createDirectories(file().getParent()); Path q = file().resolveSibling(file().getFileName() + ".new"); Files.writeString(q, GSON.toJson(o)); Files.move(q, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        catch (Exception e) { Apocalypse.LOG.warn("Can't save the commanders' memory: {}", e.toString()); }
    }

    /** A character for a new match: usually a child of one that did well. */
    public static synchronized One born(String race) {
        load();
        List<One> l = pools.computeIfAbsent(race, k -> new ArrayList<>(List.of(first(race))));
        One a = l.get(rnd.nextInt(l.size())), b = l.get(rnd.nextInt(l.size())), c = l.get(rnd.nextInt(l.size()));
        One best = a.fit >= b.fit ? a : b, other = best == a ? b : a;
        One child = (best.fit >= c.fit ? best : c).copy();
        for (int i = 0; i < child.g.length; i++) {
            if (rnd.nextInt(4) == 0) child.g[i] = other.g[i];
            child.g[i] = Math.max(LOW[i], Math.min(HIGH[i], child.g[i] * Math.exp(rnd.nextGaussian() * 0.18)));
        }
        return child;
    }

    /** How a match went for this character: 1 is as well as the others. */
    public static synchronized void judge(String race, One g, double score) {
        load();
        List<One> l = pools.computeIfAbsent(race, k -> new ArrayList<>());
        g.fit = (g.fit * g.n + score) / (g.n + 1);
        g.n++;
        if (!l.contains(g)) l.add(g);
        l.removeIf(x -> x.n == 0); // the untried first one has done its job
        // the worst goes, and old glory fades so that new ideas get a chance
        for (One x : l) if (x != g) x.fit = 1 + (x.fit - 1) * 0.985;
        while (l.size() > POOL) l.remove(l.stream().min(java.util.Comparator.comparingDouble(x -> x.fit)).orElse(l.get(0)));
        changed = true;
    }

    // ---- tricks

    /** What a trick brought: destroyed minus lost, against what was sent. 0 is even. */
    public static synchronized void learn(String race, String trick, double score) {
        load();
        Lesson l = lessons.computeIfAbsent(race + "/" + trick, k -> new Lesson());
        l.n = Math.min(12, l.n) + 1; // people change, so the last dozen counts most
        l.mean += (Math.max(-1, Math.min(2, score)) - l.mean) / l.n;
        changed = true;
    }

    /** One of these tricks: the good ones more often, the ones nobody tried yet now and then. */
    public static synchronized String pick(String race, List<String> can, double sly, boolean learns) {
        load();
        if (can.isEmpty()) return "front";
        double all = 1;
        for (String t : can) { Lesson l = lessons.get(race + "/" + t); if (l != null) all += l.n; }
        double[] w = new double[can.size()];
        double sum = 0;
        for (int i = 0; i < w.length; i++) {
            Lesson l = lessons.get(race + "/" + can.get(i));
            double n = l == null || !learns ? 0 : l.n, m = l == null || !learns ? 0.2 : l.mean;
            w[i] = Math.exp((m + 0.45 * Math.sqrt(Math.log(all + 1) / (n + 1))) / 0.4) * (can.get(i).equals("front") ? 1 : sly);
            sum += w[i];
        }
        double r = rnd.nextDouble() * sum;
        for (int i = 0; i < w.length; i++) if ((r -= w[i]) <= 0) return can.get(i);
        return can.get(can.size() - 1);
    }

    /** What a race remembers, in one line, for people and for the language model. */
    public static synchronized String memory(String race) {
        load();
        List<String> l = new ArrayList<>();
        lessons.forEach((k, v) -> { if (k.startsWith(race + "/") && v.n >= 1) l.add(k.substring(race.length() + 1) + (v.mean > 0.35 ? " works" : v.mean > -0.1 ? " is even" : " fails") + " (" + Math.round(v.n) + "x)"); });
        return l.isEmpty() ? "nothing yet" : String.join(", ", l);
    }

    public static synchronized List<String> notes(String race) { load(); return List.copyOf(notes.getOrDefault(race, List.of())); }

    public static synchronized void note(String race, String s) {
        load();
        if (s == null || s.isBlank()) return;
        List<String> l = notes.computeIfAbsent(race, k -> new ArrayList<>());
        String one = s.strip().replaceAll("\\s+", " ");
        one = one.length() > 160 ? one.substring(0, 160) : one;
        if (l.contains(one)) return;
        l.add(one);
        while (l.size() > 6) l.remove(0);
        changed = true;
    }
}
