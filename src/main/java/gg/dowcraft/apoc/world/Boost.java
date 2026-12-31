package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WorkerEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Yuval, 31 Dec: whatever raises production around itself in UA (the generators' bonus, the Mars Pattern Convoy and the like)
 * also makes the workers near it quicker: Haste and Speed. Level 2, except the generators' bonus: worker upgrade minus one.
 * UA's own production bonus stays as it is. Rule WORK_AURAS.
 */
public final class Boost {
    private Boost() {}

    private static final Set<String> KINDS = Set.of("production_speed_modifier", "garrison_requisition_modifier", "garrison_power_modifier");
    private record Aura(double reach, boolean generator) {}
    private static final Aura NONE = new Aura(0, false);
    private static final Map<String, Aura> auras = new ConcurrentHashMap<>();

    /** What this unit or building gives off, from UA's file: how far, and whether it is only the generators' bonus. */
    private static Aura of(String ebps) {
        return auras.computeIfAbsent(ebps, k -> {
            double far = 0;
            boolean any = false, onlyGenerator = false;
            for (Ability a : Ability.of(k)) {
                if (!a.passive() || a.radius() <= 1 || a.changes().stream().noneMatch(c -> KINDS.contains(c.type()))) continue;
                any = true;
                far = Math.max(far, a.radius());
                onlyGenerator |= a.id().toLowerCase(java.util.Locale.ROOT).contains("generator_bonus");
            }
            return any ? new Aura(Math.min(32, far), onlyGenerator) : NONE;
        });
    }

    /** For the codex and tests: 0 if it gives nothing. */
    public static double reach(String ebps) { return of(ebps).reach; }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        if (!Match.settings().on(WorldOption.WORK_AURAS)) return;
        for (Census.Rec r : new java.util.ArrayList<>(Census.all())) {
            String ebps = r.live instanceof StructureEntity b && r.built && b.row() != null ? b.row().ebps() : r.live instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : null;
            if (ebps == null || !r.live.isAlive() || !(r.live.getWorld() instanceof ServerWorld w)) continue;
            Aura a = of(ebps);
            if (a.reach <= 0) continue;
            int level = a.generator ? Workers.level(r.owner, r.faction) - 1 : 2;
            if (level < 1) continue;
            for (WorkerEntity k : w.getEntitiesByClass(WorkerEntity.class, Box.of(r.live.getPos(), a.reach * 2, 16, a.reach * 2), x -> x.isAlive() && x.faction() == r.faction && x.squaredDistanceTo(r.live) <= a.reach * a.reach)) {
                k.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE, 70, level - 1, true, false, true));
                k.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 70, level - 1, true, false, true));
            }
        }
    }
}
