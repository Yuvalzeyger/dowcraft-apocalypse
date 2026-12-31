package gg.dowcraft.apoc.kit;

import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Morale;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.DowData;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Runs UA's abilities: for you, for soldiers and tanks, and the ones that are always on. */
public final class Cast {
    /** An ability's damage is being dealt: it has been worked out already. */
    public static boolean dealing;

    private static final class Run {
        /** It has happened at least once: an instant ability must not be dropped before its one moment. */
        boolean did;
        Ability a;
        ServerWorld w;
        LivingEntity by, target;
        Vec3d at;
        int side;
        long start, end, next;
        boolean shown;
    }

    private static final List<Run> runs = new ArrayList<>();
    private static final Map<String, Long> ready = new HashMap<>();
    private static final Map<UUID, String> toggled = new HashMap<>();
    public static int casts;
    /** For the self test: how often something was hurt, changed or shaken by an ability somebody used. */
    public static int harms, alters;

    private Cast() {}

    public static void clear() { runs.clear(); ready.clear(); needs.clear(); role.clear(); owned.clear(); toggled.clear(); Buffs.clear(); casts = 0; }

    // ---- who may

    private static Set<String> techs(LivingEntity e, int side) {
        UUID o = e instanceof ServerPlayerEntity ? gg.dowcraft.apoc.ai.Avatar.side(e.getUuid()) >= 0 ? null : e.getUuid() : e instanceof WarriorEntity w ? w.owner() : e instanceof VehicleEntity v ? v.owner() : null;
        return o != null ? Tech.of(o) : gg.dowcraft.apoc.ai.Commander.techs().getOrDefault(side, Set.of());
    }

    // ---- what an ability waits for

    /** One research UA names: the item behind it, or a hero level, or a tier of the Headquarters, or nothing anybody can get. */
    private record Need(Tech.Item item, int hero, int tier, boolean free) {}
    private static final Map<String, Need> needs = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.regex.Pattern HERO = java.util.regex.Pattern.compile("commander_level(\\d)"), HQ = java.util.regex.Pattern.compile("hq_?(\\d)$");

    private static Need need(String r) {
        return needs.computeIfAbsent(r, k -> {
            String b = gg.dowcraft.apoc.files.Blueprints.base(k).toLowerCase(java.util.Locale.ROOT);
            java.util.regex.Matcher m = HERO.matcher(b);
            // our heroes stop at level 7, UA has a few things at 8
            if (b.startsWith("ua_commander_level") && m.find()) return new Need(null, Math.min(7, Integer.parseInt(m.group(1))), 0, false);
            for (Map.Entry<String, String> e : gg.dowcraft.apoc.files.UaUnits.tierItem.entrySet()) if (b.equalsIgnoreCase(e.getValue())) return new Need(null, 0, Character.getNumericValue(e.getKey().charAt(e.getKey().length() - 1)), false);
            Tech.Item i = Tech.get(k) != null ? Tech.get(k) : Tech.named(b);
            if (i != null) return new Need(i, 0, 0, false);
            m = HQ.matcher(b);
            if (m.find()) return new Need(null, 0, Integer.parseInt(m.group(1)) + 1, false);
            // the three paths of an Inquisitor Lord: his spell books are the real price
            return new Need(null, 0, 0, k.startsWith("addons/") && !b.contains("hq"));
        });
    }

    private static boolean has(Need n, Set<String> have) {
        if (n.item != null) return have.contains(n.item.id());
        if (n.hero > 0) for (String h : have) { java.util.regex.Matcher m = HERO.matcher(h); if (m.find() && Integer.parseInt(m.group(1)) >= n.hero) return true; }
        return n.free;
    }

    private static String name(Need n) { return n.item != null ? n.item.name() : n.hero > 0 ? "Hero: Level " + n.hero : ""; }

    /** The research it still waits for, empty if a newer one replaced it or nobody can get it, or null. */
    public static String waits(Ability a, Set<String> have) {
        String first = null;
        for (String n : a.needs()) {
            if (n.startsWith("@e:")) {
                boolean any = false;
                List<String> names = new ArrayList<>();
                for (String x : n.substring(3).split("\\|")) { Need e = need(x); any |= has(e, have); if (!name(e).isEmpty() && !names.contains(name(e))) names.add(name(e)); }
                if (any) continue;
                if (names.isEmpty()) return "";
                if (first == null) first = String.join(" or ", names);
                continue;
            }
            if (n.startsWith("@")) continue;
            boolean not = n.startsWith("!");
            Need r = need(not ? n.substring(1) : n);
            if (r.tier > 0 || has(r, have) != not) continue;
            if (not || name(r).isEmpty()) return "";
            // of several levels the highest is the one that counts
            if (first == null || first.startsWith("Hero: Level") && name(r).startsWith("Hero: Level") && name(r).compareTo(first) > 0) first = name(r);
        }
        return first;
    }

    private static String plain(String ebp) {
        for (gg.dowcraft.Sheets.PartRow r : gg.dowcraft.Sheets.PARTS) if (gg.dowcraft.apoc.files.Blueprints.base(r.ebps()).equalsIgnoreCase(ebp)) { gg.dowcraft.DowData.Faction f = gg.dowcraft.DowData.faction(r.faction()); gg.dowcraft.DowData.Part q = f == null ? null : f.part(r.id()); if (q != null) return q.name(); }
        return ebp.replace('_', ' ');
    }

    /** What is still missing before a soldier has this ability at all: research, a level, wargear, a tier, a building. Null: he has it. Empty: never, or something better took its place. */
    public static String lock(Ability a, Set<String> have, int tier, java.util.function.Predicate<String> stands) {
        String r = waits(a, have);
        if (r != null) return r;
        for (String n : a.needs()) {
            if (n.startsWith("@s:")) {
                String[] l = n.substring(3).split("\\|");
                boolean any = false;
                for (String x : l) any |= x.endsWith("_hq") || stands.test(x);
                if (!any) return plain(l[0]);
            } else if (n.startsWith("@p:")) {
                if (!n.equals("@p:0") && !stands.test(n)) return n.substring(3) + " Orks";
            } else if (!n.startsWith("@") && !n.startsWith("!")) {
                int t = need(n).tier;
                if (t > tier) return "Tier " + gg.dowcraft.apoc.files.UaUnits.roman(t);
            } else if (n.startsWith("!") && need(n.substring(1)).tier > 0 && need(n.substring(1)).tier <= tier) return "";
        }
        return null;
    }

