package gg.dowcraft.apoc.kit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;

/** What abilities change on single soldiers for a while. The same ability twice renews itself, two different ones add up. */
public final class Buffs {
    private record Buff(int how, double value, long until) {}

    private static final Map<UUID, Map<String, Map<String, Buff>>> all = new HashMap<>();
    private static long clock;

    private Buffs() {}

    public static synchronized void clear() { all.clear(); }

    public static synchronized void put(UUID who, String from, String type, int how, double value, long until) {
        all.computeIfAbsent(who, k -> new HashMap<>()).computeIfAbsent(type, k -> new HashMap<>()).put(from, new Buff(how, value, until));
    }

    public static synchronized void drop(UUID who, String from) { Map<String, Map<String, Buff>> m = all.get(who); if (m != null) m.values().forEach(x -> x.remove(from)); }

    public static synchronized void tick(long now) {
        clock = now;
        all.values().removeIf(m -> { m.values().removeIf(x -> { x.values().removeIf(b -> b.until < now || b.until > now + 200000); return x.isEmpty(); }); return m.isEmpty(); });
    }

    public static synchronized boolean any(UUID who) { return all.containsKey(who); }
    static void now(long t) { clock = t; }

    private static synchronized double sum(UUID who, String type, int how) {
        double n = how == 1 ? 1 : 0;
        Map<String, Map<String, Buff>> m = who == null ? null : all.get(who);
        Map<String, Buff> x = m == null ? null : m.get(type);
        if (x == null) return n;
        for (Buff b : x.values()) {
            if (b.until < clock || b.how != how) continue;
            if (how == 1) n *= b.value; else if (how == 0) n += b.value; else if (Math.abs(b.value) > Math.abs(n)) n = b.value;
        }
        return n;
    }

    public static double mul(UUID who, String type) { return all.isEmpty() ? 1 : Math.max(0.05, Math.min(6, sum(who, type, 1))); }
    public static double add(UUID who, String type) { return all.isEmpty() ? 0 : sum(who, type, 0); }
    /** Above nothing: switched on. Below: switched off. */
    public static double flag(UUID who, String type) { return all.isEmpty() ? 0 : sum(who, type, 2); }

    public static boolean stuck(UUID who) { return flag(who, "enable_movement") < 0; }
    public static boolean mute(UUID who) { return flag(who, "enable_abilities") < 0; }
    public static boolean unarmed(UUID who, boolean ranged) { return flag(who, "enable_general_combat") < 0 || flag(who, ranged ? "enable_shooting" : "enable_melee") < 0; }
    public static boolean hidden(UUID who) { return flag(who, "enable_infiltration_veil_of_darkness") > 0 || flag(who, "enable_infiltration") > 0; }
    public static boolean mad(UUID who) { return flag(who, "enable_attack_allies") > 0 || flag(who, "lose_control") > 0; }

    /** How much of a hit gets through what protects him. */
    public static double ward(LivingEntity v, boolean ranged) {
        UUID id = v.getUuid();
        double n = mul(id, ranged ? "health_rangedamage_received_1_modifier" : "health_meleedamage_received_modifier"), a = mul(id, "armour_modifier") + add(id, "armour_modifier") / 100;
        return a > 0 ? n / a : n;
    }

    /** The untouchable take nothing, and those who can't die keep their last breath. */
    public static float keep(LivingEntity v, float n) {
        if (all.isEmpty()) return n;
        if (flag(v.getUuid(), "enable_health_damage") < 0) return 0;
        if (flag(v.getUuid(), "enable_death") < 0) return Math.min(n, Math.max(0, v.getHealth() - 1));
        return n;
    }
}
