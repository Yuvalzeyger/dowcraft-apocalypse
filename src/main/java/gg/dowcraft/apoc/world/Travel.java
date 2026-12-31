package gg.dowcraft.apoc.world;

import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;

/** Fast travel between your side's Headquarters. Troops standing with you come along. */
public final class Travel {
    private static final Map<UUID, Long> last = new HashMap<>();

    private Travel() {}

    public static List<BlockPos> stops(ServerPlayerEntity p) {
        LinkedHashSet<BlockPos> l = new LinkedHashSet<>();
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice me = st.choices.get(p.getUuid());
        if (me != null) l.addAll(me.bases);
        st.choices.forEach((id, c) -> { if (DowWorld.sameBase(p, id)) l.addAll(c.bases); });
        if (me != null) l.addAll(Villages.gates(me.faction));
        return new ArrayList<>(l);
    }

    /** Whether the Headquarters at this spot stands in the Nether. */
    private static boolean below(BlockPos b) { for (Census.Rec r : Census.all()) if (r.hell && r.kind == Census.Kind.BUILDING && Math.hypot(r.x - b.getX(), r.z - b.getZ()) < 14) return true; return false; }

    /** Goes there, or says why not. null = done. */
    public static String go(ServerPlayerEntity p, BlockPos to) {
        List<BlockPos> all = stops(p), gates = Outer.webway(DowWorld.playerFaction(p));
        ServerWorld hell = p.getServer().getWorld(net.minecraft.world.World.NETHER);
        ServerWorld from = p.getServerWorld(), over = p.getServer().getOverworld(), end = p.getServer().getWorld(net.minecraft.world.World.END);
        boolean out = gates.contains(to);
        if (!out && !all.contains(to)) return "That place is gone.";
        boolean down = !out && below(to);
        if (from != over && from != end && from != hell) return "You can travel from the Overworld and, by the webway, from the End.";
        if (from == end) all = gates; else all = all.stream().filter(b -> below(b) == (from == hell)).toList();
        ServerWorld w = from;
        if (!p.isCreative()) {
            if (all.stream().noneMatch(b -> b.isWithinDistance(p.getBlockPos(), 24))) return (from == end ? "Stand by a webway gate you hold." : "Stand by one of your Headquarters to travel.");
            for (Census.Rec r : Census.all()) if (r.live != null && r.owner == null && r.kind != Census.Kind.BUILDING && r.kind != Census.Kind.WORKER && r.live.getWorld() == w && r.live.squaredDistanceTo(p) < 30 * 30) return "You can't leave while enemies are close.";
            long wait = last.getOrDefault(p.getUuid(), -1000L) + 200 - w.getTime();
            if (wait > 0 && wait <= 200) return "Ready again in " + (wait / 20 + 1) + " seconds.";
        }
        List<WarriorEntity> with = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(12, 6, 12), e -> p.getUuid().equals(e.owner()));
        last.put(p.getUuid(), w.getTime());
        w.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.6f, 0.7f);
        w = out ? end : down ? hell : over;
        w.getChunk(to);
        BlockPos at = DowWorld.surface(w, to.getX() + 12, to.getZ());
        p.stopRiding();
        p.teleport(w, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90, 0);
        int i = 0;
        for (WarriorEntity e : with) {
            BlockPos q = DowWorld.surface(w, at.getX() + 2 + i % 4, at.getZ() - 3 + i / 4);
            if (w != from) { e.teleport(w, q.getX() + 0.5, q.getY(), q.getZ() + 0.5, java.util.Set.of(), 90, 0); i++; continue; }
            e.refreshPositionAndAngles(q.getX() + 0.5, q.getY(), q.getZ() + 0.5, 90, 0);
            e.getNavigation().stop();
            i++;
        }
        w.spawnParticles(ParticleTypes.PORTAL, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 60, 1, 1, 1, 0.2);
        w.playSound(null, at, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.6f, 0.9f);
        return null;
    }
}
