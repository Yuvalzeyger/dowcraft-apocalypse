package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.world.Quests;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.Missions;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Missions.class, remap = false)
public abstract class MissionsMixin {
    /** The rewards were made for prices three times as high. */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "complete", at = {@At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$MissionRow;rewardReq()I"), @At(value = "INVOKE", target = "Lgg/dowcraft/Sheets$MissionRow;rewardPower()I")})
    private static int apoc$fair(int n) { return Math.max(n > 0 ? 1 : 0, Math.round(n * 0.4f)); }

    /** Only what stands on the board today. */
    @Inject(method = "accept", at = @At("HEAD"), cancellable = true)
    private static void apoc$board(ServerPlayerEntity p, int i, CallbackInfo ci) {
        if (Quests.offers(p).contains(i)) return;
        p.sendMessage(Text.literal("That mission is gone. New ones come every day."), true);
        ci.cancel();
    }

    @Inject(method = "complete", at = @At("TAIL"))
    private static void apoc$next(ServerPlayerEntity p, DowState.Choice c, Sheets.MissionRow r, CallbackInfo ci) { Quests.finished(p, r); }
}
