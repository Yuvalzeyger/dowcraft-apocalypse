package gg.dowcraft.apoc.mixin;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.Abilities;
import gg.dowcraft.world.DowWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ability cooldowns follow the rules. */
@Mixin(value = Abilities.class, remap = false)
public abstract class AbilitiesMixin {
    /** Nobody leaps before UA's research for it. Yours is checked where you press the button, because there we can tell you. */
    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private static void apoc$grounded(LivingEntity who, String ability, LivingEntity target, CallbackInfoReturnable<Integer> cir) {
        if (!ability.equals("jump_pack") || !(who instanceof gg.dowcraft.entity.WarriorEntity w)) return;
        java.util.Set<String> have = w.owner() != null ? gg.dowcraft.apoc.tech.Tech.of(w.owner()) : gg.dowcraft.apoc.ai.Commander.techs().getOrDefault(w.faction(), java.util.Set.of());
        if (gg.dowcraft.apoc.kit.Cast.grounded(w.baseRole().row().ebps(), null, have) != null) cir.setReturnValue(0);
    }

    @Inject(method = "use", at = @At("RETURN"), cancellable = true)
    private static void apoc$recharge(LivingEntity who, String ability, LivingEntity target, CallbackInfoReturnable<Integer> cir) {
        int s = cir.getReturnValue();
        if (s <= 0) return;
        int f = -1;
        String ebp = "";
        Census.Rec r = Census.get(who.getUuid());
        if (r != null) { f = r.faction; ebp = r.ebp; }
        else if (who instanceof ServerPlayerEntity p) {
            f = DowWorld.playerFaction(p);
            DowData.Role role = DowWorld.playerRole(p);
            if (role != null) ebp = Blueprints.base(role.row().ebps());
        }
        if (f >= 0) cir.setReturnValue((int) Math.max(1, Math.round(s * Match.mul(f, "ability_recharge_modifier", ebp, null) * Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.SLOW_COOLDOWN))));
    }

    /** R uses UA's own abilities for soldiers that have them. */
    @Inject(method = "playerUse", at = @At("HEAD"), cancellable = true)
    private static void apoc$own(ServerPlayerEntity p, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (!gg.dowcraft.apoc.kit.Cast.takesR(p)) return;
        ci.cancel();
        gg.dowcraft.apoc.kit.Cast.press(p, p.isSneaking() ? 4 : 0);
    }
}
