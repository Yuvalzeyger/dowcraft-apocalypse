package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.script.Arena;
import gg.dowcraft.entity.WarriorEntity;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;

/**
 * Squad morale. Size and recovery come from UA's squad files. Damage takes heart away; at nothing the squad breaks,
 * and stays broken until it has a third of its morale back.
 */
public final class Morale {
    private static final class State { double left = 1; boolean broken; long hit; WarriorEntity one; }

    private static final Map<String, State> states = new HashMap<>();
    public static boolean on;

    private Morale() {}

    public static void clear() {
        states.clear();
        on = false;
    }

    private static String key(WarriorEntity w) {
        String h = gg.dowcraft.apoc.kit.Leaders.heart(w);
        if (h != null) { String[] x = h.split(":", 3); if (x[2].startsWith("s")) return "s" + x[0] + ":" + x[1] + ":" + x[2].substring(1); }
        return w.squad() > 0 ? "s" + w.faction() + ":" + w.owner() + ":" + w.squad() : "u" + w.getUuid();
    }

    private static double most(String sbp, int faction) {
        Blueprints.Squad s = Blueprints.squad(sbp);
        double m = s == null ? 300 : s.morale();
        return m <= 0 ? 0 : Mods.get(faction, "morale_maximum_squad_modifier", Mods.get(faction, "morale_maximum_player_modifier", m), sbp);
    }

    private static String sbp(WarriorEntity w) {
        return w.baseRole() == null ? "" : Blueprints.squadOf(w.baseRole().row().ebps());
    }

    /** A squad's soldier was hurt. */
    public static void hit(WarriorEntity w, float damage, boolean flame) {
        if (!on || w.boss() || gg.dowcraft.apoc.kit.Buffs.fearless(w.getUuid())) return;
        String name = sbp(w);
        double max = most(name, w.faction());
        if (max <= 0) return;
        State s = states.computeIfAbsent(key(w), k -> new State());
        s.hit = w.getWorld().getTime();
        s.one = w;
        // losing one soldier's whole health costs a 300 point squad about 60% of its heart
        double loss = damage / Math.max(1, w.getMaxHealth()) * 0.6 * (300 / max) * (flame ? 2.5 : 1);
        loss *= Mods.mul(w.faction(), "morale_rangeddamage_received_modifier", name);
        s.left = Math.max(0, s.left - loss);
        if (s.left <= 0 && !s.broken) {
            s.broken = true;
            Speech.heart(w, true);
            if (w.getWorld() instanceof ServerWorld sw) sw.spawnParticles(ParticleTypes.ANGRY_VILLAGER, w.getX(), w.getY() + 2.1, w.getZ(), 4, 0.3, 0.2, 0.3, 0);
        }
    }

    /** Fear itself: UA morale points taken from (or given back to) his squad. */
    public static void shake(WarriorEntity w, double points) {
        if (!on || w.boss() || points == 0 || points > 0 && gg.dowcraft.apoc.kit.Buffs.fearless(w.getUuid())) return;
        String name = sbp(w);
        double max = most(name, w.faction());
        if (max <= 0) return;
        State s = states.computeIfAbsent(key(w), k -> new State());
        if (points > 0) s.hit = w.getWorld().getTime();
        s.left = Math.max(0, Math.min(1, s.left - points / max));
        if (s.left <= 0) s.broken = true; else if (points < 0 && s.left > 0.35) s.broken = false;
    }

    public static double left(WarriorEntity w) { State s = states.get(key(w)); return s == null ? 1 : s.left; }

    private static final java.util.Map<java.util.UUID, Long> looked = new java.util.HashMap<>();

    /** Somebody has a soldier in his sights: his squad's heart and how many they are. */
    public static void look(net.minecraft.server.network.ServerPlayerEntity p, int id) {
        long now = p.getServerWorld().getTime();
        if (now - looked.getOrDefault(p.getUuid(), -99L) < 5 || !(p.getServerWorld().getEntityById(id) instanceof WarriorEntity w) || w.squaredDistanceTo(p) > 90 * 90) return;
        looked.put(p.getUuid(), now);
        net.minecraft.nbt.NbtCompound n = new net.minecraft.nbt.NbtCompound();
        n.putString("t", "look");
        n.putInt("id", id);
        n.putBoolean("has", on && !w.boss() && most(sbp(w), w.faction()) > 0);
        n.putFloat("morale", (float) left(w));
        n.putBoolean("broken", broken(w));
        Census.Rec me = Census.get(w.getUuid());
        int men = 0;
        if (me != null && me.squad > 0) for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && r.squad == me.squad && r.faction == me.faction && java.util.Objects.equals(r.owner, me.owner)) men++;
        n.putInt("men", men);
        gg.dowcraft.apoc.plan.PlanNet.send(p, n);
    }

    /** Hunger wears them down even when nobody shoots at them. */
    static void hungry(WarriorEntity w) { if (on && !w.boss()) states.computeIfAbsent(key(w), k -> new State()).one = w; }

    public static boolean broken(WarriorEntity w) {
        if (!on) return false;
        State s = states.get(key(w));
        return s != null && s.broken;
    }

    /** Once a second: hearts come back, faster away from the fighting. */
    public static void tick(long now) {
        if (!on) return;
        states.values().removeIf(s -> {
            double top = s.one == null ? 1 : Provisions.heart(s.one);
            s.left = s.left > top ? Math.max(top, s.left - 0.02) : Math.min(top, s.left + (now - s.hit > 60 ? 0.08 : 0.02) * (s.one == null ? 1 : Math.max(0, Math.min(6, gg.dowcraft.apoc.kit.Buffs.mul(s.one.getUuid(), "morale_rate_squad_modifier")))));
            if (s.broken && s.left >= 0.35) { s.broken = false; if (s.one != null && s.one.isAlive()) Speech.heart(s.one, false); }
            return s.left >= 1;
        });
    }

    private static State of(Arena.Squad q, boolean make) {
        for (Census.Rec r : q.members()) if (r.live instanceof WarriorEntity w) return make ? states.computeIfAbsent(key(w), k -> new State()) : states.get(key(w));
        return null;
    }

    public static double max(Arena.Squad q) {
        return q.vehicle ? 0 : most(q.sbp, q.side.faction);
    }

    public static double get(Arena.Squad q) {
        State s = of(q, false);
        return s == null ? 1 : s.left;
    }

    public static void set(Arena.Squad q, double part) {
        State s = of(q, true);
        if (s == null) return;
        s.left = Math.max(0, Math.min(1, part));
        s.broken = s.left <= 0 || s.broken && s.left < 0.35;
    }

    public static boolean broken(Arena.Squad q) {
        State s = of(q, false);
        return on && s != null && s.broken;
    }
}
