package gg.dowcraft.apoc.plan;

import gg.dowcraft.apoc.Apocalypse;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/** Messages about building plans, both ways. */
public final class PlanNet {
    public record Ask(NbtCompound nbt) implements CustomPayload {
        public static final Id<Ask> ID = new Id<>(Identifier.of(Apocalypse.ID, "plan_ask"));
        public static final PacketCodec<ByteBuf, Ask> CODEC = PacketCodecs.NBT_COMPOUND.xmap(Ask::new, Ask::nbt);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record Tell(NbtCompound nbt) implements CustomPayload {
        public static final Id<Tell> ID = new Id<>(Identifier.of(Apocalypse.ID, "plan_tell"));
        public static final PacketCodec<ByteBuf, Tell> CODEC = PacketCodecs.UNLIMITED_NBT_COMPOUND.xmap(Tell::new, Tell::nbt);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    private PlanNet() {}

    static void register() {
        PayloadTypeRegistry.playC2S().register(Ask.ID, Ask.CODEC);
        PayloadTypeRegistry.playS2C().register(Tell.ID, Tell.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Ask.ID, (m, c) -> { if (Plans.get() != null) Plans.get().act(c.player(), m.nbt()); });
    }

    public static void send(ServerPlayerEntity p, NbtCompound n) { if (ServerPlayNetworking.canSend(p, Tell.ID)) ServerPlayNetworking.send(p, new Tell(n)); }
}
