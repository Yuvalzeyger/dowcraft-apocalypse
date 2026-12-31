package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.apoc.world.Speech;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Squads inside buildings, from UA's squad_hold_ext: bunkers that shoot once somebody mans them, tunnels, and gates that lead to every other gate. */
public final class Garrison {
    /** What one more squad inside changes: guns that open up, damage, toughness, repair a second. */
    private record Step(int guns, double hit, double tough, double heal) {}
    private record Place(int spots, Set<String> takes, boolean shared, boolean tunnel, float under, float delay, boolean silent, List<Step> steps, String in, String out) {}
    private record Out(String group, UUID door, long at) {}

    private static final Map<String, Place> places = new ConcurrentHashMap<>();
    /** The soldiers inside, by group of doors. */
    private static final Map<String, NbtList> inside = new LinkedHashMap<>();
    private static final Map<UUID, UUID> going = new HashMap<>();
    private static final List<Out> leaving = new ArrayList<>();
    private static final Place NONE = new Place(0, Set.of(), false, false, 0, 0, false, List.of(), "", "");

    private Garrison() {}

    /** Soldiers of computer armies count as one squad once they are picked to man a bunker together. */
    private static final Map<UUID, String> crews = new HashMap<>();
    /** When somebody last threatened this bunker. */
    private static final Map<UUID, Long> alarm = new HashMap<>();
    private static final Set<UUID> held = new HashSet<>();
    private static int crew;

    public static void clear() { inside.clear(); going.clear(); leaving.clear(); crews.clear(); alarm.clear(); held.clear(); }

    private static String team(LivingEntity w) { return crews.getOrDefault(w.getUuid(), Hold.team(w)); }

    /** Is this soldier in some building right now? */
    public static boolean holds(UUID id) { return held.contains(id); }

    /** He is only counted again from now on. */
    public static void drop(UUID id) {
        if (!held.remove(id)) return;
        crews.remove(id);
        for (NbtList l : inside.values()) l.removeIf(e -> ((NbtCompound) e).getCompound("body").containsUuid("UUID") && ((NbtCompound) e).getCompound("body").getUuid("UUID").equals(id));
        inside.values().removeIf(NbtList::isEmpty);
    }

