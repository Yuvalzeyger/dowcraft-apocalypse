package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.apoc.world.Unstick;
import gg.dowcraft.entity.VehicleEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = VehicleEntity.class, remap = false)
public abstract class VehicleMixin implements gg.dowcraft.apoc.kit.Hold.Bay, gg.dowcraft.apoc.kit.Bless.Reload {
    @org.spongepowered.asm.mixin.Shadow private int shotCooldown;
    @Override public int apoc$reload() { return shotCooldown; }
    @Override public void apoc$reload(int n) { shotCooldown = n; }

    @org.spongepowered.asm.mixin.Unique private net.minecraft.nbt.NbtList apoc$bay = new net.minecraft.nbt.NbtList();

    @Override public net.minecraft.nbt.NbtList apoc$bay() { return apoc$bay; }

    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final private static net.minecraft.entity.data.TrackedData<Integer> ARMY;

    @org.spongepowered.asm.mixin.Unique private int apoc$paint() { return ((VehicleEntity) (Object) this).getDataTracker().get(ARMY); }

    /** Only the race is known from the kind of vehicle; which of its two armies is in the colours. */
    @Inject(method = "faction", at = @At("RETURN"), cancellable = true)
    private void apoc$side(CallbackInfoReturnable<Integer> cir) { if (gg.dowcraft.apoc.files.Twins.marked(apoc$paint())) cir.setReturnValue(cir.getReturnValue() + gg.dowcraft.apoc.files.Twins.races()); }

    @Inject(method = "army", at = @At("RETURN"), cancellable = true)
    private void apoc$look(CallbackInfoReturnable<Integer> cir) { if (cir.getReturnValue() >= 1000) cir.setReturnValue(gg.dowcraft.apoc.files.Twins.look(cir.getReturnValue())); }

    @Override public void apoc$second(boolean on) { ((VehicleEntity) (Object) this).getDataTracker().set(ARMY, gg.dowcraft.apoc.files.Twins.look(apoc$paint()) + (on ? 1000 : 0)); }
    @Override public boolean apoc$second() { return gg.dowcraft.apoc.files.Twins.marked(apoc$paint()); }

    @org.spongepowered.asm.mixin.Unique private net.minecraft.inventory.SimpleInventory apoc$cargo = new net.minecraft.inventory.SimpleInventory(0);

    @Override public net.minecraft.inventory.SimpleInventory apoc$cargo() { return apoc$cargo; }
    @Override public int apoc$chests() { return apoc$cargo.size() / 27; }

    @Override
    public void apoc$cargo(int chests) {
        net.minecraft.inventory.SimpleInventory n = new net.minecraft.inventory.SimpleInventory(chests * 27);
        for (int i = 0; i < Math.min(n.size(), apoc$cargo.size()); i++) n.setStack(i, apoc$cargo.getStack(i));
        apoc$cargo = n;
    }

