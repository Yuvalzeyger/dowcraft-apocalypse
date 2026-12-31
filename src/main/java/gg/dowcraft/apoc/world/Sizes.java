package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.VehicleEntity;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.EntityDimensions;

/** Real sizes from UA. One of its metres is one block, which makes a marine 2.3 blocks tall next to a 1.8 block player, as in the lore. */
public final class Sizes {
    public static final float METRE = 1;
    /** The original mod draws a metre as 0.85 blocks. */
    public static final float DRAW = METRE / 0.85f;
    private static final Map<Integer, EntityDimensions> known = new ConcurrentHashMap<>();

    private Sizes() {}

    /** The box of a unit in blocks: width and height. */
    public static float[] box(String ebps) {
        byte[] b = UaFiles.read(ebps);
        if (b == null) return null;
        Rgd r = Rgd.parse(b);
        float x = r.num(0, "entity_blueprint_ext", "scale_x"), y = r.num(0, "entity_blueprint_ext", "scale_y"), z = r.num(0, "entity_blueprint_ext", "scale_z");
        return x <= 0 || y <= 0 ? null : new float[] {Math.max(x, z) * 2 * METRE, y * 2 * METRE};
    }

    /** Foot soldiers keep the size of a man, so they fit through doors. Giants on foot (an Avatar, a Daemon Prince) get their own. */
    public static EntityDimensions of(gg.dowcraft.entity.WarriorEntity w) {
        try {
            var r = w.role();
            if (r == null) return null;
            EntityDimensions d = foot.computeIfAbsent(r.row().index(), i -> {
                float[] b = null;
                try { b = box(r.row().ebps()); } catch (RuntimeException ignored) {}
                return b == null || b[1] < 3.2f ? SMALL : EntityDimensions.fixed(Math.max(0.8f, Math.min(3, b[0])), Math.min(12, b[1]));
            });
            return d == SMALL ? null : d;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final Map<Integer, EntityDimensions> foot = new ConcurrentHashMap<>();
    private static final EntityDimensions SMALL = EntityDimensions.fixed(0.6f, 1.95f);
    static final EntityDimensions NONE = EntityDimensions.fixed(2.6f, 2);

    public static EntityDimensions of(VehicleEntity v) {
        try {
            var row = v.row();
            if (row == null) return null;
            return known.computeIfAbsent(row.index(), i -> {
                float[] b = null;
                try { b = box(row.ebps()); } catch (RuntimeException ignored) {}
                // wider than 4 blocks and nothing finds its way through a wood any more
                return b == null ? NONE : EntityDimensions.fixed(Math.max(1.2f, Math.min(4, b[0])), Math.max(1.2f, b[1]));
            });
        } catch (RuntimeException e) {
            return null; // still being made
        }
    }
}
