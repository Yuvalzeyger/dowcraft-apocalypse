package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.BoltEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.item.Ammo;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

/** How guns are fired: heavy ones are set up first and hold their man in place, and rapid ones spray many small shots instead of a few big ones. */
public final class Guns {
    /** dowcraft gives rapid guns 50 shots. Ours fire three times as fast with a third of the punch, so they carry three times as many. */
    public static final int RAPID = 50, TIMES = 3;
    private static final int PACK = 40, CROWD = 300;
    private static final Identifier ROOT = Identifier.of(Apocalypse.ID, "deploy");
    private static final Map<String, Double> setups = new ConcurrentHashMap<>();
    /** {ready at, last try} */
    private static final Map<UUID, long[]> mine = new HashMap<>();
    private static final class Post { long ready, seen; Vec3d at; }
    private static final Map<UUID, Post> posts = new HashMap<>();
    public static volatile boolean crowded;
    public static int most;

    private Guns() {}

    public static void clear() { mine.clear(); posts.clear(); crowded = false; most = 0; }

    private static MatchSettings rules() { return Thread.currentThread() == Costs.clientThread ? gg.dowcraft.apoc.client.ApocClient.settings : Match.settings(); }
    private static boolean fast() { return rules().on(WorldOption.FIRE_RATE); }

    public static boolean rapid(Sheets.RoleRow r, int up) { Ammo.Spec s = Ammo.spec(r, up); return s != null && (s.size() == RAPID || s.size() == RAPID * TIMES); }
    private static final java.util.regex.Pattern SPRAY = java.util.regex.Pattern.compile("heavy_bolter|assault_cannon|big_shoota|kustom_shoota|burst_?cannon|splinter_?cannon|warboss_gun|ripper_gun|heavy_stubber|autocannon|deffgun|storm_bolter");
    private static final Map<String, Boolean> sprays = new ConcurrentHashMap<>();
    /** dowcraft goes by the name of the model; UA's weapon file says it better (the Devastator's model has no such name). */
    public static Ammo.Spec magazine(Ammo.Spec s, Sheets.RoleRow row, int up) {
        if (s == null) return null;
        if (s.size() != RAPID && s.kind() != 2 && s.kind() != 3 && sprays.computeIfAbsent(row.id() + "|" + up, k -> SPRAY.matcher(gun(row, up)).find())) s = new Ammo.Spec(s.kind(), RAPID, 60);
        return s.size() == RAPID && fast() ? new Ammo.Spec(s.kind(), RAPID * TIMES, s.ticks()) : s;
    }

    /** Ticks between two shots in your own hands. */
    public static int pace(Sheets.RoleRow r, int up, int was) { return fast() && rapid(r, up) ? Math.max(2, Math.round(was / (float) TIMES)) : was; }

    /** Computer soldiers waited far longer between shots than UA says. Now they don't, and each shot does as much less. */
    public static boolean brisk() { return fast() && !crowded; }
    public static int soldier(WarriorEntity w, int was) { return brisk() ? pace(w.role().row(), w.rangedUp(), was) : was; }
    /** What one shot of a soldier is worth, in ticks of fire. */
    public static float worth(WarriorEntity w, int was) { return brisk() ? was * (soldier(w, was) + 4.5f) / ((int) (was * 1.6f) + 4.5f) : was; }

    /** A soldier with a gun and nothing for close combat in his UA file. */
    public static boolean only(Sheets.RoleRow r) {
        return !UaUnits.firstWeapon(r.ebps(), false).isEmpty() && UaUnits.firstWeapon(r.ebps(), true).isEmpty();
    }

    // ---- setting up

    static String gun(Sheets.RoleRow r, int up) { return up >= 0 && up < r.upgrades().size() && !r.upgrades().get(up).melee() ? Blueprints.base(r.upgrades().get(up).weapon()) : UaUnits.firstWeapon(r.ebps(), false); }

