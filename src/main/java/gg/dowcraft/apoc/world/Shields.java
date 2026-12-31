package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;

/** Void shields: every titan that has UA's "Void Shields" ability carries a second skin. It takes the hits first; beaten down, it stays down for the ability's recharge time; left alone, it fills again. */
public final class Shields {
    private static final class State { double left = -1; long hit, down; }
    private static final Map<UUID, State> all = new HashMap<>();
    private static final Map<String, Float> known = new HashMap<>();
    /** Share of the titan's health that the shield holds: UA doesn't say, mine. */
    private static final double SHARE = 0.25;

    private Shields() {}

    public static void clear() { all.clear(); }

    public static boolean on() { return Match.settings().on(WorldOption.VOID_SHIELDS); }

    private static String ebps(LivingEntity e) { return e instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : e instanceof WarriorEntity w && w.baseRole() != null ? w.baseRole().row().ebps() : null; }

    /** Seconds a beaten shield stays down; 0: no shield. */
    public static float has(String ebps) {
        if (ebps == null) return 0;
        return known.computeIfAbsent(ebps, k -> { for (Ability a : Ability.of(k)) if (a.id().toLowerCase().contains("titan_shield")) return Math.max(5, a.recharge()); return 0f; });
    }

    /** Part of the shield that is left, 0 to 1; -1: has none. */
    public static float part(LivingEntity e) {
        if (!on() || has(ebps(e)) <= 0) return -1;
        State s = all.get(e.getUuid());
        return s == null || s.left < 0 ? 1 : (float) (s.left / Math.max(1, e.getMaxHealth() * SHARE));
    }

    /** A hit on its way to the hull: what the shield lets through. */
    public static float take(LivingEntity e, float n) {
        if (n <= 0 || !on() || !(e.getWorld() instanceof ServerWorld w)) return n;
        float wait = has(ebps(e));
        if (wait <= 0) return n;
        State s = all.computeIfAbsent(e.getUuid(), k -> new State());
        double max = e.getMaxHealth() * SHARE;
        if (s.left < 0) s.left = max;
        long now = w.getTime();
        s.hit = now;
        if (now < s.down || s.left <= 0) return n;
        double held = Math.min(s.left, n);
        s.left -= held;
        double r = Math.max(1.5, e.getWidth() * 0.7), h = e.getHeight();
        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, e.getX(), e.getY() + h / 2, e.getZ(), 14, r, h / 2.5, r, 0.02);
        if (s.left <= 0) {
            s.down = now + (long) (wait * 20);
            w.spawnParticles(ParticleTypes.FLASH, e.getX(), e.getY() + h / 2, e.getZ(), 3, r / 2, h / 4, r / 2, 0);
            w.playSound(null, e.getBlockPos(), SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.HOSTILE, 6f, 0.6f);
        } else if (now % 4 == 0) w.playSound(null, e.getBlockPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.HOSTILE, 3f, 0.5f);
        return (float) (n - held);
    }

    /** Once a second: ten quiet seconds, then it fills in twenty. */
    public static void tick(ServerWorld w) {
        long now = w.getTime();
        all.entrySet().removeIf(en -> {
            State s = en.getValue();
            if (!(w.getEntity(en.getKey()) instanceof LivingEntity e) || !e.isAlive()) return now - s.hit > 1200;
            double max = e.getMaxHealth() * SHARE;
            if (now >= s.down && now - s.hit > 200 && s.left < max) {
                if (s.left <= 0) w.playSound(null, e.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 6f, 0.8f);
                s.left = Math.min(max, Math.max(0, s.left) + max / 20);
            }
            return false;
        });
    }

    /** UA's "Titanic Shield Boost" of the big generators: every void shield of the side is whole again at once. */
    public static int boost(ServerWorld w, int side) {
        int n = 0;
        for (Census.Rec r : Census.all()) if (r.faction == side && r.live != null && r.live.isAlive() && has(ebps(r.live)) > 0) {
            State s = all.computeIfAbsent(r.id, k -> new State());
            s.left = r.live.getMaxHealth() * SHARE; s.down = 0; n++;
            w.spawnParticles(ParticleTypes.END_ROD, r.live.getX(), r.live.getY() + r.live.getHeight() / 2, r.live.getZ(), 40, r.live.getWidth() * 0.7, r.live.getHeight() / 2.5, r.live.getWidth() * 0.7, 0.01);
        }
        return n;
    }
}
