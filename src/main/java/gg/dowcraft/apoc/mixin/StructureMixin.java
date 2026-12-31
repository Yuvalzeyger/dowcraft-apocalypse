package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.apoc.world.Unstick;
import gg.dowcraft.entity.StructureEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StructureEntity.class, remap = false)
public abstract class StructureMixin implements gg.dowcraft.apoc.world.Outposts.Shooter {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final private static net.minecraft.entity.data.TrackedData<Integer> LAST_SHOT;

    @Override
    public void apoc$shot() { StructureEntity s = (StructureEntity) (Object) this; s.getDataTracker().set(LAST_SHOT, (int) s.getWorld().getTime()); }

    /** Turrets fire UA's own gun, which never needs loading (Outposts does it). */
    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true)
    private void apoc$gun(ServerWorld w, CallbackInfo ci) { if (gg.dowcraft.apoc.world.Outposts.armed((StructureEntity) (Object) this)) ci.cancel(); }

    @org.spongepowered.asm.mixin.Shadow private int timer;

    /** Redstone beside a generator doubles it, or is what it needs to run at all. */
    @Inject(method = "tick", at = @At("HEAD"), remap = true)
    private void apoc$redstone(CallbackInfo ci) {
        StructureEntity s = (StructureEntity) (Object) this;
        if (s.getWorld().isClient || s.owner() == null || !s.built() || !s.part().equals("generator")) return;
        // the Power goes straight into the bank, see Income
        timer = 0;
    }

    /** A Monolith whose fortress is out there: unseen, untouched, and it does nothing. */
    @Inject(method = "tick", at = @At("HEAD"), remap = true, cancellable = true)
    private void apoc$asleep(CallbackInfo ci) {
        StructureEntity s = (StructureEntity) (Object) this;
        if (s.getWorld().isClient || !gg.dowcraft.apoc.kit.Fortress.asleep(s)) return;
        if (!s.isInvisible()) s.setInvisible(true);
        ci.cancel();
    }

    @Inject(method = "damage", at = @At("HEAD"), remap = true, cancellable = true)
    private void apoc$safe(net.minecraft.entity.damage.DamageSource d, float n, CallbackInfoReturnable<Boolean> cir) { if (gg.dowcraft.apoc.kit.Fortress.asleep((StructureEntity) (Object) this) || gg.dowcraft.apoc.world.Creepers.plain(d.getSource())) cir.setReturnValue(false); }

    @Inject(method = {"canHit", "isCollidable"}, at = @At("HEAD"), remap = true, cancellable = true)
    private void apoc$air(CallbackInfoReturnable<Boolean> cir) { if (gg.dowcraft.apoc.kit.Fortress.asleep((StructureEntity) (Object) this)) cir.setReturnValue(false); }

    /** Armies that fight on the same side leave each other alone. */
    @Inject(method = "isEnemy", at = @At("RETURN"), cancellable = true)
    private void apoc$sides(LivingEntity other, CallbackInfoReturnable<Boolean> cir) {
        if (other instanceof gg.dowcraft.entity.StructureEntity z && gg.dowcraft.apoc.kit.Fortress.asleep(z)) { cir.setReturnValue(false); return; }
        Boolean turned = Teams.turnedFoe((LivingEntity) (Object) this, other);
        if (gg.dowcraft.apoc.world.Stealth.unseen(other.getUuid())) { cir.setReturnValue(false); return; }
        if (turned != null) { cir.setReturnValue(turned); return; }
        int lord = gg.dowcraft.apoc.ai.Avatar.side(other.getUuid());
        if (lord >= 0) { int mine = ((StructureEntity) (Object) this).faction(); cir.setReturnValue(lord != mine && !gg.dowcraft.apoc.ai.Commander.allied(mine, lord)); return; }
        if (cir.getReturnValue() && Teams.allied((LivingEntity) (Object) this, other)) cir.setReturnValue(false);
        if (cir.getReturnValue() && gg.dowcraft.apoc.world.Keeps.wild((LivingEntity) (Object) this) && (gg.dowcraft.apoc.world.Wild.wild(other) || gg.dowcraft.apoc.world.Keeps.wild(other) || other instanceof net.minecraft.entity.mob.EndermanEntity)) cir.setReturnValue(false);
    }

    /** When a building's walls appear, nobody gets shut in. */
    @Inject(method = "frame", at = @At("RETURN"))
    private void apoc$frame(ServerWorld w, boolean on, CallbackInfo ci) {
        StructureEntity s = (StructureEntity) (Object) this;
        if (on && !s.isWall()) Unstick.clear(w, s, s.frameRadius());
    }

    @ModifyVariable(method = "build", at = @At("HEAD"), argsOnly = true)
    private float apoc$speed(float part) {
        StructureEntity s = (StructureEntity) (Object) this;
        if (part >= 1 || s.row() == null || s.getWorld().isClient) return part;
        double t = Match.timeMul(s.faction(), s.row().ebps(), null) / Math.max(0.05, Match.mul(s.faction(), "construction_speed_modifier", "", null));
        t /= gg.dowcraft.apoc.world.Workers.pace(s.owner(), s.faction()) * gg.dowcraft.apoc.kit.Builders.foreman(s, s.owner(), s.faction()) * gg.dowcraft.apoc.world.Trees.worker(s.owner(), s.faction(), gg.dowcraft.apoc.world.Trees.Effect.BUILD);
        t *= Match.settings().eff(gg.dowcraft.apoc.rules.WorldOption.SLOW_BUILD);
        return (float) Math.min(1, part / Math.max(0.01, t));
    }

    /** Sneaking with an empty hand: the squads inside come out. */
    @Inject(method = "interactMob", at = @At("HEAD"), cancellable = true, remap = true)
    private void apoc$door(net.minecraft.entity.player.PlayerEntity p, net.minecraft.util.Hand hand, CallbackInfoReturnable<net.minecraft.util.ActionResult> cir) {
        StructureEntity s = (StructureEntity) (Object) this;
        if (hand == net.minecraft.util.Hand.MAIN_HAND && p instanceof net.minecraft.server.network.ServerPlayerEntity b) { String say = gg.dowcraft.apoc.kit.Bless.use(b, s); if (say != null) { b.sendMessage(net.minecraft.text.Text.literal(say).formatted(say.startsWith("No") ? net.minecraft.util.Formatting.YELLOW : net.minecraft.util.Formatting.GREEN), true); cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; } }
        if (hand == net.minecraft.util.Hand.MAIN_HAND && p instanceof net.minecraft.server.network.ServerPlayerEntity h && gg.dowcraft.apoc.kit.Builders.hands(h, s)) { cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; }
        if (!p.isSneaking() && hand == net.minecraft.util.Hand.MAIN_HAND && p instanceof net.minecraft.server.network.ServerPlayerEntity o && gg.dowcraft.apoc.world.Outposts.open(o, s)) { cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; }
        if (!p.isSneaking() || hand != net.minecraft.util.Hand.MAIN_HAND || !p.getMainHandStack().isEmpty() || !(p instanceof net.minecraft.server.network.ServerPlayerEntity q)) return;
        if (gg.dowcraft.apoc.kit.Garrison.use(q, s)) cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS);
    }
}
