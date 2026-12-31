package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.Held;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.client.DowModels;
import org.joml.Matrix4f;

/** Keeps the pieces of one weapon together while it is drawn. */
public final class HeldLook {
    private HeldLook() {}

    public static Matrix4f layout;
    /** Weapons worn on the hand. */
    public static final java.util.regex.Pattern GLOVE = java.util.regex.Pattern.compile("claw|klaw|fist|talon|gauntlet");
    /** The piece being drawn belongs to the one before it and sits where that one sits. */
    public static boolean follow;

    public static String of(DowData.Role r, int up, boolean melee, String old) {
        if (r == null || !UaUnits.ours(r.model()) && old != null && old.length() > 1) return old;
        String s = Held.mesh(DowModels.model(r.model()), r.row().ebps(), up, melee, r.row().upgrades(), old);
        String weapon = up >= 0 && up < r.row().upgrades().size() ? Blueprints.base(r.row().upgrades().get(up).weapon()) : UaUnits.firstWeapon(r.row().ebps(), melee);
        if (s == null) s = old;
        if (Held.fits(s, melee, weapon) || DowModels.model(r.model()) == null) return s;
        String b = borrowed.computeIfAbsent(r.row().id() + up + melee, k -> { String x = borrow(r, weapon, melee); return x == null ? "" : x; });
        return b.isEmpty() ? melee && s != null && !Held.fits(s, true, weapon) && Held.key(weapon).isEmpty() ? s : b.isEmpty() && s != null && s.length() > 1 ? s : null : b;
    }

    private static final java.util.Map<String, String> borrowed = new java.util.concurrent.ConcurrentHashMap<>();

    /** UA's model of this soldier has no such piece, he only swings it in the animation. Then a comrade lends his: "model|piece". */
    private static String borrow(DowData.Role r, String weapon, boolean melee) {
        String key = Held.key(weapon);
        if (key.isEmpty()) return null;
        int tries = 0;
        for (boolean own : new boolean[] {true, false}) for (DowData.Faction f : DowData.factions()) {
            if (f.row().id().equals(r.row().faction()) != own) continue;
            for (DowData.Role x : f.roles()) for (int u = -1; u < x.row().upgrades().size(); u++) {
                if (x == r || !UaUnits.ours(x.model()) || u >= 0 && x.row().upgrades().get(u).melee() != melee) continue;
                String w = u >= 0 ? Blueprints.base(x.row().upgrades().get(u).weapon()) : UaUnits.firstWeapon(x.row().ebps(), melee);
                if (!Held.key(w).equals(key)) continue;
                var m = DowModels.model(x.model());
                String s = m == null ? null : Held.mesh(m, x.row().ebps(), u, melee, x.row().upgrades(), null);
                if (Held.fits(s, melee, w) && java.util.Arrays.stream(key.split("_")).anyMatch(z -> z.length() > 2 && s.toLowerCase().contains(z))) return x.model() + "|" + s;
                if (++tries > 12) return null;
                break;
            }
        }
        return null;
    }
}
