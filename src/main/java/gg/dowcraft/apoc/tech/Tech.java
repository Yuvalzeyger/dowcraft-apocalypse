package gg.dowcraft.apoc.tech;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * UA's researches and building add-ons: what they need, what they block and what they change. The list is read from the UA folder
 * (see UaUnits); this class keeps who has what, runs the work and puts the changes on the army.
 */
public final class Tech {
    /** One change, already turned into something Mods understands. self = only the building it was researched in. */
    public record Effect(String type, int usage, boolean exclusive, double value, String target) {}

    /** needs: "tech:x", a building's id, "tier:n" or "any:a|b". not: techs that rule this one out. */
    public record Item(String id, String race, boolean addon, List<String> at, String name, List<String> help, String icon, int req, int power, float seconds, List<String> needs, List<String> not, List<Effect> effects, int tier) {}

    private static final Map<String, Item> all = new LinkedHashMap<>();

    private static final class Job { UUID player, building; String item; double left, whole; }

    private static final Map<UUID, Set<String>> done = new HashMap<>();
    private static final List<Job> jobs = new ArrayList<>();
    private static final Map<String, List<Integer>> applied = new HashMap<>();
    private static boolean dirty = true;
    /** What the asker has: the server fills it in before a check, the player's own screen from the last news. */
    private static final ThreadLocal<Set<String>> asker = new ThreadLocal<>();
    public static volatile Set<String> mine = Set.of();

    private Tech() {}

    // ---- the list

    public static void add(Item i) { all.put(i.id(), i); base.put(i.id(), i); }
    /** The same with UA's own prices, whatever somebody set in the Cost Editor. */
    private static final Map<String, Item> base = new LinkedHashMap<>();
    public static Item original(String id) { return base.get(id); }
    public static List<Item> everything() { return List.copyOf(base.values()); }
    public static void reprice(Map<String, int[]> m) {
        for (Item i : List.copyOf(base.values())) {
            int[] p = m.get(i.id());
            all.replace(i.id(), p == null ? i : new Item(i.id(), i.race(), i.addon(), i.at(), i.name(), i.help(), i.icon(), p[0], p[1], i.seconds(), i.needs(), i.not(), i.effects(), i.tier()));
        }
    }
    public static Item get(String id) { return all.get(id); }
    public static List<Item> of(String race) { List<Item> l = new ArrayList<>(); for (Item i : all.values()) if (i.race().equals(race) && !i.at().get(0).startsWith("unit:") && !gg.dowcraft.apoc.world.Outposts.is(i)) l.add(i); return l; }
    /** With what only a listening post can have. */
    public static List<Item> every(String race) { List<Item> l = new ArrayList<>(); for (Item i : all.values()) if (i.race().equals(race) && !i.at().get(0).startsWith("unit:")) l.add(i); return l; }
    /** Others may ask for it; it changes nothing by itself. */
    public static void know(UUID player, String id) { of(player).add(id); dirty = true; }
    /** Levels and wargear of one kind of unit. */
    public static List<Item> gear(String unit) { List<Item> l = new ArrayList<>(); for (Item i : all.values()) if (i.at().contains("unit:" + unit)) l.add(i); return l; }
    /** By UA's file name alone. */
    public static Item named(String base) { for (Item i : all.values()) if (Blueprints.base(i.id()).equalsIgnoreCase(base)) return i; return null; }
    /** A present: his at once, unless he has it or chose something against it. */
    public static void gift(ServerPlayerEntity p, Item i) { Set<String> have = of(p.getUuid()); if (have.contains(i.id()) || blocked(i, have) != null) return; if (i.at().get(0).startsWith("unit:")) gain(p, i); else { have.add(i.id()); dirty = true; } say(p, "Yours for free: " + i.name(), Formatting.GOLD); }
    public static int count() { return all.size(); }
    public static boolean on() { return !all.isEmpty(); }

    // ---- requirements