    private static Place place(String ebps) {
        return ebps == null ? NONE : places.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.own(k);
            if (b == null) b = UaFiles.read(k);
            if (b == null) return NONE;
            Rgd r = Rgd.parse(b);
            String e = "squad_hold_ext";
            int n = (int) r.num(0, e, "nr_available_spots");
            if (n <= 0 || r.bool(e, "holds_produced_squads")) return NONE;
            Set<String> takes = new HashSet<>();
            for (int i = 1; i <= 8; i++) { String t = r.str(e, String.format("acceptable_type_%02d", i), "$REF"); if (t != null && t.contains("transport_")) takes.add(Blueprints.base(t).replaceFirst("^tp_", "")); }
            List<Step> steps = new ArrayList<>();
            boolean silent = r.root.get(Rgd.hash(e)) instanceof Map<?, ?> m && !mods(m, "modifiers_no_squads").isEmpty();
            if (silent && r.root.get(Rgd.hash(e)) instanceof Map<?, ?> m) for (int i = 1; i <= 5; i++) {
                Map<String, Double> x = mods(m, String.format("modifiers_squad_%02d", i));
                if (x.isEmpty()) break;
                int guns = 0;
                for (int h = 1; h <= 3; h++) if (x.getOrDefault(String.format("enable_hardpoint_%02d", h), 1.0) > 0) guns++;
                Step was = steps.isEmpty() ? new Step(3, 1, 1, 0) : steps.get(steps.size() - 1);
                boolean says = x.keySet().stream().anyMatch(s -> s.startsWith("enable_hardpoint"));
                steps.add(new Step(says ? guns : was.guns, x.getOrDefault("max_damage_weapon_modifier", was.hit), x.getOrDefault("health_maximum_modifier", was.tough), x.getOrDefault("health_regeneration_modifier", was.heal)));
            }
            return new Place(n, takes, r.bool(e, "shared_with_other_same_type_units"), r.bool(e, "underground_tunnel"), r.num(0, e, "underground_time"), r.num(0, e, "unload_delay"), silent, steps, String.valueOf(r.str(e, "load_event")), String.valueOf(r.str(e, "unload_event")));
        });
    }

    private static Map<String, Double> mods(Map<?, ?> ext, String list) {
        Map<String, Double> l = new HashMap<>();
        if (ext.get(Rgd.hash(list)) instanceof Map<?, ?> m) for (Object o : m.values()) if (o instanceof Map<?, ?> x && x.get(Rgd.hash("$REF")) instanceof String t && !t.contains("no_modifier") && x.get(Rgd.hash("value")) instanceof Number v) l.put(Blueprints.base(t), v.doubleValue());
        return l;
    }

    private static String ebps(Census.Rec r) { if (r.live instanceof StructureEntity s) return ebps(s); var row = Blueprints.building(r.ebp, r.faction); return row == null ? null : row.ebps(); }
    private static String ebps(StructureEntity s) { return s.row() == null ? null : s.row().ebps(); }

    private static String group(StructureEntity s) {
        Place p = place(ebps(s));
        String army = s.faction() + "|" + s.owner();
        return p.shared ? "S|" + army + "|" + Blueprints.base(ebps(s)) : p.tunnel ? "T|" + army : "B|" + s.getUuid();
    }

    private static boolean on() { return Match.settings().on(WorldOption.GARRISON); }
    public static boolean opens(StructureEntity s) { return on() && s.built() && place(ebps(s)).spots > 0; }

    private static int used(NbtList l) {
        Map<String, Integer> m = new HashMap<>();
        for (NbtElement e : l) m.put(((NbtCompound) e).getString("team"), ((NbtCompound) e).getInt("spots"));
        return m.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static int teams(StructureEntity s) {
        Set<String> t = new HashSet<>();
        for (NbtElement e : inside.getOrDefault(group(s), new NbtList())) if (!place(ebps(s)).tunnel || ((NbtCompound) e).getString("at").equals(s.getUuidAsString())) t.add(((NbtCompound) e).getString("team"));
        return t.size();
    }

    private static int room(StructureEntity s) {
        Place p = place(ebps(s));
        if (!p.tunnel || p.shared) return p.spots;
        int n = 0;
        String g = group(s);
        for (Census.Rec r : Census.all()) if (r.live instanceof StructureEntity x && x.isAlive() && x.built() && group(x).equals(g)) n += place(ebps(x)).spots;
        return n;
    }

    private static boolean fits(StructureEntity s, LivingEntity w) {
        if (!opens(s) || w instanceof VehicleEntity && place(ebps(s)).takes.stream().noneMatch(t -> t.contains("tank") || t.contains("dreadnought"))) return false;
        Place p = place(ebps(s));
        int need = Hold.spots(w, p.takes);
        if (need < 0) return false;
        NbtList l = inside.getOrDefault(group(s), new NbtList());
        String t = team(w);
        for (NbtElement e : l) if (((NbtCompound) e).getString("team").equals(t)) return true;
        return used(l) + need <= room(s);
    }

    /** The nearest building of yours that takes these men; the one you look at comes first. */
    static StructureEntity find(ServerPlayerEntity p, LivingEntity w, StructureEntity looked) {
        if (looked != null && fits(looked, w)) return looked;
        StructureEntity best = null;
        double d = 90 * 90;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.live instanceof StructureEntity s && DowWorld.sameBase(p, s.owner()) && fits(s, w)) { double x = s.squaredDistanceTo(w); if (x < d) { d = x; best = s; } }
        return best;
    }

    static StructureEntity looked(ServerPlayerEntity p) {
        Vec3d a = p.getEyePos(), b = a.add(p.getRotationVec(1).multiply(48));
        var h = net.minecraft.entity.projectile.ProjectileUtil.raycast(p, a, b, new Box(a, b).expand(4), e -> e instanceof StructureEntity s && DowWorld.sameBase(p, s.owner()) && opens(s), 48 * 48);
        return h == null ? null : (StructureEntity) h.getEntity();
    }

    static void send(List<Census.Rec> q, StructureEntity s) { for (Census.Rec r : q) if (r.live != null) going.put(r.id, s.getUuid()); }

    private static boolean enter(StructureEntity s, LivingEntity w) {
        if (!fits(s, w)) return false;
        NbtCompound n = new NbtCompound(), b = new NbtCompound();
        if (!w.saveSelfNbt(b)) return false;
        Place p = place(ebps(s));
        n.put("body", b);
        n.putString("team", team(w));
        n.putInt("spots", Math.max(1, Hold.spots(w, p.takes)));
        n.putString("at", s.getUuidAsString());
        n.putInt("f", s.faction());
        inside.computeIfAbsent(group(s), k -> new NbtList()).add(n);
        if (w.getWorld() instanceof ServerWorld sw) flash(sw, w, p.in);
        Mapped.halt(w.getUuid());
        held.add(w.getUuid());
        w.discard();
        return true;
    }

    private static void flash(ServerWorld w, Entity e, String event) {
        if (event.length() > 5 && ApocNet.show(w, event, e.getPos(), null, 1)) return;
        w.spawnParticles(ParticleTypes.POOF, e.getX(), e.getY() + 1, e.getZ(), 6, 0.3, 0.5, 0.3, 0.02);
    }

    /** Sneak and use an empty hand on the building: everyone inside comes out here. With nobody inside, gates and tunnels take you yourself to the next one. */
    public static boolean use(ServerPlayerEntity p, StructureEntity s) {
        if (!opens(s) || !DowWorld.sameBase(p, s.owner())) return false;
        String g = group(s);
        Place pl = place(ebps(s));
        if (inside.containsKey(g) && !inside.get(g).isEmpty()) { int n = out(s); say(p, n + (n == 1 ? " squad is" : " squads are") + " coming out here.", Formatting.GREEN); return true; }
        if (!pl.shared && !pl.tunnel) { say(p, "Nobody is inside. Pick squads in the army panel (J), look at this building and press Get in.", Formatting.YELLOW); return true; }
        List<Census.Rec> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.built && (r.live instanceof StructureEntity x ? group(x).equals(g) : r.owner != null && r.owner.equals(s.owner()) && r.faction == s.faction() && (pl.shared ? Blueprints.base(r.ebp).equals(Blueprints.base(ebps(s))) : place(ebps(r)).tunnel))) l.add(r);
        l.sort(Comparator.comparing(r -> r.id));
        int i = 0;
        while (i < l.size() && !l.get(i).id.equals(s.getUuid())) i++;
        if (l.size() < 2) { say(p, "It leads to your other buildings of this kind. Build a second one.", Formatting.YELLOW); return true; }
        Census.Rec to = l.get((i + 1) % l.size());
        ServerWorld w = s.getServer().getOverworld();
        w.getChunk(to.pos());
        BlockPos at = step(w, to.pos(), to.live == null ? 5 : to.live.getWidth() / 2 + 2, 0);
        flash(p.getServerWorld(), p, pl.in);
        p.teleport(w, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYaw(), p.getPitch());
        flash(w, p, pl.out);
        return true;
    }

    private static BlockPos step(ServerWorld w, BlockPos c, double r, int k) {
        double a = k * 2.4;
        r += k * 0.08;
        BlockPos at = DowWorld.surface(w, (int) Math.floor(c.getX() + Math.cos(a) * r), (int) Math.floor(c.getZ() + Math.sin(a) * r));
        return at;
    }

    /** Squad by squad, with UA's pause between two of them; men who came in by another tunnel need their time below. */
    private static int out(StructureEntity s) {
        String g = group(s);
        Place p = place(ebps(s));
        long now = s.getWorld().getTime();
        Map<String, Boolean> teams = new LinkedHashMap<>();
        for (NbtElement e : inside.getOrDefault(g, new NbtList())) teams.merge(((NbtCompound) e).getString("team"), ((NbtCompound) e).getString("at").equals(s.getUuidAsString()), (a, b) -> a || b);
        // tunnels join a computer army's bunkers too, but each one only calls its own crew
        if (s.owner() == null) teams.values().removeIf(here -> !here);
        leaving.removeIf(o -> o.group.equals(g));
        int i = 0;
        for (var t : teams.entrySet()) leaving.add(new Out(g + "\n" + t.getKey(), s.getUuid(), now + (long) ((t.getValue() ? 0 : p.under * 20) + i++ * Math.min(10, p.delay) * 20)));
        return teams.size();
    }

    private static void release(ServerWorld w, StructureEntity s, String group, String team, float health) {
        NbtList l = inside.get(group);
        if (l == null) return;
        int k = 0;
        boolean said = false;
        for (int i = l.size() - 1; i >= 0; i--) {
            NbtCompound n = l.getCompound(i);
            if (team != null && !n.getString("team").equals(team)) continue;
            l.remove(i);
            if (n.getCompound("body").containsUuid("UUID")) { held.remove(n.getCompound("body").getUuid("UUID")); crews.remove(n.getCompound("body").getUuid("UUID")); }
            Entity x = EntityType.getEntityFromNbt(n.getCompound("body"), w).orElse(null);
            if (x == null) continue;
            BlockPos at = step(w, s.getBlockPos(), s.getWidth() / 2 + 2, k++);
            if (Math.abs(at.getY() - s.getY()) > 8) at = new BlockPos(at.getX(), s.getBlockY() + 1, at.getZ());
            x.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, s.getYaw(), 0);
            if (health < 1 && x instanceof LivingEntity m) m.setHealth(Math.max(1, m.getHealth() * health));
            w.spawnEntity(x);
            if (x instanceof WarriorEntity m && m.owner() == null) { m.order(null, null); m.setHome(at); }
            else if (x instanceof WarriorEntity m) { m.clearFollow(); m.order(at, null); m.setHome(at); if (!said) { said = true; Speech.answer(m, "unloadtransport"); } }
            flash(w, x, place(ebps(s)).out);
        }
        if (l.isEmpty()) inside.remove(group);
    }

    /** The building goes down. Whoever has no other way out stumbles from the ruin. */
    public static void fall(StructureEntity s) {
        if (!(s.getWorld() instanceof ServerWorld w) || place(ebps(s)).spots <= 0) return;
        String g = group(s);
        if (!inside.containsKey(g)) return;
        if (!g.startsWith("B|")) for (Census.Rec r : Census.all()) if (r.live instanceof StructureEntity x && x != s && x.isAlive() && x.built() && group(x).equals(g)) return;
        release(w, s, g, null, 0.6f);
    }

    /** Squads in there, for the army's limit. */
    static void count(Map<Integer, Set<String>> teams) { inside.values().forEach(l -> { for (NbtElement e : l) teams.computeIfAbsent(((NbtCompound) e).getInt("f"), k -> new HashSet<>()).add(((NbtCompound) e).getString("team")); }); }

    private static Step now(StructureEntity s) {
        Place p = place(ebps(s));
        int n = p.silent ? teams(s) : 0;
        return n == 0 || p.steps.isEmpty() ? null : p.steps.get(Math.min(n, p.steps.size()) - 1);
    }

    public static double tough(StructureEntity s) { if (inside.isEmpty()) return 1; Step x = now(s); return x == null ? 1 : Math.max(1, x.tough); }

    /** Once a second. */
    static void tick(MinecraftServer server) {
        ServerWorld w = server.getOverworld();
        long now = w.getTime();
        for (var e : new LinkedHashMap<>(going).entrySet()) {
            Census.Rec m = Census.get(e.getKey()), b = Census.get(e.getValue());
            if (m == null || b == null || m.live == null || !(b.live instanceof StructureEntity s) || !s.isAlive() || !fits(s, m.live)) { going.remove(e.getKey()); crews.remove(e.getKey()); continue; }
            double d = Math.hypot(m.live.getX() - s.getX(), m.live.getZ() - s.getZ());
            if (d < s.getWidth() / 2 + m.live.getWidth() / 2 + 3.5) { going.remove(e.getKey()); enter(s, m.live); continue; }
            if (m.live instanceof WarriorEntity x) { if (x.orderPos() == null || !x.orderPos().isWithinDistance(s.getBlockPos(), 3)) x.order(s.getBlockPos(), null); } else if (m.live instanceof VehicleEntity x) x.order(s.getBlockPos(), null);
        }
        for (Out o : new ArrayList<>(leaving)) {
            if (now < o.at && o.at - now < 6000) continue;
            leaving.remove(o);
            if (w.getEntity(o.door) instanceof StructureEntity s && s.isAlive()) { int i = o.group.indexOf('\n'); release(w, s, o.group.substring(0, i), o.group.substring(i + 1), 1); }
        }
        if (on() && now / 20 % 3 == 0) man(w, now);
        if (inside.isEmpty()) return;
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !(r.live instanceof StructureEntity s) || !s.isAlive() || !s.built() || !place(ebps(r)).silent) continue;
            Step x = now(s);
            if (x == null) continue;
            if (x.heal > 0 && s.getHealth() < s.getMaxHealth()) s.heal(Scale.points(x.heal));
            if (x.guns > 0) fire(w, s, x);
        }
    }

    /** Men of this army inside its buildings around here, so that nobody replaces them while they sit there. */
    public static int men(int f, BlockPos base) {
        int n = 0;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.owner == null && r.faction == f && r.live instanceof StructureEntity s && Math.hypot(r.x - base.getX(), r.z - base.getZ()) < 70) for (NbtElement e : inside.getOrDefault(group(s), new NbtList())) if (((NbtCompound) e).getString("at").equals(s.getUuidAsString())) n++;
        return n;
    }

    private static final int SEE = 60, RUN = 45, CREW = 5;

    /** Computer armies man their bunkers when enemies come: the building closest to the enemy first, a squad for every step UA gives it, and half the men stay outside. They come out when it has been quiet for a while, or before it falls. */
    private static void man(ServerWorld w, long now) {
        Map<UUID, Long> seen = new HashMap<>();
        record Post(StructureEntity s, double d) {}
        List<Post> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || r.owner != null || !(r.live instanceof StructureEntity s) || !s.isAlive() || !opens(s) || s.getWorld() != w) continue;
            Place p = place(ebps(s));
            if (!p.silent || p.steps.isEmpty() || p.takes.stream().noneMatch(t -> t.contains("infantry"))) continue;
            LivingEntity foe = w.getEntitiesByClass(LivingEntity.class, Box.of(s.getPos(), SEE * 2, 50, SEE * 2), e -> e.isAlive() && !(e instanceof StructureEntity) && !e.isSpectator() && !(e instanceof net.minecraft.entity.player.PlayerEntity q && q.isCreative()) && s.isEnemy(e)).stream().min(Comparator.comparingDouble(e -> e.squaredDistanceTo(s))).orElse(null);
            if (foe != null) seen.put(s.getUuid(), now); else if (alarm.containsKey(s.getUuid())) seen.put(s.getUuid(), alarm.get(s.getUuid()));
            boolean manned = teams(s) > 0, falling = s.getHealth() < s.getMaxHealth() * 0.15f;
            if (manned && (falling || now - seen.getOrDefault(s.getUuid(), 0L) > 800) && leaving.stream().noneMatch(o -> o.door.equals(s.getUuid()))) { out(s); continue; }
            if (foe != null && !falling) l.add(new Post(s, foe.squaredDistanceTo(s)));
        }
        alarm.clear();
        alarm.putAll(seen);
        l.sort(Comparator.comparingDouble(Post::d));
        for (Post q : l) {
            StructureEntity s = q.s;
            Set<String> on = new HashSet<>();
            going.forEach((m, b) -> { if (b.equals(s.getUuid())) on.add(crews.getOrDefault(m, m.toString())); });
            int want = place(ebps(s)).steps.size() - teams(s) - on.size();
            if (want <= 0) continue;
            List<WarriorEntity> near = new ArrayList<>();
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && r.owner == null && r.faction == s.faction() && r.live instanceof WarriorEntity m && m.isAlive() && !m.boss() && !m.hasVehicle() && !m.getCommandTags().contains("apoc_lurk") && m.squaredDistanceTo(s) < RUN * RUN) near.add(m);
            int busy = (int) near.stream().filter(m -> going.containsKey(m.getUuid())).count() + men(s.faction(), s.getBlockPos()), all = near.size() - (int) near.stream().filter(m -> going.containsKey(m.getUuid())).count() + busy;
            near.removeIf(m -> going.containsKey(m.getUuid()) || m.baseRole() == null || m.baseRole().row().tier().equals("commander") || Hold.spots(m, place(ebps(s)).takes) < 0);
            int free = Math.min(near.size(), all / 2 - busy);
            if (free < Math.min(3, CREW)) continue;
            near.sort(Comparator.comparingDouble(m -> m.squaredDistanceTo(s)));
            // one squad a turn: the next one follows three seconds later
            String t = "ai" + now + "_" + crew++;
            for (int i = 0; i < Math.min(CREW, free); i++) { WarriorEntity m = near.get(i); crews.put(m.getUuid(), t); going.put(m.getUuid(), s.getUuid()); m.setTarget(null); }
        }
    }

    private static void fire(ServerWorld w, StructureEntity s, Step x) {
        double far = Scale.reach(ebps(s), 32);
        LivingEntity foe = w.getEntitiesByClass(LivingEntity.class, Box.of(s.getPos(), far * 2, 40, far * 2), e -> e.isAlive() && !(e instanceof StructureEntity) && s.isEnemy(e) && e.squaredDistanceTo(s) < far * far).stream().min(Comparator.comparingDouble(e -> e.squaredDistanceTo(s))).orElse(null);
        if (foe == null) return;
        float n = (float) (Scale.guns(s, foe, x.guns) * x.hit);
        if (n <= 0) return;
        foe.timeUntilRegen = 0;
        Scale.fixed = n;
        try { foe.damage(w.getDamageSources().mobAttack(s), n); } finally { Scale.fixed = -1; }
        Vec3d a = s.getPos().add(0, s.getHeight() * 0.6, 0), b = foe.getPos().add(0, foe.getHeight() * 0.6, 0), v = b.subtract(a).normalize();
        for (double i = s.getWidth() / 2; i < a.distanceTo(b); i += 1.6) w.spawnParticles(ParticleTypes.CRIT, a.x + v.x * i, a.y + v.y * i, a.z + v.z * i, 1, 0, 0, 0, 0);
        Siege.spark(w, b, s, foe);
    }

    public static NbtCompound write() { NbtCompound n = new NbtCompound(); inside.forEach((k, l) -> n.put(k, l.copy())); return n; }
    public static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) inside.put(k, n.getList(k, NbtElement.COMPOUND_TYPE).copy()); for (NbtList l : inside.values()) for (NbtElement e : l) { NbtCompound b = ((NbtCompound) e).getCompound("body"); if (b.containsUuid("UUID")) held.add(b.getUuid("UUID")); } }

    private static void say(ServerPlayerEntity p, String s, Formatting f) { p.sendMessage(Text.literal(s).formatted(f), true); }
}
