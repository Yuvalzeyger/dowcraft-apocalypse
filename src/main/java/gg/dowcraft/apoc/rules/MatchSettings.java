package gg.dowcraft.apoc.rules;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** The rules chosen for a world: UA rules by name, plus the world options. */
public final class MatchSettings {
    public final Set<String> rules = new LinkedHashSet<>();
    public final Map<WorldOption, Double> options = new EnumMap<>(WorldOption.class);

    public double get(WorldOption o) {
        return options.getOrDefault(o, o.normal);
    }

    /** How many times slower the war goes. */
    public double pace() { return new double[] {1, 2, 5, 10}[(int) Math.max(0, Math.min(3, get(WorldOption.PACE)))]; }

    /** The value with the pace of the war worked in. */
    public double eff(WorldOption o) {
        double v = get(o), p = pace();
        return switch (o) {
            // UA's rule "Instant everything" only reaches what is built by a builder at work; here it means what it says
            case SLOW_BUILD -> rules.contains("zzz_dev_instant") ? 0.0001 : v * p;
            case SLOW_RESEARCH -> rules.contains("zzz_dev_instant") ? 0 : v * p;
            case INCOME, SPECIAL -> on(WorldOption.PACE_INCOME) ? v / p : v;
            default -> v;
        };
    }

    public boolean on(WorldOption o) {
        return get(o) > 0;
    }

    public void set(WorldOption o, double v) {
        options.put(o, o.clamp(v));
    }

    /** A world made before this add-on keeps playing as it did. */
    public static MatchSettings forOldWorld() {
        MatchSettings s = new MatchSettings();
        for (WorldOption o : WorldOption.values()) s.options.put(o, o.old);
        return s;
    }

    public MatchSettings copy() {
        return read(write().toString());
    }

    public JsonObject write() {
        JsonObject o = new JsonObject();
        JsonArray r = new JsonArray();
        rules.forEach(r::add);
        o.add("rules", r);
        JsonObject w = new JsonObject();
        options.forEach((k, v) -> w.addProperty(k.name().toLowerCase(), v));
        o.add("world", w);
        return o;
    }

    public static MatchSettings read(String json) {
        try {
            return read(JsonParser.parseString(json).getAsJsonObject());
        } catch (RuntimeException e) {
            return new MatchSettings();
        }
    }

    public static MatchSettings read(JsonObject o) {
        MatchSettings s = new MatchSettings();
        if (o == null) return s;
        if (o.has("rules")) for (JsonElement e : o.getAsJsonArray("rules")) s.rules.add(e.getAsString());
        if (o.has("world")) {
            JsonObject w = o.getAsJsonObject("world");
            for (WorldOption k : WorldOption.values()) {
                String n = k.name().toLowerCase();
                if (w.has(n)) s.set(k, w.get(n).getAsDouble());
            }
        }
        return s;
    }

    /** Ready-made sets of world options. */
    public enum Preset {
        SKIRMISH("Skirmish", 90, 0, 1, 0),
        STANDARD("Standard", 300, 0, 1, 0),
        WAR("Long war", 1500, 1, 1, 0),
        CAMPAIGN("Campaign", 6000, 2, 1.5, 0),
        EMPIRE("Empires", 20000, 3, 2, 2),
        SLOW("Slow empire", 1200, 1, 0.75, 0);

        public final String title;
        final double distance, expand, growth, spread;

        Preset(String title, double distance, double expand, double growth, double spread) {
            this.title = title;
            this.distance = distance;
            this.expand = expand;
            this.growth = growth;
            this.spread = spread;
        }

        /** The rules of a slow start: explore, gather, build, and grow an empire bit by bit. */
        public static final java.util.List<String> SLOW_RULES = java.util.List.of("slow_bare_start", "slow_poor_land", "slow_hard_labour", "slow_long_drills", "slow_small_warbands", "slow_mouths_to_feed", "slow_ages_of_war", "slow_rising_threat", "slow_build_an_empire");

        public void apply(MatchSettings s) {
            s.rules.removeAll(SLOW_RULES);
            if (this == SLOW) s.rules.addAll(SLOW_RULES);
            s.set(WorldOption.PEACE, this == SLOW ? 20 : 0);
            s.set(WorldOption.DISTANCE, distance);
            s.set(WorldOption.POINT_DENSITY, 3);
            s.set(WorldOption.EXPANSION, expand);
            s.set(WorldOption.ENEMY_GROWTH, growth);
            s.set(WorldOption.POINT_SPREAD, spread);
            s.set(WorldOption.ENEMY_BUILDINGS, this == EMPIRE ? 18 : this == CAMPAIGN ? 14 : 9);
        }
    }
}
