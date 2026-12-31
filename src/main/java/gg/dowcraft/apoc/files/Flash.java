package gg.dowcraft.apoc.files;

import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

/** What is seen and heard where a gun fires. UA keeps that in the animations of each model: a muzzle flash and a sound for every weapon it can hold. */
public final class Flash {
    private static final Pattern RACE = Pattern.compile("(space_marine|chaos_marine|dark_eldar|chaos|ork|eldar|guard|necron|tau|sisters|tyranids|inquisition|daemon)s?_?"),
        SHOWS = Pattern.compile("muzzle|flash|_fire|fire_|start|shoot|spray"), NOT = Pattern.compile("tracer|eject|idle|under_?fire|footfall|death|starter|blood|beam|projectile|build|glow|smoke|steam|stab|wake"), SOUNDS = Pattern.compile("fire|shoot|shot");
    private static final Set<String> DULL = Set.of("of", "the", "commander", "tactical", "squad", "marine", "hq", "leader", "sergeant", "twin", "left", "right", "improved", "wargear");
    /** {flash, sound}, empty where UA has none. */
    private static final Map<String, String[]> known = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> last = new HashMap<>();
    private static long beat;
    private static int shown;
    /** For tests: how many flashes went out, and the last one. */
    public static int sent;
    public static String lastWhat = "";

    private Flash() {}

    static final String MARK = "whe:";

    public static String[] of(String ebps, String weapon) {
        return known.computeIfAbsent(ebps + "|" + weapon, k -> {
            String m = UaUnits.modelOf(ebps);
            if (m == null || weapon.isEmpty()) return new String[] {"", ""};
            String w = m.replaceAll("\\.whm$", ".whe");
            Map<String, UaEvents.Part> all = UaEvents.inside(w);
            Set<String> words = new HashSet<>(List.of(RACE.matcher(weapon).replaceFirst("").split("_"))), me = Set.of(Blueprints.base(ebps).split("_"));
            words.removeIf(x -> x.length() < 3 || DULL.contains(x) || me.contains(x) && !x.matches("bolter|flamer|plasma|melta"));
            String fx = "", any = "", snd = "";
            double best = 0, loud = 0;
            for (var e : all.entrySet()) {
                String n = e.getKey(), f = e.getValue().get("fx").toLowerCase(), t = (n + " " + e.getValue().get("marker") + " " + f).toLowerCase().replace("hvy", "heavy").replace("lasrifle", "lasgun lasrifle").replace("laser_fire", "lasgun laspistol");
                double s = 0;
                for (String x : words) if (t.contains(x)) s += 2;
                if (t.contains("heavy") != weapon.contains("heavy")) s -= 1.5;
                if (t.contains("pistol") != weapon.contains("pistol")) s -= 1.5;
                if (!f.isBlank() && SHOWS.matcher(t).find() && !NOT.matcher(n + " " + f).find()) {
                    double q = s + (f.contains("muzzle") ? 2 : 0) + (n.contains("fire") ? 1 : 0);
                    if (s > 0 && q > best) { best = q; fx = n; }
                    if (any.isEmpty() && f.contains("muzzle")) any = n;
                }
                String z = e.getValue().get("sound").toLowerCase();
                if (!z.isBlank() && s > loud && SOUNDS.matcher(n + z).find()) { loud = s; snd = n; }
            }
            if (fx.isEmpty()) fx = any;
            return new String[] {fx.isEmpty() ? "" : MARK + w + "|" + fx, snd.isEmpty() ? "" : MARK + w + "|" + snd};
        });
    }

    private static String ebps(Entity by) {
        if (by instanceof ServerPlayerEntity p) {
            if (p.getVehicle() instanceof VehicleEntity v && v.row() != null) return v.row().ebps();
            var r = gg.dowcraft.item.Items2.role(p.getMainHandStack());
            return r == null ? null : r.row().ebps();
        }
        return by instanceof WarriorEntity m && m.role() != null ? m.role().row().ebps() : by instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : by instanceof StructureEntity s && s.row() != null ? s.row().ebps() : null;
    }

    /** Has UA a sound for this shooter's gun? */
    public static boolean loud(Entity by) { if (!Match.settings().on(WorldOption.UA_FX)) return false; String e = ebps(by); return e != null && UaEvents.real(of(e, Siege.weaponOf(by))[1]); }

    /** A shot leaves a gun. At most a few of these are shown at a time. */
    public static void fired(ServerWorld w, Vec3d at, Entity by) { fired(w, at, null, by); }

    /** With the way the shot goes: the flash then sits at the muzzle of a soldier's gun (not before his eyes, where the shot is counted from) and points along the barrel. */
    public static void fired(ServerWorld w, Vec3d from, Vec3d dir, Entity by) {
        Vec3d at = from;
        if (dir != null && dir.lengthSquared() > 1e-6) {
            dir = dir.normalize();
            if (by instanceof WarriorEntity || by instanceof ServerPlayerEntity p && !(p.getVehicle() instanceof VehicleEntity)) {
                Vec3d right = new Vec3d(-dir.z, 0, dir.x);
                if (right.lengthSquared() > 1e-6) right = right.normalize();
                at = new Vec3d(by.getX(), by.getY() + by.getHeight() * 0.7, by.getZ()).add(dir.multiply(by.getWidth() * 0.5 + 0.75)).add(right.multiply(0.22));
            } else at = from.add(dir.multiply(0.4));
        }
        aim = dir;
        try { shown(w, at, by); } finally { aim = null; }
    }

    private static Vec3d aim;

    private static void shown(ServerWorld w, Vec3d at, Entity by) {
        if (by == null || !Match.settings().on(WorldOption.UA_FX)) return;
        long now = w.getTime();
        if (beat != now) { beat = now; shown = 0; if (now % 1200 == 0) last.clear(); }
        if (shown >= 6 || now - last.getOrDefault(by.getUuid(), -99L) < 6 || w.getClosestPlayer(at.x, at.y, at.z, 48, false) == null) return;
        String ebps = ebps(by);
        if (ebps == null) return;
        String[] s = of(ebps, Siege.weaponOf(by));
        boolean any = false;
        for (String x : s) if (!x.isEmpty()) any |= ApocNet.near(w, x, at, 64, 1, aim);
        if (any) { shown++; sent++; lastWhat = s[0] + " @ " + String.format("%.1f %.1f %.1f", at.x, at.y, at.z) + " shooter y " + String.format("%.1f", by.getY()); last.put(by.getUuid(), now); }
    }
}
