package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.world.Powers;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import gg.dowcraft.apoc.world.Siege;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The army's big powers recharge faster when a rule speeds up abilities or superweapons. */
@Mixin(value = Powers.class, remap = false)
public abstract class PowersMixin {
    /** Powers can be aimed at any land on your map, not just what is near. */
    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = "use", constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 128))
    private static double apoc$far(double d) { return gg.dowcraft.apoc.world.Mapped.limited() ? 100000 : d; }

    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private static void apoc$mapped(ServerPlayerEntity p, int i, net.minecraft.util.math.BlockPos at, CallbackInfo ci) {
        String no = gg.dowcraft.apoc.world.Mapped.refuse(p, at);
        if (no == null) no = gg.dowcraft.apoc.tech.Stock.refuse(p, apoc$cost(i));
        if (no == null) return;
        p.sendMessage(net.minecraft.text.Text.literal(no).formatted(net.minecraft.util.Formatting.RED), true);
        ci.cancel();
    }

    @org.spongepowered.asm.mixin.Unique private static int apoc$used;

    /** Acts of Faith cost faith and the Soulstorm costs souls, as much as UA says. */
    @org.spongepowered.asm.mixin.Unique
    private static double[] apoc$cost(int i) {
        apoc$used = i;
        return i < 0 || i >= gg.dowcraft.Sheets.POWERS.size() ? new double[3] : gg.dowcraft.apoc.files.UaUnits.powerCost(gg.dowcraft.Sheets.POWERS.get(i).ability());
    }

    @ModifyExpressionValue(method = "use", at = @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$PowerRow;recharge()I"))
    private static int apoc$recharge(int s, @Local(argsOnly = true) ServerPlayerEntity p) {
        gg.dowcraft.apoc.tech.Stock.take(p, apoc$cost(apoc$used));
        int f = DowWorld.playerFaction(p);
        double best = Mods.mul(f, "ability_recharge_modifier");
        for (Mods.Mod m : Mods.list()) if (m.faction() == f && m.type().equals("ability_recharge_modifier") && m.usage() == Mods.MULTIPLY) best = Math.min(best, m.value());
        return (int) Math.max(1, Math.round(s * best * gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.SLOW_COOLDOWN)));
    }

    /** Orbital strikes and the like bring down walls. */
    @Inject(method = "strike", at = @At("TAIL"))
    private static void apoc$strike(ServerWorld w, ServerPlayerEntity p, int faction, gg.dowcraft.Sheets.PowerRow r, Vec3d at, CallbackInfo ci) {
        Siege.impact(w, DowWorld.surface(w, (int) Math.floor(at.x), (int) Math.floor(at.z)).toBottomCenterPos().add(0, 1, 0), new Siege.Gun(700, Math.min(6, r.radius())), faction, gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.DESTROY_SUPER));
    }
}
