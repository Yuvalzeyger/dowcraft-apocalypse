package gg.dowcraft.apoc.world;

import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Nobody should ever be walled in by a building. */
public final class Unstick {
    private Unstick() {}

    /** A building's walls just appeared: whoever stands inside is moved to the nearest free edge. */
    public static void clear(ServerWorld w, StructureEntity s, int radius) {
        Box in = new Box(s.getBlockPos()).expand(radius + 0.4, 3, radius + 0.4);
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, in, e -> !(e instanceof StructureEntity) && e.isAlive() && !e.isSpectator())) push(w, e, s, radius);
    }

    private static boolean push(ServerWorld w, Entity e, StructureEntity s, int radius) {
        double dx = e.getX() - s.getX(), dz = e.getZ() - s.getZ();
        double start = dx * dx + dz * dz < 0.01 ? 0 : Math.atan2(dz, dx);
        for (int ring = 0; ring < 4; ring++) {
            double r = (radius + 1.8 + ring * 1.5) * 1.05;
            for (int i = 0; i < 16; i++) {
                double a = start + (i % 2 == 0 ? 1 : -1) * (i + 1) / 2 * Math.PI / 8;
                double k = r / Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a)));
                BlockPos p = DowWorld.surface(w, (int) Math.floor(s.getX() + Math.cos(a) * k), (int) Math.floor(s.getZ() + Math.sin(a) * k));
                if (Math.abs(p.getY() - s.getY()) > 10) continue;
                Box b = e.getDimensions(e.getPose()).getBoxAt(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                if (!w.isSpaceEmpty(e, b) || !w.getEntitiesByClass(StructureEntity.class, b.expand(1), x -> x != s).isEmpty()) continue;
                move(w, e, p);
                return true;
            }
        }
        return false;
    }

    private static void move(ServerWorld w, Entity e, BlockPos p) {
        if (e instanceof ServerPlayerEntity q) q.teleport(w, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, q.getYaw(), q.getPitch());
        else e.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, e.getYaw(), e.getPitch());
    }

    /** The /unstick command and button. Only works when the player really is inside or right against a building. */
    public static void free(ServerPlayerEntity p, boolean tell) {
        ServerWorld w = p.getServerWorld();
        for (StructureEntity s : w.getEntitiesByClass(StructureEntity.class, p.getBoundingBox().expand(14, 8, 14), x -> !x.isWall())) {
            int r = s.frameRadius();
            if (Math.abs(p.getX() - s.getX()) <= r + 1.6 && Math.abs(p.getZ() - s.getZ()) <= r + 1.6 && push(w, p, s, r)) {
                if (tell) p.sendMessage(Text.literal("Moved you out of the building.").formatted(Formatting.GREEN), true);
                return;
            }
        }
        if (tell) p.sendMessage(Text.literal("You're not inside a building.").formatted(Formatting.YELLOW), true);
    }
}
