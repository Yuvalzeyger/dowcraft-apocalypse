package gg.dowcraft.apoc.world;

import gg.dowcraft.entity.BeastEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.registry.entry.RegistryEntry;

/** The wild Kroot beasts kept the mod's old numbers while every soldier got UA's. Now they get theirs too, and are never weaker than they were. */
public final class Beasts {
    private static final String FIT = "apoc_fit";

    private Beasts() {}

    private static String ebps(BeastEntity.Kind k) {
        return switch (k) {
            case HOUND -> "attrib/ebps/races/tau/troops/tau_kroot_hound.rgd";
            case KROOTOX -> "attrib/ebps/races/tau/troops/tau_krootox.rgd";
            case SQUIGGOTH -> "attrib/ebps/races/orks/troops/ork_squiggoth.rgd";
            default -> null;
        };
    }

    public static void fit(Entity e) {
        if (!(e instanceof BeastEntity b) || Match.server() == null || !Scale.on() || b.getCommandTags().contains(FIT)) return;
        String u = ebps(b.kind());
        if (u == null) return;
        b.addCommandTag(FIT);
        float part = b.getHealth() / Math.max(1, b.getMaxHealth());
        raise(b, EntityAttributes.GENERIC_MAX_HEALTH, Scale.health(u));
        // they bite once a second
        raise(b, EntityAttributes.GENERIC_ATTACK_DAMAGE, Scale.bite(u));
        b.setHealth(Math.max(1, b.getMaxHealth() * part));
    }

    private static void raise(BeastEntity b, RegistryEntry<EntityAttribute> a, double n) {
        var x = b.getAttributeInstance(a);
        if (x != null && n > x.getBaseValue()) x.setBaseValue(Math.min(1024, n));
    }
}
