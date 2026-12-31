package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Speech;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.WarriorEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;

/** Leaders who join squads: who may, and which squads take them, is squad_can_attach_ext and squad_attach_receive_ext in UA's files. */
public final class Leaders {
    private static final Map<String, Boolean> can = new ConcurrentHashMap<>(), takes = new ConcurrentHashMap<>();
    /** Leader squad to the squad he is with. */
    private static final Map<String, String> with = new LinkedHashMap<>();
    /** Every soldier's squad to its members, once a second. */
    private static final Map<String, List<Census.Rec>> squads = new HashMap<>();
    private static final Map<UUID, String> hosts = new HashMap<>();
    private static Set<String> exts;

    private Leaders() {}

    private static final Set<UUID> rear = new java.util.HashSet<>();

    public static void clear() { with.clear(); squads.clear(); hosts.clear(); rear.clear(); }

    /** Switches between the front and behind his men. */
    public static boolean rear(UUID id) { if (rear.remove(id)) return false; rear.add(id); return true; }
    public static boolean stays(UUID id) { return rear.contains(id); }

    private static boolean has(String sbp, String ext) {
        if (sbp == null || sbp.isEmpty()) return false;
        for (String f : files()) if (f.endsWith("/" + sbp + ".rgd")) { byte[] b = UaFiles.read(f); return b != null && Rgd.parse(b).root.get(Rgd.hash(ext)) instanceof Map<?, ?>; }
        return false;
    }

    private static Set<String> files() { if (exts == null || exts.isEmpty()) exts = new LinkedHashSet<>(UaFiles.list("attrib/sbps/races/")); return exts; }

    public static boolean leads(String sbp) { return Match.settings().on(WorldOption.LEADERS) && can.computeIfAbsent(sbp == null ? "" : sbp, k -> has(k, "squad_can_attach_ext")); }
    public static boolean takes(String sbp) { return takes.computeIfAbsent(sbp == null ? "" : sbp, k -> has(k, "squad_attach_receive_ext")); }

    public static String key(Census.Rec r) { return r.faction + ":" + r.owner + ":" + (r.squad > 0 ? "s" + r.squad : r.id.toString()); }

    /** Guardsmen take a Commissar, a Priest and a Psyker at once, everyone else one leader. */
    private static int most(Census.Rec host) { return host.sbp.contains("guardsmen") ? 3 : 1; }

    public static boolean may(Census.Rec lead, Census.Rec host) {
        if (lead == null || host == null || lead.faction != host.faction || !java.util.Objects.equals(lead.owner, host.owner) || key(lead).equals(key(host))) return false;
        if (!leads(lead.sbp) || !takes(host.sbp) || with.containsKey(key(lead)) || with.containsValue(key(lead))) return false;
        String h = key(host);
        // two of the same leader never share a squad
        int n = 0;
        for (var e : with.entrySet()) if (e.getValue().equals(h)) { n++; List<Census.Rec> l = squads.get(e.getKey()); if (l != null && !l.isEmpty() && l.get(0).sbp.equals(lead.sbp)) return false; }
        return n < most(host);
    }

    public static boolean join(Census.Rec lead, Census.Rec host) {
        if (!may(lead, host)) return false;
        with.put(key(lead), key(host));
        refresh();
        if (lead.live != null) Speech.answer(lead.live, "join");
        return true;
    }

    public static boolean leave(Census.Rec lead) {
        if (with.remove(key(lead)) == null) return false;
        refresh();
        if (lead.live != null) Speech.answer(lead.live, "detach");
        return true;
    }

    public static boolean joined(Census.Rec r) { return with.containsKey(key(r)); }
    public static String host(Census.Rec r) { return with.get(key(r)); }
    public static int leaders(Census.Rec host) { String h = key(host); return (int) with.values().stream().filter(h::equals).count(); }
    /** The leaders who are with this squad. */
    public static List<Census.Rec> of(Census.Rec host) {
        List<Census.Rec> l = new ArrayList<>();
        String h = key(host);
        with.forEach((a, b) -> { if (b.equals(h)) l.addAll(squads.getOrDefault(a, List.of())); });
        return l;
    }

    /** For the squad's heart: a leader shares it with the men he is with. */
    public static String heart(WarriorEntity w) { return hosts.get(w.getUuid()); }

    private static void refresh() {
        squads.clear();
        hosts.clear();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR || r.kind == Census.Kind.VEHICLE) squads.computeIfAbsent(key(r), k -> new ArrayList<>()).add(r);
        with.forEach((a, b) -> { for (Census.Rec r : squads.getOrDefault(a, List.of())) hosts.put(r.id, b); });
    }

    /** Twice a second: he stays among his men, and fights whom they fight. */
    public static void tick() {
        refresh();
        for (var e : new ArrayList<>(with.entrySet())) {
            List<Census.Rec> lead = squads.get(e.getKey()), men = squads.get(e.getValue());
            if (lead == null || men == null) {
                // aboard a transport or in a bunker nobody is counted, so wait a while before he counts as alone
                if (gone.merge(e.getKey(), 1, Integer::sum) > 2400) { with.remove(e.getKey()); gone.remove(e.getKey()); }
                continue;
            }
            gone.remove(e.getKey());
            for (Census.Rec l : lead) {
                if (!(l.live instanceof WarriorEntity m) || !m.isAlive()) continue;
                LivingEntity near = null;
                double d = Double.MAX_VALUE;
                for (Census.Rec r : men) if (r.live != null && r.live.isAlive()) { double x = r.live.squaredDistanceTo(m); if (x < d) { d = x; near = r.live; } }
                if (near == null) continue;
                if (m.getTarget() == null && near instanceof net.minecraft.entity.mob.MobEntity n && n.getTarget() != null && n.getTarget().isAlive()) m.setTarget(n.getTarget());
                if (near instanceof WarriorEntity n && n.orderPos() != null && !n.orderPos().equals(m.orderPos())) { Mapped.halt(m.getUuid()); m.clearFollow(); }
                boolean busy = m.getTarget() != null && m.getTarget().isAlive();
                if (busy && rear.contains(l.id)) {
                    // eight blocks behind the man nearest to him, away from the enemy
                    net.minecraft.util.math.Vec3d from = m.getTarget().getPos(), back = near.getPos().subtract(from).multiply(1, 0, 1);
                    back = back.lengthSquared() < 0.01 ? near.getPos() : near.getPos().add(back.normalize().multiply(8));
                    if (m.squaredDistanceTo(back) > 9) { m.getNavigation().startMovingTo(back.x, back.y, back.z, 1.2); if (m.squaredDistanceTo(from) < 100) m.setTarget(null); }
                    m.setHome(near.getBlockPos());
                    continue;
                }
                if (d > (busy ? 14 * 14 : 5 * 5)) m.getNavigation().startMovingTo(near, d > 144 ? 1.35 : 1.1);
                m.setHome(near.getBlockPos());
            }
        }
    }

    private static final Map<String, Integer> gone = new HashMap<>();

    public static NbtCompound write() { NbtCompound n = new NbtCompound(); with.forEach(n::putString); int i = 0; for (UUID u : rear) n.putString("rear" + i++, u.toString()); return n; }
    public static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) if (k.startsWith("rear")) rear.add(UUID.fromString(n.getString(k))); else with.put(k, n.getString(k)); }
}