    /** Sneak and right-click: what this vehicle can do besides driving and shooting. */
    @Inject(method = "interactMob", at = @At("HEAD"), cancellable = true, remap = true)
    private void apoc$menu(net.minecraft.entity.player.PlayerEntity p, net.minecraft.util.Hand h, CallbackInfoReturnable<net.minecraft.util.ActionResult> cir) {
        VehicleEntity v = (VehicleEntity) (Object) this;
        if (h == net.minecraft.util.Hand.MAIN_HAND && p instanceof net.minecraft.server.network.ServerPlayerEntity b) { String say = gg.dowcraft.apoc.kit.Bless.use(b, v); if (say != null) { b.sendMessage(net.minecraft.text.Text.literal(say).formatted(say.startsWith("No") ? net.minecraft.util.Formatting.YELLOW : net.minecraft.util.Formatting.GREEN), true); cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; } }
        if (h == net.minecraft.util.Hand.MAIN_HAND && p instanceof net.minecraft.server.network.ServerPlayerEntity q && gg.dowcraft.apoc.kit.Builders.hands(q, v)) { cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; }
        if (p.isSneaking() && gg.dowcraft.apoc.kit.Fortress.is(v) && p.getUuid().equals(v.owner()) && (!(p instanceof net.minecraft.server.network.ServerPlayerEntity o) || h != net.minecraft.util.Hand.MAIN_HAND || gg.dowcraft.apoc.kit.Fortress.open(o, v))) { cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS); return; }
        if (!p.isSneaking() || !p.getUuid().equals(v.owner()) || !gg.dowcraft.apoc.kit.Garage.useful(v)) return;
        if (p instanceof net.minecraft.server.network.ServerPlayerEntity s && h == net.minecraft.util.Hand.MAIN_HAND) gg.dowcraft.apoc.kit.Garage.tell(s, v);
        cir.setReturnValue(net.minecraft.util.ActionResult.SUCCESS);
    }

    /** Armies that fight on the same side leave each other alone. */
    /** A Rhino that swims has its hatches shut. */
    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true)
    private void apoc$swims(gg.dowcraft.DowData.Vehicle row, net.minecraft.util.math.Vec3d from, net.minecraft.util.math.Vec3d to, CallbackInfo ci) {
        VehicleEntity v = (VehicleEntity) (Object) this;
        if (!gg.dowcraft.apoc.world.Heavy.dumb(v)) return;
        ci.cancel();
        if (v.getControllingPassenger() instanceof net.minecraft.server.network.ServerPlayerEntity p && v.age % 60 < 2) p.sendMessage(net.minecraft.text.Text.literal("Can't fire while swimming."), true);
    }

    @Inject(method = "isEnemy", at = @At("RETURN"), cancellable = true)
    private void apoc$sides(LivingEntity other, CallbackInfoReturnable<Boolean> cir) {
        if (other instanceof gg.dowcraft.entity.StructureEntity z && gg.dowcraft.apoc.kit.Fortress.asleep(z)) { cir.setReturnValue(false); return; }
        Boolean turned = Teams.turnedFoe((LivingEntity) (Object) this, other);
        if (gg.dowcraft.apoc.world.Stealth.unseen(other.getUuid())) { cir.setReturnValue(false); return; }
        if (turned != null) { cir.setReturnValue(turned); return; }
        if (cir.getReturnValue() && Teams.allied((LivingEntity) (Object) this, other)) cir.setReturnValue(false);
    }

    @Inject(method = "writeCustomDataToNbt", at = @At("TAIL"), remap = true)
    private void apoc$keep(net.minecraft.nbt.NbtCompound n, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { if (apoc$second()) n.putBoolean("apoc_second", true); if (!apoc$bay.isEmpty()) n.put("apoc_bay", apoc$bay.copy()); if (apoc$cargo.size() > 0) { n.putInt("apoc_chests", apoc$chests()); n.put("apoc_cargo", net.minecraft.inventory.Inventories.writeNbt(new net.minecraft.nbt.NbtCompound(), apoc$cargo.getHeldStacks(), ((VehicleEntity) (Object) this).getRegistryManager())); } }

    @Inject(method = "readCustomDataFromNbt", at = @At("TAIL"), remap = true)
    private void apoc$find(net.minecraft.nbt.NbtCompound n, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { if (n.getBoolean("apoc_second")) apoc$second(true); apoc$bay = n.getList("apoc_bay", net.minecraft.nbt.NbtElement.COMPOUND_TYPE).copy(); gg.dowcraft.apoc.kit.Hold.know(apoc$bay); apoc$cargo(n.getInt("apoc_chests")); if (apoc$cargo.size() > 0) net.minecraft.inventory.Inventories.readNbt(n.getCompound("apoc_cargo"), apoc$cargo.getHeldStacks(), ((VehicleEntity) (Object) this).getRegistryManager()); }

    /** Whoever rides inside jumps out of the wreck, hurt. */
    @Inject(method = "onDeath", at = @At("HEAD"), remap = true)
    private void apoc$out(net.minecraft.entity.damage.DamageSource d, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) { gg.dowcraft.apoc.kit.Hold.unload((VehicleEntity) (Object) this, 0.6f); gg.dowcraft.apoc.kit.Garage.spill((VehicleEntity) (Object) this); }

    @Inject(method = "order", at = @At("HEAD"))
    private void apoc$aye(net.minecraft.util.math.BlockPos p, java.util.UUID target, CallbackInfo ci) { if (p != null || target != null) gg.dowcraft.apoc.world.Speech.answer((VehicleEntity) (Object) this, target != null ? "attack" : "move"); }

    @Inject(method = "followMe", at = @At("HEAD"))
    private void apoc$ayeSir(CallbackInfo ci) { gg.dowcraft.apoc.world.Speech.answer((VehicleEntity) (Object) this, "move"); }

    // ---- driving it yourself

    /**
     * Tracks, wheels and legs steer like a tank: W and S drive, A and D turn the hull at the vehicle's own turn rate (bikes fast, titans slowly),
     * and you look and aim freely. What flies or hovers keeps following your eyes, and can slide sideways.
     */
    @Inject(method = "tickControlled", at = @At("HEAD"), cancellable = true, remap = true)
    private void apoc$steer(net.minecraft.entity.player.PlayerEntity p, net.minecraft.util.math.Vec3d input, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        VehicleEntity v = (VehicleEntity) (Object) this;
        if (v.row() != null && gg.dowcraft.apoc.world.Heavy.plane(v) && gg.dowcraft.apoc.world.Heavy.aloft(v)) {
            // in the air it comes round in a curve after your eyes
            float r = gg.dowcraft.apoc.world.Heavy.bankRate(v.row()) / 20f, d = net.minecraft.util.math.MathHelper.wrapDegrees(p.getYaw() - v.getYaw()), y = v.getYaw() + Math.max(-r, Math.min(r, d));
            v.setYaw(y);
            v.setPitch(0);
            v.prevYaw = v.bodyYaw = v.headYaw = y;
            ci.cancel();
            return;
        }
        if (v.row() == null || !gg.dowcraft.apoc.world.Heavy.hull(v)) return;
        float rate = gg.dowcraft.apoc.world.Heavy.steerRate(v.row()) / 20f;
        float yaw;
        // a walker turns its body after your eyes, as fast as its legs allow, and can step sideways
        if (gg.dowcraft.apoc.world.Heavy.walker(v)) { float d = net.minecraft.util.math.MathHelper.wrapDegrees(p.getYaw() - v.getYaw()); yaw = v.getYaw() + Math.max(-rate, Math.min(rate, d)); }
        // backing up, the hull swings the other way, as a tank does
        else yaw = v.getYaw() - Math.signum(p.sidewaysSpeed) * rate * (p.forwardSpeed < 0 ? -1 : 1);
        v.setYaw(yaw);
        v.setPitch(0);
        v.prevYaw = v.bodyYaw = v.headYaw = yaw;
        ci.cancel();
    }

    @Inject(method = "getControlledMovementInput", at = @At("RETURN"), cancellable = true, remap = true)
    private void apoc$drive(net.minecraft.entity.player.PlayerEntity p, net.minecraft.util.math.Vec3d input, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.util.math.Vec3d> cir) {
        VehicleEntity v = (VehicleEntity) (Object) this;
        if (v.row() != null && gg.dowcraft.apoc.world.Heavy.plane(v) && gg.dowcraft.apoc.world.Heavy.aloft(v)) {
            // no standing still and no sliding sideways: W full speed, nothing cruise, S slow; nose up or down with your eyes
            net.minecraft.util.math.Vec3d in = cir.getReturnValue();
            double go = p.forwardSpeed > 0 ? Math.max(in.z, 0.01) : p.forwardSpeed < 0 ? 0.2 : 0.35, y = in.y;
            gg.dowcraft.Sheets.FlightRow f = v.flight();
            if (p.forwardSpeed <= 0 && f != null) {
                y = -Math.sin(Math.toRadians(p.getPitch())) * f.climb() * 3.0 * 0.6;
                double high = v.getY() - v.getWorld().getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, v.getBlockX(), v.getBlockZ());
                if (y > 0 && high > f.maxHeight()) y = 0;
            }
            cir.setReturnValue(new net.minecraft.util.math.Vec3d(0, y, go));
            return;
        }
        if (v.row() == null || !gg.dowcraft.apoc.world.Heavy.hull(v)) return;
        net.minecraft.util.math.Vec3d was = cir.getReturnValue();
        cir.setReturnValue(new net.minecraft.util.math.Vec3d(gg.dowcraft.apoc.world.Heavy.walker(v) ? was.x * 0.7 : 0, was.y, was.z));
    }
}
