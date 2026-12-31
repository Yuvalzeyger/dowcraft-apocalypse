package gg.dowcraft.apoc.plan;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.RepairGoal;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowWorld;
import java.util.EnumSet;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

/** A builder works through a plan one block at a time. The army's own buildings and repairs come first. */
public final class PlanGoal extends Goal {
    private final WorkerEntity me;
    private Plan plan;
    private BlockPos at;
    private int wait, stuck, ticks;
    private float left;

    /** Every second builder keeps to the plans while the others put up the army's own buildings. */
    private final boolean split;

    public PlanGoal(WorkerEntity me, boolean split) {
        this.me = me;
        this.split = split;
        setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private boolean busy() {
        boolean sites = me.getWorld() instanceof ServerWorld w && !DowWorld.sites(w, me.siteKey()).isEmpty();
        return split ? !sites || me.getId() % 2 == 0 : sites;
    }

    @Override
    public boolean canStart() {
        if (--wait > 0) return false;
        wait = 15 + me.getRandom().nextInt(15);
        if (me.getWorld().isClient || Plans.get() == null || Plans.get().list.isEmpty() || busy()) return false;
        plan = Plans.get().workFor(me);
        return plan != null;
    }

    @Override
    public void start() { at = null; stuck = ticks = 0; }

    @Override
    public boolean shouldContinue() { return plan != null; }

    @Override
    public boolean shouldRunEveryTick() { return true; }

    @Override
    public void stop() {
        release();
        plan = null;
        ((RepairGoal.Builder) me).apoc$building(false);
        me.getNavigation().stop();
    }

    private void quit() { release(); plan = null; }

    private void release() {
        if (plan != null && at != null) plan.claimed.remove(at.asLong());
        at = null;
    }

    @Override
    public String toString() { return "plan " + (plan == null ? "-" : plan.id + " at " + at + " left " + left + " stuck " + stuck); }

    /** For the worker screen. */
    public String what() { return plan == null ? "" : "working on " + (plan.name.isEmpty() ? plan.kind.title : plan.name); }

    private boolean next() {
        release();
        Plans all = Plans.get();
        if (all == null || plan.paused || !all.list.contains(plan)) return false;
        at = all.pick(plan, me);
        if (at == null) return false;
        plan.claimed.add(at.asLong());
        double speed = (me.worker() == null ? 1 : Math.max(0.2, me.worker().row().buildRate())) * Match.settings().get(WorldOption.PLAN_SPEED) * gg.dowcraft.apoc.world.Workers.pace(me.owner(), me.faction()) * gg.dowcraft.apoc.kit.Builders.foreman(me, me.owner(), me.faction());
        left = (float) (all.effort(plan, at) * 20 / Math.max(0.05, speed));
        stuck = 0;
        return true;
    }

    /** Builders who shut themselves in climb out next to the work. */
    private void climb() {
        double a = Math.atan2(me.getZ() - at.getZ(), me.getX() - at.getX());
        for (int i = 0; i < 12; i++) {
            double t = a + (i % 2 == 0 ? 1 : -1) * i * 0.5;
            BlockPos p = Zones.ground((ServerWorld) me.getWorld(), at.getX() + (int) Math.round(Math.cos(t) * 3.4), at.getZ() + (int) Math.round(Math.sin(t) * 3.4)).up();
            if (Math.abs(p.getY() - at.getY()) < 20 && me.getWorld().isSpaceEmpty(me, me.getBoundingBox().offset(p.toBottomCenterPos().subtract(me.getPos())))) { me.requestTeleport(p.getX() + 0.5, p.getY(), p.getZ() + 0.5); return; }
        }
    }

    @Override
    public void tick() {
        if (plan == null) return;
        if (++ticks % 60 == 0 && (busy() || me.getWorld() instanceof ServerWorld w && RepairGoal.urgent(me, w))) { quit(); return; }
        if (at == null || !plan.cells.containsKey(at.asLong())) if (!next()) { quit(); return; }
        me.getLookControl().lookAt(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        double d = Math.hypot(at.getX() + 0.5 - me.getX(), at.getZ() + 0.5 - me.getZ());
        boolean close = d < 4.5 || stuck > 60 && d < 12 || stuck > 200 && d < 28;
        ((RepairGoal.Builder) me).apoc$building(close);
        if (!close) {
            if (me.getNavigation().isIdle() || ticks % 40 == 0) me.getNavigation().startMovingTo(at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 1);
            if (me.getNavigation().isIdle() || me.getVelocity().horizontalLengthSquared() < 0.0004) stuck++;
            if (stuck == 100 && d < 40) climb();
            if (stuck > 400) { plan.later.put(at.asLong(), me.getWorld().getTime() + 600); if (!next()) quit(); }
            return;
        }
        me.getNavigation().stop();
        if (ticks % 8 == 0) me.swingHand(Hand.MAIN_HAND);
        if (--left > 0) return;
        Plans.get().work(plan, at, me);
        if (!next()) quit();
    }
}
