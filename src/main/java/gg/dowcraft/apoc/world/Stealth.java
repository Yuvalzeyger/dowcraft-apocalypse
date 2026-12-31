package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.kit.Buffs;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.kit.Traits;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * Infiltration (Yuval, 31 Dec): whoever infiltrates in UA is hidden ALL the time. He shows for three seconds when he uses an ability,
 * for one second when he touches an enemy, and for as long as he is inside the sight of an enemy detector: a unit or building
 * with keen sight in UA's files, or a player (the rule "Seeing mines and hidden units" is his range).
 * Hidden means: not drawn, and no enemy soldier, vehicle or turret can pick him as a target. That holds for both sides,
 * so the computer does not know where your infiltrators are, and you do not see its own. Rule INFILTRATION.
 */
public final class Stealth {
    private static final Map<String, Boolean> can = new ConcurrentHashMap<>();
    private static final Map<String, Double> keen = new ConcurrentHashMap<>();
    private static volatile Set<UUID> unseen = Set.of();
    private static final Map<UUID, Long> shown = new HashMap<>(), cloak = new HashMap<>();
    public static int hiddenNow, shownNow;

    private Stealth() {}

    public static void clear() { unseen = Set.of(); shown.clear(); cloak.clear(); }
    public static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.INFILTRATION); }

    /** UA gives this unit an infiltration that is always on. */
    public static boolean infiltrator(String ebps) {
        if (ebps == null) return false;
        return can.computeIfAbsent(ebps, k -> { for (Ability a : Ability.of(k)) if (a.passive() && Cast.fresh(a) == null && a.changes().stream().anyMatch(c -> c.type().startsWith("enable_infiltration") && c.value() > 0)) return true; return false; });
    }

    private static double keen(String ebps) { return ebps == null ? 0 : keen.computeIfAbsent(ebps, k -> { try { return Traits.of(k).keen(); } catch (RuntimeException e) { return 0d; } }); }

    private static String ebps(LivingEntity e) {
        if (e instanceof WarriorEntity w) return w.role() == null ? null : w.role().row().ebps();
        if (e instanceof VehicleEntity v) return v.row() == null ? null : v.row().ebps();
        if (e instanceof StructureEntity s) return s.row() == null ? null : s.row().ebps();
        if (e instanceof WorkerEntity k) return k.worker() == null ? null : k.worker().row().ebps();
        if (e instanceof ServerPlayerEntity p && DowWorld.playerFaction(p) >= 0) { DowData.Role r = DowWorld.playerRole(p); return r == null ? null : r.row().ebps(); }
        return null;
    }

    /** Hidden for a while by something else than his own nature (the Sisters' Servitor from his fourth upgrade). */
    public static void cloak(UUID id, long until) { cloak.put(id, until); }
    /** He used an ability: he shows for three seconds. */
    public static void acted(LivingEntity e) { if (e != null && !e.getWorld().isClient) shown.put(e.getUuid(), e.getWorld().getTime() + 60); }
    /** Hidden right now: nobody of the enemy can pick him as a target. */
    public static boolean unseen(UUID id) { return unseen.contains(id); }

    private record One(LivingEntity e, int side, UUID owner) {}

    /** Twice a second. */
    public static void tick(MinecraftServer s) {
        if (!on()) { if (!unseen.isEmpty()) unseen = Set.of(); return; }
        long now = s.getOverworld().getTime();
        List<One> all = new ArrayList<>(), hidden = new ArrayList<>();
        Map<LivingEntity, Double> eyes = new HashMap<>();
        for (Census.Rec r : Census.all()) {
            if (r.live == null || !r.live.isAlive()) continue;
            One o = new One(r.live, r.faction, r.owner);
            all.add(o);
            String e = ebps(r.live);
            if (r.kind != Census.Kind.BUILDING && r.kind != Census.Kind.VEHICLE && (infiltrator(e) || Buffs.hidden(r.id) || cloak.getOrDefault(r.id, 0L) > now)) hidden.add(o);
            double k = keen(e);
            if (k >= 10) eyes.put(r.live, Math.min(40, k));
        }
        double mine = Match.settings().get(WorldOption.DETECT);
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            int f = DowWorld.playerFaction(p);
            if (f < 0 || !p.isAlive() || p.isSpectator()) continue;
            One o = new One(p, f, p.getUuid());
            all.add(o);
            String e = ebps(p);
            if (infiltrator(e) || Buffs.hidden(p.getUuid())) hidden.add(o);
            double k = Math.max(keen(e) >= 10 ? Math.min(40, keen(e)) : 0, mine * (Match.mul(f, "keen_sight_radius_modifier", "", null) > 1 ? 1.5 : 1));
            if (k > 0) eyes.put(p, k);
        }
        Set<UUID> out = new HashSet<>();
        int seen = 0;
        for (One h : hidden) {
            boolean show = shown.getOrDefault(h.e.getUuid(), 0L) > now;
            if (!show) for (One o : all) {
                if (o.e == h.e || o.e.getWorld() != h.e.getWorld() || o.side == h.side || Teams.allied(o.side, h.side)) continue;
                double d = o.e.squaredDistanceTo(h.e);
                // he touched an enemy: a second in the open
                if (d < 2.6 && !(o.e instanceof StructureEntity)) { shown.put(h.e.getUuid(), now + 20); show = true; break; }
                Double far = eyes.get(o.e);
                if (far != null && d < far * far) { show = true; break; }
            }
            if (show) { seen++; h.e.removeStatusEffect(StatusEffects.INVISIBILITY); continue; }
            out.add(h.e.getUuid());
            h.e.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 30, 0, true, false, false));
        }
        unseen = out;
        hiddenNow = out.size(); shownNow = seen;
        // nobody keeps aiming at what he can no longer see
        if (!out.isEmpty()) for (One o : all) if (o.e instanceof MobEntity m && m.getTarget() != null && out.contains(m.getTarget().getUuid())) { One t = null; for (One x : hidden) if (x.e == m.getTarget()) t = x; if (t != null && t.side != o.side && !Teams.allied(t.side, o.side)) m.setTarget(null); }
        shown.values().removeIf(t -> t < now - 200);
        cloak.values().removeIf(t -> t < now);
    }
}