    public static void ask(Set<String> have) { asker.set(have); }
    private static final ThreadLocal<Integer> askerPop = new ThreadLocal<>();
    /** The same questions for an army nobody plays. */
    public static void ask(int faction, int people) { askPop(people); askerOwn.set(own(faction)); }
    public static void askPop(int n) { askerPop.set(n); }
    private static int pop() { Integer n = askerPop.get(); return n == null ? (int) Math.round(Stock.mine[0] + Stock.mine[4]) : n; }
    private static final ThreadLocal<Set<String>> askerOwn = new ThreadLocal<>();
    /** What the player's own screen knows about the points he holds. */
    public static volatile Set<String> mineOwn = Set.of();
    /** Before a check for this player: how many Orks he has and which kinds of points he holds. */
    public static void ask(ServerPlayerEntity p) { askPop(Stock.orkCount(p)); askerOwn.set(own(DowWorld.playerFaction(p))); }
    private static boolean own(String n) { Set<String> s = askerOwn.get(); return (s == null ? mineOwn : s).contains(n); }
    /** The kinds of points a side holds, and those this world has none of. */
    public static Set<String> own(int f) {
        Set<String> s = new HashSet<>();
        if (gg.dowcraft.apoc.world.Outer.holds(f, 2) || !gg.dowcraft.apoc.world.Outer.any(2)) s.add("own:relic");
        if (gg.dowcraft.apoc.world.Outer.holds(f, 1) || !gg.dowcraft.apoc.world.Outer.any(1)) s.add("own:critical");
        return s;
    }
    private static boolean special(String s) { return s.startsWith("own:") || s.startsWith("tech:") || s.startsWith("any:") || s.startsWith("pop:"); }

    private static Set<String> have() { Set<String> s = asker.get(); return s == null ? mine : s; }

    /** The needs the original mod can check by itself. */
    public static List<String> plain(List<String> needs) {
        boolean odd = false;
        for (String s : needs) odd |= special(s);
        if (!odd) return needs;
        List<String> l = new ArrayList<>();
        for (String s : needs) if (!special(s)) l.add(s);
        return l;
    }

    /** The rest of them, by name. */
    public static List<String> missing(String race, List<String> needs, Set<String> built, int tier) {
        List<String> l = new ArrayList<>();
        Set<String> have = have();
        for (String s : needs) {
            if (s.startsWith("tech:")) { if (!have.contains(s.substring(5))) l.add(name(race, s)); }
            else if (s.startsWith("pop:") || s.startsWith("own:")) { if (!met(s, have, built, tier)) l.add(name(race, s)); }
            else if (s.startsWith("any:")) {
                boolean ok = false;
                List<String> names = new ArrayList<>();
                for (String o : s.substring(4).split("\\|")) { ok |= met(o, have, built, tier); names.add(name(race, o)); }
                if (!ok) l.add(String.join(" or ", names));
            }
        }
        return l;
    }

    private static boolean met(String n, Set<String> have, Set<String> built, int tier) {
        if (n.startsWith("tech:")) return have.contains(n.substring(5));
        if (n.startsWith("own:")) return own(n);
        if (n.startsWith("tier:")) return tier >= Integer.parseInt(n.substring(5));
        if (n.startsWith("pop:")) return pop() >= Integer.parseInt(n.substring(4));
        if (n.startsWith("any:")) { for (String o : n.substring(4).split("\\|")) if (met(o, have, built, tier)) return true; return false; }
        return built.contains(n);
    }

    public static String name(String race, String n) {
        if (n.startsWith("tech:")) { Item i = all.get(n.substring(5)); return i == null ? n.substring(n.lastIndexOf('/') + 1).replace('_', ' ') : i.name(); }
        if (n.startsWith("tier:")) { Sheets.TierRow r = DowData.tierRow(race, Integer.parseInt(n.substring(5))); return r == null ? "Tier " + gg.dowcraft.apoc.files.UaUnits.roman(Integer.parseInt(n.substring(5))) : DowData.tierName(r); }
        if (n.startsWith("pop:")) return n.substring(4) + " Orks";
        if (n.equals("own:relic")) return "a relic point";
        if (n.equals("own:critical")) return "a critical point (in the End)";
        DowData.Faction f = DowData.faction(race);
        DowData.Part p = f == null ? null : f.part(n);
        return p == null ? n : p.name();
    }

