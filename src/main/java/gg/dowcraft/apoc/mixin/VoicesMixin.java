package gg.dowcraft.apoc.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import gg.dowcraft.apoc.world.Speech;
import gg.dowcraft.world.Voices;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Voices.class, remap = false)
public abstract class VoicesMixin {
    @WrapWithCondition(method = "say", at = @At(value = "INVOKE", target = "Lnet/fabricmc/fabric/api/networking/v1/ServerPlayNetworking;send(Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/network/packet/CustomPayload;)V", remap = true))
    private static boolean apoc$rule(ServerPlayerEntity p, CustomPayload c, @Local(argsOnly = true) Entity e) { return Speech.heard(e, p); }
}
