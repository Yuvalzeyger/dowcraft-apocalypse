package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.RepairGoal;
import gg.dowcraft.entity.WorkerEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Builders also repair, like Dawn of War's. */
@Mixin(WorkerEntity.class)
public abstract class WorkerMixin extends PathAwareEntity implements RepairGoal.Builder, gg.dowcraft.apoc.world.Crew.Busy {
    @Shadow(remap = false) @Final private static TrackedData<Boolean> BUILDING;

    private WorkerMixin(EntityType<? extends PathAwareEntity> t, World w) { super(t, w); }

    @Inject(method = "initGoals", at = @At("TAIL"))
    private void apoc$goals(CallbackInfo ci) { 
        if (getNavigation() instanceof net.minecraft.entity.ai.pathing.MobNavigation n) {
            n.setCanPathThroughDoors(true);
            n.setCanEnterOpenDoors(true);
            goalSelector.add(1, new net.minecraft.entity.ai.goal.LongDoorInteractGoal(this, true));
        }
        goalSelector.add(2, new RepairGoal((WorkerEntity) (Object) this));
        goalSelector.add(2, new gg.dowcraft.apoc.plan.PlanGoal((WorkerEntity) (Object) this, false));
        goalSelector.add(1, new gg.dowcraft.apoc.plan.PlanGoal((WorkerEntity) (Object) this, true));
    }

    @Override
    public String apoc$busy() {
        String s = "";
        for (var g : goalSelector.getGoals()) if (g.isRunning()) {
            if (g.getGoal() instanceof gg.dowcraft.apoc.plan.PlanGoal p) return p.what();
            if (g.getGoal() instanceof RepairGoal) return "repairing";
            if (g.getGoal().getClass().getSimpleName().equals("BuildGoal")) s = "putting up a building";
        }
        return s;
    }

    @Override
    public void apoc$building(boolean on) { dataTracker.set(BUILDING, on); }
}