    /** Everything that stands in the way of this item, by name. */
    public static List<String> stops(Item i, Set<String> have, Set<String> built, int tier) {
        List<String> l = new ArrayList<>();
        for (String n : i.needs()) {
            if (met(n, have, built, tier)) continue;
            if (n.startsWith("any:")) { List<String> o = new ArrayList<>(); for (String x : n.substring(4).split("\\|")) o.add(name(i.race(), x)); l.add(String.join(" or ", o)); }
            else l.add(name(i.race(), n));
        }
        return l;
    }

    /** The one you already chose instead, or null. */
    public static Item blocked(Item i, Set<String> have) {
        for (String n : i.not()) if (have.contains(n)) return all.get(n);
        for (String h : have) { Item o = all.get(h); if (o != null && o.not().contains(i.id())) return o; }
        return null;
    }

    // ---- players

    public static Set<String> of(UUID player) { return done.computeIfAbsent(player, k -> new LinkedHashSet<>()); }

    public static Set<String> built(ServerPlayerEntity p) {
        Set<String> s = new HashSet<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && p.getUuid().equals(r.owner)) for (Sheets.PartRow x : Sheets.PARTS) if (Blueprints.base(x.ebps()).equals(r.ebp)) s.add(x.id());
        return s;
    }

    /** The player pressed Research. */
    public static void order(ServerPlayerEntity p, String id) {
        MinecraftServer s = p.getServer();
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        Item i = all.get(id);
        if (c == null || i == null || !Sheets.FACTIONS.get(c.faction).id().equals(i.race())) return;
        Set<String> have = of(p.getUuid());
        if (have.contains(id)) return;
        if (!Match.allowed(c.faction, i.addon() ? "addon" : "research", i.id())) { say(p, "The match rules don't allow that.", Formatting.RED); return; }
        for (Job j : jobs) if (j.player.equals(p.getUuid()) && j.item.equals(id)) return;
        Item no = blocked(i, have);
        if (no != null) { say(p, "You chose " + no.name() + " instead.", Formatting.RED); return; }
        ask(p);
        List<String> stop = stops(i, have, built(p), c.tier);
        if (!stop.isEmpty()) { say(p, "Needs: " + String.join(", ", stop), Formatting.RED); return; }
        // the first free building that does this work
        UUID at = null;
        boolean any = false;
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !p.getUuid().equals(r.owner) || !stands(i, r.ebp)) continue;
            any = true;
            if (jobs.stream().noneMatch(j -> r.id.equals(j.building))) { at = r.id; break; }
        }
        if (at == null) { say(p, any ? "Every building that can do it is busy." : "Needs: " + String.join(" or ", i.at().stream().map(x -> name(i.race(), x)).toList()), Formatting.RED); return; }
        double cost = DowWorld.costMult(s);
        int req = (int) Math.round(i.req() * cost), pow = (int) Math.round(i.power() * cost);
        if (!p.isCreative()) {
            if (c.bankReq < req || c.bankPow < pow) { say(p, "Costs " + req + " requisition and " + pow + " power.", Formatting.RED); return; }
            Map<String, Integer> blocks = gg.dowcraft.apoc.net.Costs.research(i);
            if (!gg.dowcraft.apoc.world.Materials.has(p, blocks)) return;
            if (!blocks.isEmpty()) gg.dowcraft.apoc.world.Materials.pay(p, blocks);
            c.bankReq -= req;
            c.bankPow -= pow;
            DowWorld.state(s).markDirty();
        }
        Job j = new Job();
        j.player = p.getUuid();
        j.building = at;
        j.item = id;
        j.whole = j.left = Math.max(1, i.seconds() * Mods.mul(DowWorld.playerFaction(p), "research_time_player_modifier") * Math.max(0, Match.settings().eff(WorldOption.SLOW_RESEARCH)));
        jobs.add(j);
        tell(p);
    }

    // ---- wargear

    public static void lose(UUID player, java.util.Collection<String> l) { of(player).removeAll(l); dirty = true; }
    static void regain(UUID player, java.util.Collection<String> l) { of(player).addAll(l); dirty = true; }
    static boolean busy(UUID who) { return jobs.stream().anyMatch(j -> who.equals(j.building)); }
    static boolean busy(UUID player, String id) { return jobs.stream().anyMatch(j -> j.player.equals(player) && j.item.equals(id)); }
    static long left(UUID player, String id) { for (Job j : jobs) if (j.player.equals(player) && j.item.equals(id)) return Math.round(j.left) << 32 | Math.round(j.whole); return 0; }
    static void start(UUID player, UUID who, Item i) { Job j = new Job(); j.player = player; j.building = who; j.item = i.id(); j.whole = j.left = Math.max(1, Math.max(10, i.seconds()) * Math.max(0, Match.settings().eff(WorldOption.SLOW_RESEARCH))); jobs.add(j); }
    static void gain(ServerPlayerEntity p, Item i) { of(p.getUuid()).add(i.id()); dirty = true; Gear.done(p, i); }

    private static boolean stands(Item i, String ebp) {
        for (String a : i.at()) { Sheets.PartRow r = DowData.partRow(a); if (r != null && Blueprints.base(r.ebps()).equals(ebp)) return true; }
        return false;
    }

    private static void say(ServerPlayerEntity p, String s, Formatting f) { p.sendMessage(Text.literal(s).formatted(f), true); }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        for (Job j : new ArrayList<>(jobs)) {
            Item i = all.get(j.item);
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(j.player);
            if (i == null || Census.get(j.building) == null && !j.building.equals(j.player)) {
                jobs.remove(j);
                DowState.Choice c = DowWorld.state(s).choices.get(j.player);
                if (i != null && c != null) { c.bankReq += i.req(); c.bankPow += i.power(); }
                if (p != null) { say(p, i != null && i.at().get(0).startsWith("unit:") ? "Your commander has fallen, and the work on his wargear stops." : "The building is gone, and so is the research.", Formatting.RED); tell(p); }
                continue;
            }
            if (p != null) j.left -= gg.dowcraft.apoc.kit.Bless.work(j.building) - 1;
            if (p == null || --j.left > 0) continue;
            jobs.remove(j);
            of(j.player).add(j.item);
            dirty = true;
            gg.dowcraft.apoc.world.Quests.did(p, "research", 1);
            p.sendMessage(Text.literal("Finished: " + i.name()).formatted(Formatting.GREEN), false);
            if (i.at().get(0).startsWith("unit:")) Gear.done(p, i);
            if (Extra.is(i.id())) gg.dowcraft.apoc.world.Remote.won(p, i.id());
            tell(p);
        }
        if (dirty) apply(s);
    }

    /** News for the player's screen. */
    public static void tell(ServerPlayerEntity p) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        NbtCompound n = new NbtCompound();
        n.putString("t", "tech");
        n.put("done", list(of(p.getUuid())));
        n.put("built", list(built(p)));
        n.put("own", list(c == null ? Set.of() : own(c.faction)));
        n.putInt("tier", c == null ? 1 : c.tier);
        n.putInt("faction", c == null ? -1 : c.faction);
        n.putInt("req", c == null ? 0 : c.bankReq);
        n.putInt("pow", c == null ? 0 : c.bankPow);
        n.putFloat("cost", DowWorld.costMult(p.getServer()));
        n.putDouble("slow", Match.settings().eff(WorldOption.SLOW_RESEARCH));
        NbtCompound w = new NbtCompound();
        for (Job j : jobs) if (j.player.equals(p.getUuid())) w.putLong(j.item, Math.round(j.left) << 32 | Math.round(j.whole));
        n.put("work", w);
        gg.dowcraft.apoc.plan.PlanNet.send(p, n);
    }

    private static NbtList list(Collection<String> c) { NbtList l = new NbtList(); for (String s : c) l.add(NbtString.of(s)); return l; }

    // ---- what it does

    public static void changed() { dirty = true; }

    /** Every army's finished buildings, for what they do while they stand. */
    private static Map<Integer, Map<String, Integer>> stands = new HashMap<>();

    /** How many finished ones of this building the army has. */
    public static int standing(int faction, String ebp) { return stands.getOrDefault(faction, Map.of()).getOrDefault(ebp, 0); }

    public static void standing(Map<Integer, Map<String, Integer>> now) { if (!now.equals(stands)) { stands = now; dirty = true; } }

    /** Takes seconds off what a player is researching. False when nothing is. */
    public static boolean hurry(UUID player, double seconds) {
        for (Job j : jobs) if (j.player.equals(player)) { j.left = Math.max(1, j.left - seconds); return true; }
        return false;
    }

    /** Takes every tech change off and puts back what each army has. */
    private static void apply(MinecraftServer s) {
        dirty = false;
        applied.values().forEach(l -> l.forEach(Mods::remove));
        applied.clear();
        DowState st = DowWorld.state(s);
        // friends who share an army share its research: the same thing never counts twice
        Map<Integer, Set<String>> sides = new HashMap<>();
        done.forEach((u, set) -> { DowState.Choice c = st.choices.get(u); if (c != null) sides.computeIfAbsent(c.faction, k -> new LinkedHashSet<>()).addAll(set); });
        sides.forEach((f, set) -> put(f, "p" + f, set));
        gg.dowcraft.apoc.ai.Commander.techs().forEach((f, set) -> put(f, "ai" + f, set));
        stands.forEach((f, built) -> built.forEach((ebp, n) -> {
            List<Integer> l = applied.computeIfAbsent("b" + f, k -> new ArrayList<>());
            for (Effect e : gg.dowcraft.apoc.files.UaUnits.standing(gg.dowcraft.Sheets.FACTIONS.get(f).id(), ebp)) for (int i = 0; i < (e.exclusive() ? 1 : Math.min(40, n)); i++) l.add(Mods.apply(f, e.type(), e.usage(), e.exclusive(), e.value(), e.target()));
        }));
    }

    private static void put(int faction, String who, Set<String> set) {
        List<Integer> l = applied.computeIfAbsent(who, k -> new ArrayList<>());
        for (String t : set) {
            Item i = all.get(t);
            if (i != null && !gg.dowcraft.apoc.world.Outposts.is(i)) for (Effect e : i.effects()) l.add(Mods.apply(faction, e.type(), e.usage(), e.exclusive(), e.value(), e.target()));
        }
    }

    public static void clear() { Gear.clear(); gg.dowcraft.apoc.kit.Arms.clear(); done.clear(); jobs.clear(); applied.clear(); dirty = true; }

    public static NbtCompound write() {
        NbtCompound n = new NbtCompound(), d = new NbtCompound();
        done.forEach((u, s) -> d.put(u.toString(), list(s)));
        n.put("done", d);
        NbtList l = new NbtList();
        for (Job j : jobs) {
            NbtCompound o = new NbtCompound();
            o.putUuid("p", j.player);
            o.putUuid("b", j.building);
            o.putString("i", j.item);
            o.putDouble("l", j.left);
            o.putDouble("w", j.whole);
            l.add(o);
        }
        n.put("jobs", l);
        n.put("honours", Gear.write());
        n.put("arms", gg.dowcraft.apoc.kit.Arms.write());
        n.put("lost", Gear.writeLost());
        return n;
    }

    public static void read(NbtCompound n) {
        clear();
        Gear.read(n.getCompound("honours"));
        gg.dowcraft.apoc.kit.Arms.read(n.getCompound("arms"));
        Gear.readLost(n.getCompound("lost"));
        NbtCompound d = n.getCompound("done");
        for (String k : d.getKeys()) {
            Set<String> s = of(UUID.fromString(k));
            for (var e : d.getList(k, 8)) s.add(e.asString());
        }
        NbtList l = n.getList("jobs", 10);
        for (int i = 0; i < l.size(); i++) {
            NbtCompound o = l.getCompound(i);
            Job j = new Job();
            j.player = o.getUuid("p");
            j.building = o.getUuid("b");
            j.item = o.getString("i");
            j.left = o.getDouble("l");
            j.whole = o.getDouble("w");
            jobs.add(j);
        }
    }
}
