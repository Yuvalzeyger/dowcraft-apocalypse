package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets us call a few of the mod's own building steps. */
@Mixin(value = DowWorld.class, remap = false)
public interface DowWorldCalls {
    @Invoker("buildBase")
    static void buildBase(ServerWorld w, DowState.Base b, int index) { throw new AssertionError(); }

    @Invoker("buildPoint")
    static void buildPoint(ServerWorld w, DowState.Point p, Sheets.PointRow r) { throw new AssertionError(); }

    @Invoker("foundation")
    static void foundation(ServerWorld w, int faction, net.minecraft.util.math.BlockPos p, float wide) { throw new AssertionError(); }

    @Invoker("giveOwn")
    static void giveOwn(ServerPlayerEntity p, Sheets.RoleRow r, Sheets.Upgrade u) { throw new AssertionError(); }

    @Invoker("applyLoadout")
    static void applyLoadout(ServerPlayerEntity p, DowState.Choice c, boolean fresh) { throw new AssertionError(); }

    @Invoker("capture")
    static void capture(ServerWorld w, DowState st) { throw new AssertionError(); }

    @Invoker("bases")
    static void bases(ServerWorld w, DowState st) { throw new AssertionError(); }

    @Invoker("updateFlag")
    static void updateFlag(ServerWorld w, DowState.Point p) { throw new AssertionError(); }
}