    private static String lock(ServerPlayerEntity p, Ability a) { int f = DowWorld.playerFaction(p); return lock(a, Tech.of(p.getUuid()), level(f), x -> x.startsWith("@p:") ? gg.dowcraft.apoc.tech.Stock.orkCount(p) >= Integer.parseInt(x.substring(3)) : count(f, x) > 0); }

    /** Abilities a soldier does not have yet, each once, with what gives it. */
    public static List<String> later(List<Ability> all, java.util.function.Function<Ability, String> lock) {
        Map<String, String> l = new java.util.LinkedHashMap<>();
        Set<String> now = new java.util.HashSet<>();
        for (Ability a : all) { String s = lock.apply(a); if (s == null) now.add(a.name()); else if (!s.isEmpty()) l.putIfAbsent(a.name(), s); }
        List<String> out = new ArrayList<>();
        l.forEach((k, v) -> { if (!now.contains(k)) out.add(k + " (" + v + ")"); });
        return out;
    }

    /** What anybody has who starts with nothing: no research, no level, only a Headquarters. */
    public static String fresh(Ability a) { return lock(a, Set.of(), 1, x -> false); }

    private static String lack(Ability a) {
        for (String n : a.needs()) if (n.startsWith("@s:")) return "it needs a building, " + plain(n.substring(3).split("\\|")[0]) + ".";
        return "UA asks for more buildings, squads or held points first.";
    }

    private static final Map<String, Integer> standing = new HashMap<>();
    private static long counted = -999;

    /** How many buildings and squads of each kind every army has, counted once a second. */
    private static int count(int side, String what) {
        long now = Match.server() == null ? 0 : Match.server().getTicks();
        if (now - counted >= 20 || now < counted) {
            counted = now;
            standing.clear();
            Set<String> seen = new java.util.HashSet<>();
            for (Census.Rec r : Census.all()) {
                if (r.kind == Census.Kind.BUILDING) { if (r.built) standing.merge(r.faction + "|" + gg.dowcraft.apoc.files.Blueprints.base(r.ebp).toLowerCase(java.util.Locale.ROOT), 1, Integer::sum); }
                else if (r.squad <= 0 || seen.add(r.faction + ":" + r.owner + ":" + r.squad)) standing.merge(r.faction + "|" + gg.dowcraft.apoc.files.Blueprints.base(r.sbp).toLowerCase(java.util.Locale.ROOT), 1, Integer::sum);
            }
            for (DowState.Point p : DowWorld.state(Match.server()).points) if (p.owner >= 0) standing.merge(p.owner + "|@" + (p.type == 1 ? "critical" : p.type == 2 ? "relic" : "point"), 1, Integer::sum);
        }
        return standing.getOrDefault(side + "|" + what, 0);
    }

    private static int level(int side) {
        int t = gg.dowcraft.apoc.ai.Commander.tier(side);
        for (DowState.Choice c : DowWorld.state(Match.server()).choices.values()) if (c.faction == side) t = Math.max(t, c.tier);
        return t;
    }

    /** The rest of what UA asks before an ability works: buildings, squads, add-ons, health, held places. */
    public static boolean met(Ability a, LivingEntity e, int side) {
        for (String n : a.needs()) {
            if (!n.startsWith("@")) {
                boolean not = n.startsWith("!");
                int t = need(not ? n.substring(1) : n).tier;
                if (t > 0 && (level(side) >= t) == not) return false;
                continue;
            }
            String v = n.substring(3);
            switch (n.charAt(1)) {
                case 's' -> { boolean any = false; for (String x : v.split("\\|")) any |= count(side, x) > 0; if (!any) return false; }
                case 'n' -> { if (count(side, v) > 0) return false; }
                case 'q' -> { int i = v.indexOf(':'); if (count(side, v.substring(i + 1)) < Integer.parseInt(v.substring(0, i))) return false; }
                case 'h' -> { if (e.getHealth() < e.getMaxHealth() * Float.parseFloat(v)) return false; }
                case 'o' -> { int i = v.indexOf(':'); if (count(side, v.contains("relic") ? "@relic" : v.contains("critical") ? "@critical" : "@point") < Integer.parseInt(v.substring(0, i))) return false; }
                case 'p' -> { if (e instanceof ServerPlayerEntity q && gg.dowcraft.apoc.tech.Stock.orkCount(q) < Integer.parseInt(v)) return false; }
                default -> {}
            }
        }
        return true;
    }

