package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;

/** A creeper is a real danger to a base: every building in its blast loses a share of its full health. */
public final class Creepers {
    /** Set while our own share is dealt out, so the building does not shrug it off as the plain blast. */
    private static boolean ours;

    private Creepers() {}

    private static double share() { return Match.settings().get(WorldOption.CREEPER_BLAST) / 100; }

    /** Minecraft's own small damage from the same creeper doesn't come on top. */
    public static boolean plain(Entity by) { return !ours && by instanceof CreeperEntity && share() > 0; }

    public static void blast(CreeperEntity c) {
        if (c.getWorld().isClient || Match.server() == null || share() <= 0) return;
        double r = c.shouldRenderOverlay() ? 12 : 6;
        for (StructureEntity s : c.getWorld().getEntitiesByClass(StructureEntity.class, c.getBoundingBox().expand(r + 24), x -> x.isAlive() && !gg.dowcraft.apoc.kit.Fortress.asleep(x))) {
            Box b = s.getBoundingBox();
            // a big building's walls reach further than the box it is hit by
            if (s.built() && !s.isWall()) b = b.expand(Math.max(0, s.frameRadius() - b.getLengthX() / 2), 0, Math.max(0, s.frameRadius() - b.getLengthZ() / 2));
            double x = MathHelper.clamp(c.getX(), b.minX, b.maxX) - c.getX(), y = MathHelper.clamp(c.getY(), b.minY, b.maxY) - c.getY(), z = MathHelper.clamp(c.getZ(), b.minZ, b.maxZ) - c.getZ();
            if (x * x + y * y + z * z > r * r) continue;
            float left = s.getHealth() - (float) (s.getMaxHealth() * share());
            if (left > 0.01f) { s.setHealth(left); continue; }
            ours = true;
            try { s.timeUntilRegen = 0; s.damage(c.getDamageSources().explosion(c, c), 1e9f); } finally { ours = false; }
        }
    }
}
