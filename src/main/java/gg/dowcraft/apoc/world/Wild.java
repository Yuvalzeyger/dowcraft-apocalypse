package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.mixin.GoalAccess;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.BeastEntity;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Minecraft's monsters, wild beasts and roaming daemons take points back for nobody, and go for listening posts and turrets. Other buildings they leave alone. */
public final class Wild {
    private static final double SEE = 36;
    private static final Map<DowState.Point, Float> lost = new HashMap<>();

    private Wild() {}

    public static void clear() { lost.clear(); }

    private static boolean on() { return Match.server() != null && Match.settings().on(WorldOption.WILD); }

    public static boolean wild(LivingEntity e) {
        return e instanceof WarriorEntity w ? w.getCommandTags().contains("apoc_daemon") : e instanceof BeastEntity b ? b.hostile() : e instanceof Monster && !(e instanceof EndermanEntity);
    }

    public static boolean prey(StructureEntity s) { return s.isAlive() && s.built() && (s.part().equals("listening_post") || s.part().equals("turret")); }

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((e, w) -> {
            if (e instanceof PathAwareEntity m && !(e instanceof WarriorEntity) && !(e instanceof StructureEntity) && !(e instanceof VehicleEntity) && wild(m)) ((GoalAccess) m).apoc$goals().add(5, new Raid(m));
        });
    }

    /** Every half second, after the mod's own capture code. */
    public static void capture(ServerWorld w, DowState st) {
        if (!on()) return;
        for (DowState.Point p : st.points) {
            if (p.owner < 0) { lost.remove(p); continue; }
            if (p.pos.getY() < -2000 || !w.isChunkLoaded(p.pos)) continue;
            Box box = new Box(p.pos).expand(5, 3, 5);
            var in = w.getEntitiesByClass(LivingEntity.class, box, LivingEntity::isAlive);
            long bad = in.stream().filter(Wild::wild).count();
            boolean kept = in.stream().anyMatch(e -> !wild(e) && Siege.side(e) == p.owner && !(e instanceof StructureEntity));
            float n = lost.getOrDefault(p, 0f);
            n = kept || bad == 0 ? Math.max(0, n - 0.05f) : n + 0.5f / 25 * Math.min(3, bad);
            if (n >= 1) {
                int was = p.owner;
                p.owner = p.ownerArmy = p.attacker = -1;
                p.progress = 0;
                n = 0;
                DowWorldCalls.updateFlag(w, p);
                for (var q : w.getServer().getPlayerManager().getPlayerList()) if (DowWorld.playerFaction(q) == was) q.sendMessage(Text.literal("Monsters overran your point at x " + p.pos.getX() + ", z " + p.pos.getZ()).formatted(Formatting.RED), false);
            }
            if (n == 0) lost.remove(p); else lost.put(p, n);
        }
    }

    /** Walk to the nearest listening post, turret or held point, and attack what stands there. */
    private static final class Raid extends Goal {
        private final PathAwareEntity me;
        private StructureEntity aim;
        private BlockPos go;
        private int wait;

        Raid(PathAwareEntity m) {
            me = m;
            wait = 40 + m.getRandom().nextInt(200);
            setControls(EnumSet.of(Control.MOVE));
        }

        @Override
        public boolean canStart() {
            if (--wait > 0 || me.getTarget() != null || !on()) return false;
            wait = 200;
            aim = null;
            go = null;
            double best = SEE * SEE;
            for (StructureEntity s : me.getWorld().getEntitiesByClass(StructureEntity.class, me.getBoundingBox().expand(SEE, 12, SEE), Wild::prey)) if (s.squaredDistanceTo(me) < best) { best = s.squaredDistanceTo(me); aim = s; }
            if (aim != null) return true;
            var st = me.getWorld() == Match.server().getOverworld() ? DowWorld.state(Match.server()).points : Outer.points();
            for (DowState.Point p : st) if (p.owner >= 0 && p.pos.getSquaredDistance(me.getPos()) < best) { best = p.pos.getSquaredDistance(me.getPos()); go = p.pos; }
            return go != null;
        }

        @Override
        public void start() {
            if (aim != null && !(me instanceof CreeperEntity)) me.setTarget(aim);
            BlockPos p = aim != null ? aim.getBlockPos() : go;
            me.getNavigation().startMovingTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1);
        }

        @Override
        public boolean shouldContinue() { return me.getTarget() == null && !me.getNavigation().isIdle(); }
    }
}