    /** Seconds UA wants before the first shot of this gun. */
    public static double setup(Sheets.RoleRow r, int up) {
        if (!rules().on(WorldOption.SOLDIER_FEEL)) return 0;
        return setups.computeIfAbsent(r.id() + "|" + up, k -> {
            String g = gun(r, up);
            byte[] b = g.isEmpty() ? null : UaFiles.read("attrib/weapon/" + g + ".rgd");
            return b == null ? 0.0 : (double) Rgd.parse(b).num(0, "setup_time");
        });
    }

    private static void root(ServerPlayerEntity p, boolean on) {
        Match.attribute(p, EntityAttributes.GENERIC_MOVEMENT_SPEED, ROOT, on ? 0 : 1, false);
        Match.attribute(p, EntityAttributes.GENERIC_JUMP_STRENGTH, ROOT, on ? 0 : 1, false);
    }

    /** You pull the trigger: false while the gun is still being set up. It holds you until you stop firing for two seconds. */
    public static boolean ready(ServerPlayerEntity p, Sheets.RoleRow r, int up) {
        double s = setup(r, up);
        if (s <= 0) return true;
        long now = p.getServerWorld().getTime();
        long[] st = mine.get(p.getUuid());
        if (st == null || now - Math.max(st[0], st[1]) > PACK) {
            mine.put(p.getUuid(), new long[] {now + Math.round(s * 20), now});
            root(p, true);
            p.sendMessage(Text.literal("Setting up the gun: " + (s % 1 == 0 ? "" + (int) s : "" + s) + " s").formatted(Formatting.GOLD), true);
            return false;
        }
        st[1] = now;
        return now >= st[0];
    }

    /** Is he behind his gun? */
    public static boolean deployed(ServerPlayerEntity p) { return mine.containsKey(p.getUuid()); }

    /** Several times a second: who has stopped firing may walk again. */
    public static void tick(ServerPlayerEntity p) {
        long[] st = mine.get(p.getUuid());
        if (st == null) { if (p.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED) instanceof net.minecraft.entity.attribute.EntityAttributeInstance a && a.getModifier(ROOT) != null) root(p, false); return; }
        long now = p.getServerWorld().getTime();
        if (now - Math.max(st[0], st[1]) <= PACK && p.isAlive() && !p.hasVehicle()) return;
        mine.remove(p.getUuid());
        root(p, false);
        p.sendMessage(Text.literal("Gun packed up").formatted(Formatting.GRAY), true);
    }

    /** A computer soldier in a fight. Ticks he still has to wait before he may fire; while the gun stands he stays where he is. */
    public static int hold(WarriorEntity w, LivingEntity foe) {
        if (w.role() == null || w.role().ranged() == null) return 0;
        double s = setup(w.role().row(), w.rangedUp());
        if (s <= 0) return 0;
        double d = w.squaredDistanceTo(foe), far = w.role().shotRange();
        long now = w.getWorld().getTime();
        Post p = posts.get(w.getUuid());
        if (p != null && (now - p.seen > 60 || p.at.squaredDistanceTo(w.getPos()) > 1)) { posts.remove(w.getUuid()); p = null; }
        if (d <= 9 || d >= far * far || !w.getVisibilityCache().canSee(foe)) return p != null && now < p.ready ? (int) (p.ready - now) : 0;
        if (p == null) { if (!w.getNavigation().isIdle()) w.getNavigation().stop(); p = new Post(); p.ready = now + Math.round(s * 20); p.at = w.getPos(); posts.put(w.getUuid(), p); }
        p.seen = now;
        return (int) Math.max(0, p.ready - now);
    }

    public static boolean stands(WarriorEntity w) { Post p = posts.get(w.getUuid()); return p != null && w.getWorld().getTime() - p.seen <= 1; }

    /** Once a second: too many shots in the air, and soldiers go back to the slower pace. */
    public static void count(ServerWorld w) {
        int n = 0;
        for (var e : w.iterateEntities()) if (e instanceof BoltEntity) n++;
        most = Math.max(most, n);
        crowded = n > CROWD;
        if (w.getTime() % 1200 < 20) posts.keySet().removeIf(u -> gg.dowcraft.apoc.world.Census.get(u) == null);
    }
}