    /** What buildings do to everybody around them, as UA wrote it: taint, synapse, radiation, auras of shrines and icons. A quarter of them each time. */
    private static void buildings(ServerWorld w, long now) {
        if (!Match.settings().on(WorldOption.TRAITS)) return;
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.kind != Census.Kind.BUILDING || !(r.live instanceof StructureEntity s) || !s.isAlive() || !s.built() || s.isWall() || (r.id.hashCode() & 3) != turn) continue;
            wounds(s, 2);
            Set<String> have = null;
            for (Ability a : Ability.of(s.row() == null ? null : s.row().ebps())) {
                if (!a.passive() || a.changes().isEmpty() && a.most() <= 0 || a.radius() > 400) continue;
                if (have == null) have = techs(s, r.faction);
                if (waits(a, have) == null && met(a, s, r.faction)) once(s, a, r.faction, now);
            }
        }
    }

    private static String unit(LivingEntity e) {
        if (e instanceof WarriorEntity w) return w.baseRole() == null ? null : w.baseRole().row().ebps();
        if (e instanceof VehicleEntity v) return v.row() == null ? null : v.row().ebps();
        if (e instanceof ServerPlayerEntity p) { DowData.Role r = DowWorld.playerRole(p); return r == null ? null : r.row().ebps(); }
        return null;
    }

    // ---- casting

    public static void start(LivingEntity by, Ability a, LivingEntity target, Vec3d at, int side) { start(by, a, target, at, side, 0, by.getWorld().getTime()); }

    private static void start(LivingEntity by, Ability a, LivingEntity target, Vec3d at, int side, int depth, long from) {
        if (!(by.getWorld() instanceof ServerWorld w) || depth > 12 || runs.size() > 400) return;
        Run r = new Run();
        r.a = a; r.w = w; r.by = by; r.target = target; r.at = at; r.side = side;
        r.start = r.next = from + (long) (a.delay() * 20);
        r.end = r.start + (long) (Math.min(120, Math.max(0, a.duration())) * 20);
        runs.add(r);
        casts++;
        if (a.stray() > 0 && at != null) r.at = at.add((w.random.nextDouble() * 2 - 1) * a.stray(), 0, (w.random.nextDouble() * 2 - 1) * a.stray());
        Vec3d to = at != null ? at : target != null ? target.getPos().add(0, target.getHeight() / 2, 0) : null;
        Ability.Look look = a.look();
        boolean there = to != null && (at != null || !a.self() && target != null && target != by);
        boolean ua = ApocNet.show(w, look.start(), there && depth > 0 ? to : by.getPos(), there && depth > 0 ? null : by, 1);
        if (to != null) ua |= ApocNet.show(w, look.mark(), at != null ? at : target.getPos(), null, 1);
        if (depth == 0 && a.duration() < 600) gg.dowcraft.apoc.world.Speech.shout(by, "ability/" + a.id().toLowerCase(java.util.Locale.ROOT));
        if (depth == 0 && !ua) {
            w.playSound(null, by.getBlockPos(), voice(a), SoundCategory.PLAYERS, 0.9f, 0.9f + w.random.nextFloat() * 0.2f);
            if (to != null && to.squaredDistanceTo(by.getPos()) > 4) line(w, by.getEyePos(), to, a);
        }
        if (a.changes().stream().anyMatch(c -> c.type().equals("health_resurrect_modifier"))) {
            Census.Rec me = Census.get(by.getUuid());
            java.util.UUID own = by instanceof ServerPlayerEntity sp ? sp.getUuid() : by instanceof WarriorEntity we ? we.owner() : by instanceof VehicleEntity ve ? ve.owner() : me == null ? null : me.owner;
            int up = gg.dowcraft.apoc.world.Bodies.raise(w, to != null ? to : by.getPos(), Math.max(8, a.radius()), side, own);
            if (by instanceof ServerPlayerEntity sp) sp.sendMessage(Text.literal(up == 0 ? "Nobody of yours lies here." : up + " rise again.").formatted(up == 0 ? Formatting.YELLOW : Formatting.GREEN), true);
        }
        if (!a.child().isEmpty()) { Ability c = Ability.get(a.child()); if (c != null && c != a) start(by, c, target, at, side, depth + 1, r.start); }
        if (!a.spawns().isEmpty()) spawn(by, a, to == null ? by.getPos() : to, side, depth, r.start);
    }

    /** Mines, bombs and beacons: what the thing left behind can do happens where it lies. */
    private static void spawn(LivingEntity by, Ability a, Vec3d at, int side, int depth, long from) {
        String f = a.spawns().replace('\\', '/').toLowerCase(java.util.Locale.ROOT).replaceAll("\\.(lua|rgd)$", "");
        Ability boom = Ability.blast("attrib/" + f + ".rgd");
        if (boom != null) start(by, boom, null, at, side, depth + 1, from + 100);
        for (Ability x : Ability.of("attrib/" + f + ".rgd")) if (x != a) start(by, x, null, at, side, depth + 1, from);
    }

    public static void tick(MinecraftServer s) {
        if (runs.isEmpty() && s.getTicks() % 10 != 0) return;
        for (int i = runs.size() - 1; i >= 0; i--) {
            if (i >= runs.size()) continue;
            Run r = runs.get(i);
            long now = r.w.getTime();
            Buffs.now(now);
            if (now < r.next) continue;
            boolean over = now > r.end && now > r.start && r.did;
            if (r.by.isRemoved() || r.by.isDead() && r.at == null || over) { runs.remove(i); continue; }
            apply(r, now);
            r.did = true;
            r.next = now + Math.max(5, (long) (r.a.refresh() * 20));
            if (r.next > r.end) runs.remove(r);
        }
        if (s.getTicks() % 10 == 0) soldiers(s);
        if (s.getTicks() % 20 == 14) for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) { always(p); tell(p); }
    }

    private static boolean fits(String filter, int side, int other, LivingEntity by, LivingEntity x) {
        boolean own = x == by || other >= 0 && other == side, ally = own || other >= 0 && side >= 0 && Teams.allied(other, side);
        return switch (filter) { case "own" -> own; case "allied" -> ally; case "enemy" -> !ally && (other >= 0 || x instanceof net.minecraft.entity.mob.Monster || x instanceof MobEntity m && m.getTarget() != null); default -> true; };
    }

    public static float blastReach() { return reach(); }
    private static float reach() { return switch ((int) Match.settings().get(WorldOption.BLASTS)) { case 0 -> 25; case 1 -> 50; case 2 -> 100; default -> 400; }; }

    private static void apply(Run r, long now) {
        Ability a = r.a;
        List<LivingEntity> hit = new ArrayList<>();
        // where it happens: around whoever uses it, on the one he aimed at, or on the ground there
        Vec3d mid = a.aimed() && !a.self() ? r.at != null ? r.at : r.target != null ? r.target.getPos() : r.by.getPos() : r.at != null && !a.self() ? r.at : r.by.getPos();
        float rad = Math.min(reach(), a.radius());
        if (rad < 0.6f) {
            LivingEntity one = a.aimed() && !a.self() && r.target != null ? r.target : r.by;
            if (one.isAlive() && fits(a.filter(), r.side, Siege.side(one), r.by, one)) hit.add(one);
        } else for (LivingEntity x : r.w.getEntitiesByClass(LivingEntity.class, Box.of(mid, rad * 2, Math.min(24, rad * 2), rad * 2), x -> x.isAlive() && !x.isSpectator())) {
            if (x.squaredDistanceTo(mid) > (rad + x.getWidth() / 2) * (rad + x.getWidth() / 2) || !fits(a.filter(), r.side, Siege.side(x), r.by, x)) continue;
            hit.add(x);
        }
        int n = 0;
        for (LivingEntity x : hit) {
            String armour = Scale.armourOf(x);
            if (!a.only().isEmpty() && !a.only().contains(armour) && Census.get(x.getUuid()) != null) continue;
            if (n++ > (a.passive() ? 60 : 500)) break;
            boolean foe = !fits("allied", r.side, Siege.side(x), r.by, x);
            if (a.most() > 0 && (foe || Match.settings().on(WorldOption.FRIENDLY_FIRE))) {
                float ua = (a.least() + r.w.random.nextFloat() * Math.max(0, a.most() - a.least())) * (a.pierce().isEmpty() ? 1 : a.pierce().getOrDefault(armour, 20f) / 100);
                float d = Scale.ability(ua) / Scale.toughness(x);
                if (x instanceof ServerPlayerEntity && d > 8) d = 8 + (d - 8) * 0.3f;
                if (d > 0.05f) {
                    x.timeUntilRegen = 0;
                    if (!a.passive()) harms++;
                    dealing = true;
                    try { x.damage(r.w.getDamageSources().indirectMagic(r.by, r.by), d); } finally { dealing = false; }
                }
            }
            if (foe && x instanceof WarriorEntity w && a.morale() != 0) Morale.shake(w, a.morale());
            if (foe && a.force() > 12 && !(x instanceof StructureEntity) && !(x instanceof VehicleEntity)) {
                double push = Math.min(1.5, a.force() / 38.0 * Math.sqrt(25 / Math.max(10, Traits.of(unit(x)).mass())));
                Vec3d away = x.getPos().subtract(mid).multiply(1, 0, 1);
                away = away.lengthSquared() < 0.01 ? new Vec3d(r.w.random.nextDouble() - 0.5, 0, r.w.random.nextDouble() - 0.5) : away;
                x.addVelocity(away.normalize().x * push * 0.6, 0.25 + push * 0.35, away.normalize().z * push * 0.6);
                x.velocityModified = true;
            }
            if (!a.passive() && (a.changes().stream().anyMatch(c -> !c.type().endsWith("_event")) || foe && a.morale() != 0 && x instanceof WarriorEntity)) alters++;
            change(x, a, now, r.end);
        }
        if (!a.passive()) show(r, mid, rad, hit);
    }

    private static void change(LivingEntity x, Ability a, long now, long end) {
        boolean quick = false;
        for (Ability.Change c : a.changes()) {
            if (c.type().endsWith("_event")) continue;
            long till = c.lasts() > 0 ? now + (long) (c.lasts() * 20) : a.passive() ? now + 50 : Math.max(now + 20, Math.min(now + (long) (a.refresh() * 20) + 10, end + 10));
            if (a.refresh() > a.duration() && !a.passive()) till = Math.max(till, end);
            Buffs.put(x.getUuid(), a.id(), c.type(), c.how(), c.value(), till);
            quick |= c.type().equals("speed_maximum_modifier") || c.type().equals("enable_movement") || c.type().equals("health_maximum_modifier");
        }
        if (quick) Match.hurry(x);
    }

    // ---- soldiers, tanks, and what is always on

    private static int turn;

    private static void soldiers(MinecraftServer s) {
        ServerWorld w = s.getOverworld();
        long now = w.getTime();
        Buffs.now(now);
        turn = (turn + 1) % 4;
        buildings(w, now);
        for (Census.Rec r : new ArrayList<>(Census.all())) {
            if (r.live == null || r.kind == Census.Kind.BUILDING || r.kind == Census.Kind.WORKER || !r.live.isAlive() || (r.id.hashCode() & 3) != turn) continue;
            LivingEntity e = r.live;
            wounds(e, 2);
            String u = unit(e);
            List<Ability> l = Ability.of(u);
            if (l.isEmpty()) continue;
            Set<String> have = null;
            String team = r.kind == Census.Kind.WARRIOR && r.squad > 0 ? "s" + r.squad : r.id.toString();
            LivingEntity foe = e instanceof MobEntity m ? m.getTarget() : null;
            if (e instanceof MobEntity m && Buffs.mad(r.id) && w.random.nextInt(2) == 0) {
                LivingEntity pal = w.getEntitiesByClass(LivingEntity.class, e.getBoundingBox().expand(12), x -> x != e && x.isAlive() && Siege.side(x) == r.faction && !(x instanceof StructureEntity)).stream().findFirst().orElse(null);
                if (pal != null) m.setTarget(pal);
            }
            if (Buffs.unarmed(r.id, true) && Buffs.unarmed(r.id, false) && e instanceof MobEntity m) m.setTarget(null);
            for (Ability a : l) {
                if (!a.passive() && (foe == null || !foe.isAlive() || Buffs.mute(r.id))) continue;
                String key = team + "|" + a.id();
                if (a.passive() ? a.changes().isEmpty() && a.most() <= 0 : ready.getOrDefault(key, 0L) > now || ready.getOrDefault(team, 0L) > now) continue;
                // one bearer of an aura per squad is enough
                if (a.passive() && a.radius() > 0.6f) { if (ready.getOrDefault(key, 0L) > now) continue; ready.put(key, now + 36); }
                if (have == null) have = techs(e, r.faction);
                if (waits(a, have) != null || !met(a, e, r.faction)) continue;
                if (a.passive()) { once(e, a, r.faction, now); continue; }
                if (!wise(e, a, foe, r.faction, w)) continue;
                boolean help = a.kind();
                start(e, a, help ? a.radius() > 0.6f ? null : e : foe, help ? null : a.ground() || a.radius() > 0.6f ? foe.getPos() : null, r.faction);
                ready.put(key, now + (long) (Math.max(8, a.recharge()) * 20 * Match.mul(r.faction, "ability_recharge_modifier", r.ebp, r.id) * Match.settings().get(WorldOption.SLOW_COOLDOWN)));
                ready.put(team, now + 120 + w.random.nextInt(100));
                break;
            }
        }
    }

    private static String team(LivingEntity e) { Census.Rec r = Census.get(e.getUuid()); return r != null && r.kind == Census.Kind.WARRIOR && r.squad > 0 ? "s" + r.squad : e.getUuidAsString(); }

    /** For UA's own tactics: recharged, researched and allowed? */
    public static boolean ready(LivingEntity e, Ability a, int side) {
        long now = e.getWorld().getTime();
        String t = team(e);
        return ready.getOrDefault(t + "|" + a.id(), 0L) <= now && ready.getOrDefault(t, 0L) <= now && waits(a, techs(e, side)) == null && met(a, e, side);
    }

    public static void use(LivingEntity e, Ability a, LivingEntity at, Vec3d spot, int side) {
        gg.dowcraft.apoc.world.Stealth.acted(e);
        long now = e.getWorld().getTime();
        String t = team(e);
        start(e, a, at, spot != null ? spot : at != null && (a.ground() || a.radius() > 0.6f) ? at.getPos() : null, side);
        ready.put(t + "|" + a.id(), now + (long) (Math.max(4, a.recharge()) * 20 * Match.settings().get(WorldOption.SLOW_COOLDOWN)));
        ready.put(t, now + 40);
    }

    /** Would a good player press the button now? */
    private static boolean wise(LivingEntity e, Ability a, LivingEntity foe, int side, ServerWorld w) {
        double d = Math.sqrt(e.squaredDistanceTo(foe));
        if (a.id().contains("run!") || !a.spawns().isEmpty() && a.most() <= 0) return false;
        if (a.cost()[0] + a.cost()[1] + a.cost()[2] + a.cost()[3] > 0 && w.random.nextInt(6) != 0) return false;
        if (a.kind()) {
            boolean heals = a.changes().stream().anyMatch(c -> c.type().equals("health_regeneration_modifier"));
            return d < 24 && (!heals || e.getHealth() < e.getMaxHealth() * 0.7f);
        }
        if (a.aimed() && d > Math.max(3, a.range()) || !a.aimed() && d > Math.max(3, a.radius())) return false;
        if (foe instanceof StructureEntity && a.pierce().getOrDefault(Scale.armourOf(foe), 0f) < 30) return false;
        if (a.radius() < 3) return true;
        Vec3d at = a.aimed() ? foe.getPos() : e.getPos();
        int foes = 0, friends = 0;
        for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, Box.of(at, a.radius() * 2, 8, a.radius() * 2), LivingEntity::isAlive)) { int o = Siege.side(x); if (o >= 0 && (o == side || Teams.allied(o, side))) friends++; else foes++; }
        return foes >= 2 && (a.filter().equals("enemy") || friends == 0) || foe instanceof ServerPlayerEntity && w.random.nextInt(4) == 0;
    }

    private static void once(LivingEntity e, Ability a, int side, long now) {
        Run r = new Run();
        r.a = a; r.w = (ServerWorld) e.getWorld(); r.by = e; r.side = side; r.start = now; r.end = now + 40;
        apply(r, now);
    }

    /** Healing and bleeding that abilities cause, for the given number of seconds. */
    private static void wounds(LivingEntity e, float seconds) {
        UUID id = e.getUuid();
        double up = Buffs.add(id, "health_regeneration_modifier"), down = Buffs.add(id, "health_degeneration_modifier");
        if (up > 0 && e.getHealth() < e.getMaxHealth()) e.heal(Scale.points(up) * seconds);
        if (down > 0 || up < 0) {
            dealing = true;
            try { e.damage(e.getDamageSources().magic(), Math.max(0.1f, Scale.points(Math.max(down, -up)) * 2 * seconds / Scale.toughness(e))); } finally { dealing = false; }
        }
    }

    private static void always(ServerPlayerEntity p) {
        int f = DowWorld.playerFaction(p);
        String u = f < 0 ? null : unit(p);
        if (u == null || !p.isAlive()) return;
        long now = p.getServerWorld().getTime();
        Buffs.now(now);
        for (Ability a : Ability.of(u)) if (a.passive() && !a.changes().isEmpty() && waits(a, Tech.of(p.getUuid())) == null && met(a, p, f)) once(p, a, f, now);
        wounds(p, 1);
        String t = toggled.get(p.getUuid());
        Ability a = t == null ? null : Ability.get(t);
        if (a != null) once(p, a, f, now);
    }

    // ---- you

    private static final java.util.Set<String> LEAPS = java.util.Set.of("jump_pack");

    /** Your buttons: a jump pack first if you have one, then those of UA's abilities you really have by now. */
    public static List<Ability> buttons(ServerPlayerEntity p, DowData.Role r) { return Ability.active(r.row().ebps()).stream().filter(a -> lock(p, a) == null).toList(); }

    /** The others, with what gives them. */
    public static List<String> later(ServerPlayerEntity p, DowData.Role r) { return later(Ability.active(r.row().ebps()), a -> lock(p, a)); }

    /** Why this one can't leap or teleport yet, or null. */
    public static String grounded(String ebps, ServerPlayerEntity p, Set<String> have) {
        for (String n : gg.dowcraft.apoc.files.UaUnits.jumpNeeds(ebps)) {
            if (n.startsWith("ebps")) {
                String b = gg.dowcraft.apoc.files.Blueprints.base(n);
                if (p == null || gg.dowcraft.apoc.world.Census.all().stream().anyMatch(x -> x.built && x.ebp.equals(b) && p.getUuid().equals(x.owner))) continue;
                return "Needs a " + gg.dowcraft.apoc.files.UaUnits.nameOf("attrib/" + n + ".rgd") + ".";
            }
            Need x = need(n);
            if (x.tier > 0 || has(x, have)) continue;
            return name(x).isEmpty() ? "Not possible yet." : (gg.dowcraft.apoc.files.UaUnits.teleports(ebps) ? "Teleporting" : "Leaping") + " needs " + name(x) + " (K)";
        }
        return null;
    }

    private static boolean leaps(DowData.Role r) { return LEAPS.contains(r.row().ability()); }

    public static void press(ServerPlayerEntity p, int slot) {
        if (slot == 1 && Warp.drive(p)) return;
        DowData.Role r = DowWorld.playerRole(p);
        if (r == null || p.getVehicle() instanceof VehicleEntity && slot == 0) { gg.dowcraft.world.Abilities.playerUse(p); return; }
        if (leaps(r)) { if (slot == 0) { String no = Buffs.grounded(p.getUuid()) ? "Something holds you down: no jumping now." : grounded(r.row().ebps(), p, Tech.of(p.getUuid())); if (no != null) { say(p, no, Formatting.YELLOW); return; } gg.dowcraft.world.Abilities.playerUse(p); return; } slot--; }
        List<Ability> l = buttons(p, r);
        if (slot >= l.size()) {
            if (slot > 0) return;
            List<String> n = later(p, r);
            if (n.isEmpty()) gg.dowcraft.world.Abilities.playerUse(p); else say(p, "No ability yet. First: " + n.get(0), Formatting.YELLOW);
            return;
        }
        use(p, l.get(slot));
    }

    /** True when R belongs to UA's abilities for this soldier. */
    public static boolean takesR(ServerPlayerEntity p) {
        DowData.Role r = DowWorld.playerRole(p);
        return r != null && !leaps(r) && !(p.getVehicle() instanceof VehicleEntity) && !Ability.active(r.row().ebps()).isEmpty();
    }

    private static void say(ServerPlayerEntity p, String s, Formatting f) { p.sendMessage(Text.literal(s).formatted(f), true); }

    private static void use(ServerPlayerEntity p, Ability a) {
        gg.dowcraft.apoc.world.Stealth.acted(p);
        int f = DowWorld.playerFaction(p);
        ServerWorld w = p.getServerWorld();
        long now = w.getTime(), at = ready.getOrDefault(p.getUuid() + "|" + a.id(), 0L);
        String wait = waits(a, Tech.of(p.getUuid()));
        if (wait != null) { say(p, wait.isEmpty() ? a.name() + " was replaced by newer research." : a.name() + " needs research: " + wait + " (K)", Formatting.YELLOW); return; }
        if (!met(a, p, f)) { say(p, a.name() + " can't be used yet: " + lack(a), Formatting.YELLOW); return; }
        if (a.act().equals("toggled")) { boolean on = a.id().equals(toggled.get(p.getUuid())); if (on) { toggled.remove(p.getUuid()); Buffs.drop(p.getUuid(), a.id()); } else toggled.put(p.getUuid(), a.id()); say(p, a.name() + (on ? " off" : " on"), Formatting.GOLD); return; }
        if (at > now) { say(p, a.name() + ": " + ((at - now) / 20 + 1) + " s", Formatting.GRAY); return; }
        if (Buffs.mute(p.getUuid())) { say(p, "You can't use abilities right now.", Formatting.RED); return; }
        double[] c = a.cost(), special = {c[4], c[2], c[3], 0, 0, 0, 1};
        String no = Stock.refuse(p, special);
        if (no != null) { say(p, no, Formatting.RED); return; }
        DowState.Choice ch = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        int req = (int) Math.ceil(c[0]), pow = (int) Math.ceil(c[1]);
        if (ch != null && (ch.bankReq < req || ch.bankPow < pow)) { say(p, a.name() + " costs " + (req > 0 ? req + " Requisition " : "") + (pow > 0 ? pow + " Power" : ""), Formatting.RED); return; }
        LivingEntity target = null;
        Vec3d spot = null;
        if (a.aimed()) {
            float reach = Math.max(4, a.range());
            target = look(p, reach, x -> fits(a.filter(), f, Siege.side(x), p, x) || a.filter().equals("enemy") && Siege.side(x) < 0);
            if (target == null && a.kind()) target = p;
            if (target != null && (a.radius() > 0.6f || a.ground())) spot = target.getPos();
            if (target == null) {
                if (a.radius() < 0.6f && !a.ground()) { say(p, "Aim " + a.name() + " at a target within " + (int) reach + " blocks.", Formatting.YELLOW); return; }
                net.minecraft.util.hit.HitResult h = p.raycast(reach, 1, false);
                spot = h.getPos();
                if (h.getType() == net.minecraft.util.hit.HitResult.Type.MISS) { net.minecraft.util.math.BlockPos g = DowWorld.surface(w, (int) Math.floor(spot.x), (int) Math.floor(spot.z)); if (g.getY() < spot.y) spot = new Vec3d(spot.x, g.getY(), spot.z); }
            }
        }
        if (ch != null) { ch.bankReq -= req; ch.bankPow -= pow; }
        Stock.take(p, special);
        String ebp = gg.dowcraft.apoc.files.Blueprints.base(DowWorld.playerRole(p).row().ebps());
        ready.put(p.getUuid() + "|" + a.id(), now + (long) (Math.max(1, a.recharge()) * 20 * Match.mul(f, "ability_recharge_modifier", ebp, p.getUuid()) * Match.settings().get(WorldOption.SLOW_COOLDOWN)));
        start(p, a, target, spot, f);
        p.swingHand(net.minecraft.util.Hand.MAIN_HAND, true);
        say(p, a.name() + "!", Formatting.GOLD);
        tell(p);
    }

    /** The powers of a hero who isn't you, for his panel. */
    public static NbtList powers(ServerPlayerEntity p, WarriorEntity h) {
        NbtList l = new NbtList();
        long now = h.getWorld().getTime();
        for (Ability a : Ability.active(h.baseRole().row().ebps())) if (lock(p, a) == null && !a.act().equals("toggled")) {
            NbtCompound s = new NbtCompound();
            s.putString("id", a.id());
            s.putString("name", a.name());
            s.putInt("left", (int) Math.max(0, (ready.getOrDefault(team(h) + "|" + a.id(), 0L) - now + 19) / 20));
            s.putInt("req", (int) Math.ceil(a.cost()[0]));
            s.putInt("pow", (int) Math.ceil(a.cost()[1]));
            s.putBoolean("aim", a.aimed());
            l.add(s);
        }
        return l;
    }

    /** Tells a hero of yours to use a power on what you look at. */
    public static String bid(ServerPlayerEntity p, WarriorEntity h, String id) {
        Ability a = Ability.active(h.baseRole().row().ebps()).stream().filter(x -> x.id().equals(id)).findFirst().orElse(null);
        if (a == null || lock(p, a) != null) return "He can't do that yet.";
        int f = h.faction();
        long now = h.getWorld().getTime(), at = ready.getOrDefault(team(h) + "|" + a.id(), 0L);
        if (!met(a, h, f)) return a.name() + " can't be used yet: " + lack(a);
        if (at > now) return a.name() + ": " + ((at - now) / 20 + 1) + " s";
        if (Buffs.mute(h.getUuid())) return "He can't use abilities right now.";
        double[] c = a.cost(), special = {c[4], c[2], c[3], 0, 0, 0, 1};
        String no = Stock.refuse(p, special);
        if (no != null) return no;
        DowState.Choice ch = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        int req = (int) Math.ceil(c[0]), pow = (int) Math.ceil(c[1]);
        if (!p.isCreative() && ch != null && (ch.bankReq < req || ch.bankPow < pow)) return a.name() + " costs " + (req > 0 ? req + " Requisition " : "") + (pow > 0 ? pow + " Power" : "");
        LivingEntity target = null;
        Vec3d spot = null;
        if (a.aimed()) {
            target = look(p, 64, x -> x != h && fits(a.filter(), f, Siege.side(x), h, x) || a.filter().equals("enemy") && Siege.side(x) < 0);
            if (target == null && a.kind()) target = h;
            if (target != null && (a.radius() > 0.6f || a.ground())) spot = target.getPos();
            if (target == null) {
                if (a.radius() < 0.6f && !a.ground()) return "Look at a target for " + a.name() + " first.";
                net.minecraft.util.hit.HitResult r = p.raycast(64, 1, false);
                if (r.getType() == net.minecraft.util.hit.HitResult.Type.MISS) return "Look at the ground where it should happen.";
                spot = r.getPos();
            }
            double far = Math.sqrt(h.squaredDistanceTo(spot != null ? spot : target.getPos()));
            if (far > Math.max(4, a.range()) + 1) return "Bring him closer: " + (int) Math.ceil(far - a.range()) + " blocks.";
        }
        if (!p.isCreative()) { if (ch != null) { ch.bankReq -= req; ch.bankPow -= pow; } Stock.take(p, special); }
        ready.put(team(h) + "|" + a.id(), now + (long) (Math.max(1, a.recharge()) * 20 * Match.mul(f, "ability_recharge_modifier", gg.dowcraft.apoc.files.Blueprints.base(h.baseRole().row().ebps()), h.getUuid()) * Match.settings().get(WorldOption.SLOW_COOLDOWN)));
        start(h, a, target, spot, f);
        return a.name() + "!";
    }

    private static LivingEntity look(ServerPlayerEntity p, double reach, java.util.function.Predicate<LivingEntity> ok) {
        Vec3d eye = p.getEyePos(), dir = p.getRotationVec(1);
        double wall = p.raycast(reach, 1, false).getPos().distanceTo(eye) + 1;
        return p.getServerWorld().getEntitiesByClass(LivingEntity.class, p.getBoundingBox().stretch(dir.multiply(reach)).expand(2), x -> x != p && x.isAlive() && !x.isSpectator() && ok.test(x)).stream()
            .filter(x -> x.getBoundingBox().expand(0.6).raycast(eye, eye.add(dir.multiply(reach))).map(h -> h.distanceTo(eye) <= wall).orElse(false)).min(Comparator.comparingDouble(p::squaredDistanceTo)).orElse(null);
    }

    /** What the buttons on your screen show. */
    private static final Map<UUID, String> role = new HashMap<>();
    private static final Map<UUID, Set<String>> owned = new HashMap<>();

    /** Says so when a level, wargear or research gives you a new ability. */
    private static void news(ServerPlayerEntity p, DowData.Role r) {
        Set<String> now = new java.util.LinkedHashSet<>();
        for (Ability a : buttons(p, r)) now.add(a.name());
        Set<String> old = owned.put(p.getUuid(), now);
        if (!r.row().id().equals(role.put(p.getUuid(), r.row().id())) || old == null) return;
        now = new java.util.LinkedHashSet<>(now);
        now.removeAll(old);
        for (String s : now) p.sendMessage(Text.literal("New ability: ").formatted(Formatting.GRAY).append(Text.literal(s).formatted(Formatting.GOLD)));
    }

    public static void tell(ServerPlayerEntity p) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "kit");
        NbtList l = new NbtList();
        DowData.Role r = DowWorld.playerFaction(p) < 0 ? null : DowWorld.playerRole(p);
        if (r != null) {
            long now = p.getServerWorld().getTime();
            news(p, r);
            if (leaps(r)) { NbtCompound s = new NbtCompound(); s.putString("name", "Jump pack"); s.putString("icon", "-"); l.add(s); }
            for (Ability a : buttons(p, r)) {
                NbtCompound s = new NbtCompound();
                s.putString("name", a.name());
                s.putString("icon", a.icon());
                String wait = waits(a, Tech.of(p.getUuid()));
                if (wait != null) s.putString("wait", wait.isEmpty() ? "-" : wait);
                s.putInt("left", (int) Math.max(0, (ready.getOrDefault(p.getUuid() + "|" + a.id(), 0L) - now + 19) / 20));
                s.putInt("full", (int) Math.max(1, a.recharge()));
                if (a.id().equals(toggled.get(p.getUuid()))) s.putBoolean("on", true);
                l.add(s);
            }
        }
        n.put("l", l);
        PlanNet.send(p, n);
    }

    // ---- what it looks and sounds like

    private static boolean says(Ability a, String... w) { String s = a.id() + " " + a.shot().toLowerCase(java.util.Locale.ROOT); for (String x : w) if (s.contains(x)) return true; return false; }

    private static ParticleEffect dust(Ability a) {
        if (says(a, "smoke")) return ParticleTypes.CAMPFIRE_COSY_SMOKE;
        if (says(a, "frag", "krak", "bomb", "missile", "rocket", "barrage", "artillery", "mine", "detonat", "explod")) return ParticleTypes.EXPLOSION;
        if (says(a, "fire", "flame", "inferno", "hell", "melta", "burn", "meteor")) return ParticleTypes.FLAME;
        if (says(a, "lightning", "smite", "storm", "emp", "shock", "haywire", "gauss", "solar")) return ParticleTypes.ELECTRIC_SPARK;
        if (says(a, "nurgle", "plague", "rot", "toxin", "poison", "acid", "blight", "virus")) return ParticleTypes.ITEM_SLIME;
        if (says(a, "warp", "bolt_of", "doom", "psy", "chaos", "daemon", "mind", "curse", "corrupt", "soul")) return ParticleTypes.SOUL_FIRE_FLAME;
        if (says(a, "flash", "light", "faith", "divine", "holy", "emperor", "heal", "shield")) return ParticleTypes.END_ROD;
        if (a.kind()) return ParticleTypes.HAPPY_VILLAGER;
        return a.most() > 0 ? ParticleTypes.CRIT : ParticleTypes.ENCHANT;
    }

    private static SoundEvent voice(Ability a) {
        if (says(a, "grenade", "bomb", "missile", "rocket")) return SoundEvents.ENTITY_SNOWBALL_THROW;
        if (says(a, "fire", "flame", "inferno", "burn")) return SoundEvents.ENTITY_BLAZE_SHOOT;
        if (says(a, "lightning", "smite", "storm", "emp")) return SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT;
        if (says(a, "cry", "shout", "roar", "waagh", "rally", "litany", "hymn")) return SoundEvents.EVENT_RAID_HORN.value();
        if (a.kind()) return SoundEvents.BLOCK_BEACON_POWER_SELECT;
        return a.most() > 0 ? SoundEvents.ENTITY_EVOKER_CAST_SPELL : SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE;
    }

    private static void line(ServerWorld w, Vec3d a, Vec3d b, Ability x) {
        ParticleEffect p = dust(x) == ParticleTypes.EXPLOSION ? ParticleTypes.SMOKE : dust(x);
        int n = (int) Math.min(40, a.distanceTo(b) * 1.5);
        boolean arc = says(x, "grenade", "bomb");
        for (int i = 1; i < n; i++) { double t = i / (double) n; Vec3d q = a.lerp(b, t); w.spawnParticles(p, q.x, q.y + (arc ? Math.sin(t * Math.PI) * Math.min(4, n / 8.0) : 0), q.z, 1, 0, 0, 0, 0); }
    }

    private static void show(Run r, Vec3d mid, float rad, List<LivingEntity> hit) {
        Ability.Look look = r.a.look();
        boolean again = r.shown && r.a.refresh() < 0.9f, ua = !again && ApocNet.show(r.w, look.ground(), mid, null, 1);
        if (!look.hit().isEmpty()) { int n = 0; for (LivingEntity x : hit) if (n < 10 && !again && ApocNet.show(r.w, look.hit(), x.getPos().add(0, x.getHeight() * 0.5, 0), x, 1)) { n++; ua = true; } }
        if (ua || look.any() && hit.isEmpty() && look.ground().isEmpty() || again && look.any()) { r.shown = true; return; }
        ParticleEffect p = dust(r.a);
        if (rad > 0.6f) {
            int n = (int) MathHelper.clamp(rad * 3, 6, 50);
            // the big ones are seen from far away and fill their whole circle
            if (rad > 16 && r.a.most() > 0 && !r.shown) for (int i = 0; i < Math.min(60, rad * 0.8); i++) {
                double a = i * 2.4, q = rad * Math.sqrt(i / Math.min(60, rad * 0.8));
                for (ServerPlayerEntity o : r.w.getPlayers()) r.w.spawnParticles(o, ParticleTypes.EXPLOSION_EMITTER, true, mid.x + Math.cos(a) * q, mid.y + 1.5, mid.z + Math.sin(a) * q, 1, 0, 0, 0, 0);
            }
            if (p == ParticleTypes.EXPLOSION) { r.w.spawnParticles(p, mid.x, mid.y + 0.8, mid.z, (int) MathHelper.clamp(rad * 1.5, 2, 24), rad / 3, 0.5, rad / 3, 0); if (!r.shown) r.w.playSound(null, mid.x, mid.y, mid.z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, Math.min(3, 0.6f + rad / 8), 1); }
            else if (p == ParticleTypes.CAMPFIRE_COSY_SMOKE) r.w.spawnParticles(p, mid.x, mid.y + 0.5, mid.z, n, rad / 2.5, 0.6, rad / 2.5, 0.005);
            else for (int i = 0; i < n; i++) { double a = i * Math.PI * 2 / n; r.w.spawnParticles(p, mid.x + Math.cos(a) * rad, mid.y + 0.3, mid.z + Math.sin(a) * rad, 1, 0.1, 0.1, 0.1, 0.01); }
        }
        int k = 0;
        for (LivingEntity x : hit) if (k++ < 16) r.w.spawnParticles(p == ParticleTypes.EXPLOSION ? ParticleTypes.SMOKE : p, x.getX(), x.getY() + x.getHeight() * 0.6, x.getZ(), 5, x.getWidth() / 2, x.getHeight() / 3, x.getWidth() / 2, 0.02);
        r.shown = true;
    }
}
