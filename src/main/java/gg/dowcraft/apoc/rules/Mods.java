package gg.dowcraft.apoc.rules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dawn of War's modifiers: small changes to a value ("health x 0.33", "income x 2") that scripts put on a player.
 * One list per army (by race number). Everything that asks for a changed value goes through here.
 */
public final class Mods {
    public static final int ADD = 0, MULTIPLY = 1, ENABLE = 2;

    public record Mod(int id, int faction, String type, int usage, boolean exclusive, double value, String target) {}

    private static final class Sum {
        double add = 0, mul = 1;
        boolean on;
        final List<Mod> list = new ArrayList<>(1);

        void redo() {
            add = 0;
            mul = 1;
            on = false;
            Mod best = null;
            for (Mod m : list) {
                if (m.exclusive()) {
                    if (best == null || Math.abs(m.value() - 1) > Math.abs(best.value() - 1)) best = m;
                } else put(m);
            }
            if (best != null) put(best);
        }

        void put(Mod m) {
            if (m.usage() == ADD) add += m.value();
            else if (m.usage() == MULTIPLY) mul *= m.value();
            else on |= m.value() > 0;
        }
    }

    private static final Map<String, Map<String, Sum>> sums = new HashMap<>();
    private static final Map<Integer, Mod> byId = new HashMap<>();
    private static final Map<Integer, Set<String>> banned = new HashMap<>();
    private static int next = 1;
    /** Goes up whenever anything changes, so others know to look again. */
    public static volatile int version;

    private Mods() {}

    public static synchronized void clear() {
        sums.clear();
        byId.clear();
        banned.clear();
        version++;
    }

    public static synchronized int apply(int faction, String type, int usage, boolean exclusive, double value, String target) {
        Mod m = new Mod(next++, faction, type, usage, exclusive, value, target == null ? "" : target.toLowerCase());
        byId.put(m.id(), m);
        Sum s = sums.computeIfAbsent(faction + "|" + type, k -> new HashMap<>()).computeIfAbsent(m.target(), k -> new Sum());
        s.list.add(m);
        s.redo();
        version++;
        return m.id();
    }

    public static synchronized void remove(int id) {
        Mod m = byId.remove(id);
        if (m == null) return;
        Map<String, Sum> t = sums.get(m.faction() + "|" + m.type());
        Sum s = t == null ? null : t.get(m.target());
        if (s != null && s.list.remove(m)) s.redo();
        version++;
    }

    public static synchronized boolean has(int id) {
        return byId.containsKey(id);
    }

    /** base, plus every addition, times every multiplier, for the whole army ("") and for each of the given names. */
    public static synchronized double get(int faction, String type, double base, String... targets) {
        Map<String, Sum> t = sums.get(faction + "|" + type);
        if (t == null) return base;
        double add = 0, mul = 1;
        Sum all = t.get("");
        if (all != null) { add += all.add; mul *= all.mul; }
        for (String n : targets) {
            if (n == null || n.isEmpty()) continue;
            Sum s = t.get(n);
            if (s != null) { add += s.add; mul *= s.mul; }
        }
        return (base + add) * mul;
    }

    public static double mul(int faction, String type, String... targets) {
        return get(faction, type, 1, targets);
    }

    public static synchronized boolean on(int faction, String type, String... targets) {
        Map<String, Sum> t = sums.get(faction + "|" + type);
        if (t == null) return false;
        if (t.containsKey("") && t.get("").on) return true;
        for (String n : targets) if (t.containsKey(n) && t.get(n).on) return true;
        return false;
    }

    public static synchronized Set<String> types() {
        Set<String> s = new HashSet<>();
        for (Mod m : byId.values()) s.add(m.type());
        return s;
    }

    public static synchronized List<Mod> list() {
        return new ArrayList<>(byId.values());
    }

    // ---- what an army isn't allowed to use. Names are "squad:x", "building:x", "addon:x", "research:x", "ability:x", "weapon:x"

    public static synchronized void ban(int faction, String what, boolean ban) {
        Set<String> s = banned.computeIfAbsent(faction, k -> new HashSet<>());
        if (ban) s.add(what); else s.remove(what);
        version++;
    }

    public static synchronized boolean banned(int faction, String what) {
        Set<String> s = banned.get(faction);
        return s != null && s.contains(what);
    }

    public static synchronized Set<String> bans(int faction) {
        return new HashSet<>(banned.getOrDefault(faction, Set.of()));
    }
}
