package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.net.Payloads;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** When UA's units speak. As in UA, answers to orders are for the player who gave them, shouts of battle for everyone near. */
public final class Speech {
    private record Line(long at, String event) {}
    private static final Map<UUID, Line> last = new HashMap<>();

    private Speech() {}

    public static void clear() { last.clear(); holders.clear(); busy.clear(); takers.clear(); }

    private static UUID owner(Entity e) { return e instanceof WarriorEntity w ? w.owner() : e instanceof VehicleEntity v ? v.owner() : null; }

    private static int side(Entity e) { return e instanceof WarriorEntity w ? w.faction() : e instanceof VehicleEntity v ? v.faction() : -1; }

    /** May this one be heard by that player at all? */
    public static boolean heard(Entity e, ServerPlayerEntity p) {
        int how = (int) Match.settings().get(WorldOption.VOICES);
        return how == 2 || how == 1 && side(e) == gg.dowcraft.world.DowWorld.playerFaction(p);
    }

    /** One of the picked men answers, not all of them. */
    public static void answer(Entity e, String event) {
        UUID o = owner(e);
        if (o == null || !(e.getWorld() instanceof ServerWorld w) || !(w.getPlayerByUuid(o) instanceof ServerPlayerEntity p) || !heard(e, p)) return;
        long now = w.getTime();
        Line l = last.get(o);
        if (l != null && now >= l.at && now - l.at < (l.event.equals(event) ? 30 : 6) || p.squaredDistanceTo(e) > 64 * 64) return;
        last.put(o, new Line(now, event));
        ServerPlayNetworking.send(p, new Payloads.Voice(e.getId(), event));
    }

    /** Everybody near hears it. */
    public static void shout(Entity e, String event) { gg.dowcraft.world.Voices.say(e, event); }

    private static final Map<Long, Integer> holders = new HashMap<>();

    /** A point changed hands: one of the men on it says so to his own side. */
    static void points(ServerWorld w, gg.dowcraft.world.DowState st) {
        for (var p : st.points) {
            Integer was = holders.put(p.pos.asLong(), p.owner);
            if (was == null || was == p.owner || p.owner < 0) continue;
            for (WarriorEntity m : w.getEntitiesByClass(WarriorEntity.class, new net.minecraft.util.math.Box(p.pos).expand(14), x -> x.faction() == p.owner && x.owner() != null)) { answer(m, "capturing"); break; }
        }
    }

    private static final Map<UUID, Boolean> busy = new HashMap<>();
    private static final Map<Long, Integer> takers = new HashMap<>();

    /** Once a second: your men call out what they see ("spotting") when they find an enemy after a quiet time, and say so when they start on a point ("capture"). */
    static void watch(ServerWorld w, gg.dowcraft.world.DowState st) {
        for (Census.Rec r : Census.all()) {
            if (r.owner == null || !(r.live instanceof net.minecraft.entity.mob.MobEntity m) || !m.isAlive() || m.getWorld() != w) continue;
            boolean has = m.getTarget() != null && m.getTarget().isAlive();
            Boolean was = busy.put(r.id, has);
            if (has && was != null && !was) { Line l = last.get(r.owner); if (l == null || w.getTime() - l.at > 160) answer(m, "spotting"); }
        }
        if (busy.size() > 4000) busy.clear();
        for (var p : st.points) {
            Integer was = takers.put(p.pos.asLong(), p.attacker);
            if (was == null || was == p.attacker || p.attacker < 0) continue;
            for (WarriorEntity m : w.getEntitiesByClass(WarriorEntity.class, new net.minecraft.util.math.Box(p.pos).expand(14), x -> x.faction() == p.attacker && x.owner() != null)) { answer(m, "capture"); break; }
        }
    }

    /** His squad's heart breaks, or comes back. */
    static void heart(WarriorEntity m, boolean broken) { shout(m, broken ? "morale" : "morale_restored"); }
}
