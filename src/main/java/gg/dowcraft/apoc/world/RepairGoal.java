package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowWorld;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

/** A builder walks to the nearest damaged wall or building of its army and mends it, one block or one stroke at a time. */
public final class RepairGoal extends Goal {
    public interface Builder { void apoc$building(boolean on); }

    private final WorkerEntity me;
    private final Map<UUID, Long> tooFar = new HashMap<>();
    private StructureEntity job;
    private int wait, stroke, stuck, checked;
    private boolean broken;

    public RepairGoal(WorkerEntity me) {
        this.me = me;
        setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private boolean newSites() { return me.getWorld() instanceof ServerWorld w && !DowWorld.sites(w, me.siteKey()).isEmpty(); }

    /** Something close by needs mending. */
    public static boolean urgent(WorkerEntity me, ServerWorld w) {
        if (!Match.settings().on(WorldOption.REPAIR)) return false;
        for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, me.getBoundingBox().expand(48, 24, 48), me::mine)) if (s.getHealth() < s.getMaxHealth() * 0.7f && s.built()) return true;
        return false;
    }

    @Override
    public boolean canStart() {
        if (--wait > 0) return false;
        wait = 25 + me.getRandom().nextInt(20);
        if (!(me.getWorld() instanceof ServerWorld w) || !Match.settings().on(WorldOption.REPAIR) || newSites()) return false;
        long now = w.getTime();
        tooFar.values().removeIf(t -> t < now);
        double best = Double.MAX_VALUE;
        job = null;
        for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, me.getBoundingBox().expand(56, 24, 56), x -> me.mine(x) && !tooFar.containsKey(x.getUuid()))) {
            double d = me.squaredDistanceTo(s);
            if (d < best && Siege.needsWork(s, w)) { best = d; job = s; }
        }
        return job != null;
    }

    @Override
    public void start() { stuck = stroke = checked = 0; broken = true; }

    @Override
    public boolean shouldContinue() { return job != null && job.isAlive() && broken; }

    @Override
    public void stop() {
        job = null;
        ((Builder) me).apoc$building(false);
        me.getNavigation().stop();
    }

    @Override
    public boolean shouldRunEveryTick() { return true; }

    private double gap() {
        Box b = job.getBoundingBox();
        double x = Math.max(0, Math.max(b.minX - me.getX(), me.getX() - b.maxX)), z = Math.max(0, Math.max(b.minZ - me.getZ(), me.getZ() - b.maxZ));
        return Math.sqrt(x * x + z * z);
    }

    @Override
    public void tick() {
        if (job == null || !(me.getWorld() instanceof ServerWorld w)) return;
        if (++checked % 40 == 0) { broken = Siege.needsWork(job, w) && !newSites(); if (!broken) return; }
        me.getLookControl().lookAt(job.getX(), job.getY() + 1.5, job.getZ());
        double d = gap();
        boolean close = d < 3.4 || stuck > 60 && d < 9;
        ((Builder) me).apoc$building(close);
        if (!close) {
            if (me.getNavigation().isIdle()) {
                stuck++;
                me.getNavigation().startMovingTo(job.getX(), job.getY(), job.getZ(), 1);
            }
            if (stuck > 200) { tooFar.put(job.getUuid(), w.getTime() + 600); broken = false; }
            return;
        }
        me.getNavigation().stop();
        if (++stroke % 10 != 0) return;
        me.swingHand(Hand.MAIN_HAND);
        if (job.isWall() && Siege.patch(job, w)) return;
        if (job.getHealth() < job.getMaxHealth()) {
            int seconds = job.row() == null ? 30 : MathHelper.clamp(job.row().buildSeconds(), 10, 120);
            job.setHealth(Math.min(job.getMaxHealth(), job.getHealth() + (float) Trees.worker(me.owner(), me.faction(), Trees.Effect.REPAIR) * job.getMaxHealth() / (seconds * 2f)));
            BlockPos at = BlockPos.ofFloored(me.getPos().add(me.getRotationVec(1)));
            w.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, net.minecraft.block.Blocks.IRON_BLOCK.getDefaultState()), at.getX() + 0.5, me.getEyeY(), at.getZ() + 0.5, 4, 0.2, 0.2, 0.2, 0);
            if (stroke % 20 == 0) w.playSound(null, me.getBlockPos(), net.minecraft.sound.SoundEvents.BLOCK_ANVIL_PLACE, net.minecraft.sound.SoundCategory.BLOCKS, 0.15f, 1.5f);
        }
    }
}
