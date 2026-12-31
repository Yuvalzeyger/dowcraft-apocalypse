package gg.dowcraft.apoc.script;

import gg.dowcraft.apoc.rules.WorldOption;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.RuleCatalog;
import gg.dowcraft.apoc.script.Arena.Ent;
import gg.dowcraft.apoc.script.Arena.Group;
import gg.dowcraft.apoc.script.Arena.Side;
import gg.dowcraft.apoc.script.Arena.Squad;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Morale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaUserdata;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** Runs UA's rule scripts. The scripts are read from UA's folder and are not changed; this class answers what they ask the game. */
public final class Scar {
    private static final class Rule {
        LuaFunction f;
        double every, next;
        int left = -1, errors;
        boolean once;
        String from;
    }

    private record Marker(String name, double x, double z, double r) {}
    private record ModSpec(int app, String type, int usage, boolean exclusive, double value, String target) {}
    public static final class Button { public int id; public String title = ""; public boolean visible, pressed; public LuaValue at = LuaValue.NIL; }

    public final Arena arena;
    private final Globals g;
    private final Random random = new Random();
    private final Map<LuaFunction, Rule> rules = new LinkedHashMap<>();
    private final List<LuaFunction> inits = new ArrayList<>(), ends = new ArrayList<>();
    private final Map<LuaFunction, String> initFrom = new IdentityHashMap<>();
    private final Set<String> imported = new HashSet<>();
    private final Map<String, Object> markers = new HashMap<>();
    private final Map<Integer, Integer> objectives = new TreeMap<>();
    public final Map<Integer, Button> buttons = new LinkedHashMap<>();
    private final Map<Object, LuaValue> handles = new HashMap<>();
    private Set<String> freshNames = new HashSet<>();
    private JsonObject keep;
    public double time, resumeUntil;
    public boolean over;
    private String current = "";
    /** For the tester: what a rule asked for that isn't in the mod yet, by rule. */
    public final Map<String, Set<String>> waits = new TreeMap<>();
    public final Map<String, Set<String>> errors = new TreeMap<>();
    public final Map<String, Set<String>> calls = new TreeMap<>();
    private static final LuaTable META = new LuaTable();

    static {
        META.set("__tostring", LuaKit.fn(a -> LuaValue.valueOf("handle")));
        META.set("__concat", LuaKit.fn(a -> LuaValue.valueOf(a.arg1().tojstring() + a.arg(2).tojstring())));
    }

    public Scar(Arena arena) {
        this.arena = arena;
        g = LuaKit.plain();
        constants();
        world();
        players();
        squads();
        entities();
        groups();
        modifiers();
        screen();
        orders();
        LuaTable meta = new LuaTable();
        meta.set("__index", LuaKit.fn(a -> {
            String k = a.arg(2).tojstring();
            if (k.matches("[A-Z][A-Za-z0-9]*_\\w+")) wait("name " + k);
            return LuaValue.NIL;
        }));
        g.setmetatable(meta);
    }

    // ---- loading and running

    public void load(List<String> ids) {
        for (String id : ids) {
            RuleCatalog.Rule r = RuleCatalog.all().get(id);
            if (r == null) continue;
            current = id;
            try {
                run(r.path());
            } catch (LuaError e) {
                error(e);
            }
        }
        for (int i = 0; i < inits.size(); i++) call(inits.get(i), initFrom.get(inits.get(i)));
        current = "";
        for (LuaValue k : ((LuaTable) g).keys()) if (k.isstring()) freshNames.add(k.tojstring());
    }

    private void run(String path) {
        String src = UaFiles.source(path);
        if (src == null) {
            wait("file " + path);
            return;
        }
        // UA's yy_restrict_t2 reads the race table without importing it, so on its own it would stop at once
        String table = "world_race_generalstats.scar";
        if (src.contains("Global_RaceStats") && !path.toLowerCase(Locale.ROOT).endsWith(table) && imported.add(table)) run("scar/" + table);
        LuaKit.load(g, src, path).call();
    }

    private boolean call(LuaFunction f, String from) {
        String was = current;
        current = from == null ? "" : from;
        try {
            LuaKit.budget(LuaKit.STEP_LIMIT);
            f.call();
            return true;
        } catch (LuaError e) {
            error(e);
        } catch (RuntimeException | StackOverflowError e) {
            error(new LuaError(e.toString()));
            if (Boolean.getBoolean("apoc.test")) Apocalypse.LOG.warn("in rule {}", current, e);
        } finally {
            current = was;
        }
        return false;
    }

    private void error(LuaError e) {
        String m = String.valueOf(e.getMessage()).split("\n")[0];
        if (errors.computeIfAbsent(current, k -> new TreeSet<>()).add(m)) Apocalypse.LOG.warn("Rule {}: {}", current, m);
    }

    private void wait(String what) {
        waits.computeIfAbsent(current, k -> new TreeSet<>()).add(what);
    }

    /** One game tick. */
    public void tick() {
        if (over) return;
        time += 0.05 / slow();
        for (Rule r : new ArrayList<>(rules.values())) {
            if (over) return;
            if (rules.get(r.f) != r || time < r.next) continue;
            if (r.once) rules.remove(r.f);
            else {
                r.next = Math.max(time, r.next + Math.max(0.125, r.every));
                if (r.left > 0 && --r.left == 0) rules.remove(r.f);
            }
            if (call(r.f, r.from)) r.errors = 0;
            else if (++r.errors >= 5) {
                rules.remove(r.f);
                Apocalypse.LOG.warn("Rule {} keeps failing, so that part of it is switched off", r.from);
            }
        }
        if (keep != null && time >= resumeUntil) restore();
    }

    private void addRule(LuaValue f, double first, double every, boolean once, int calls) {
        if (!f.isfunction()) throw new LuaError("a rule needs a function");
        Rule r = new Rule();
        r.f = f.checkfunction();
        r.every = every;
        r.next = time + first;
        r.once = once;
        r.left = calls;
        r.from = current;
        rules.put(r.f, r);
    }

    // ---- saving: plain numbers, words and tables of them are kept, so scores and clocks survive leaving the world

    public JsonObject save() {
        if (keep != null) return keep;
        JsonObject o = new JsonObject();
        for (LuaValue k : ((LuaTable) g).keys()) {
            if (!k.isstring()) continue;
            String n = k.tojstring();
            LuaValue v = g.rawget(k);
            if (n.startsWith("t_") || n.startsWith("sv_") || n.equals(n.toUpperCase(Locale.ROOT))) continue;
            JsonElement e = plain(v, 0, new int[]{400});
            if (e != null) o.add(n, e);
        }
        return o;
    }

    public void resume(JsonObject saved, double at) {
        keep = saved;
        time = at;
        resumeUntil = at + 8;
    }

    private void restore() {
        JsonObject k = keep;
        keep = null;
        arena.dropGhosts();
        for (var e : k.entrySet()) {
            LuaValue now = g.rawget(e.getKey());
            if (now.isfunction() || now.isuserdata()) continue;
            LuaValue v = back(e.getValue());
            if (now.istable() && v.istable()) merge((LuaTable) now, (LuaTable) v);
            else g.set(e.getKey(), v);
        }
    }

    private static void merge(LuaTable to, LuaTable from) {
        for (LuaValue k : from.keys()) {
            LuaValue a = to.get(k), b = from.get(k);
            if (a.istable() && b.istable()) merge((LuaTable) a, (LuaTable) b);
            else if (!a.isfunction() && !a.isuserdata()) to.set(k, b);
        }
    }

    private static JsonElement plain(LuaValue v, int depth, int[] room) {
        if (--room[0] < 0 || depth > 4) return null;
        if (v.isboolean()) return new JsonPrimitive(v.toboolean());
        if (v.type() == LuaValue.TNUMBER) return new JsonPrimitive(v.todouble());
        if (v.type() == LuaValue.TSTRING) return new JsonPrimitive("s" + v.tojstring());
        if (!v.istable()) return null;
        JsonObject o = new JsonObject();
        for (LuaValue k : ((LuaTable) v).keys()) {
            JsonElement e = plain(v.get(k), depth + 1, room);
            if (e != null && (k.type() == LuaValue.TNUMBER || k.type() == LuaValue.TSTRING)) o.add((k.type() == LuaValue.TNUMBER ? "n" : "s") + k.tojstring(), e);
        }
        return o.size() == 0 ? null : o;
    }

    private static LuaValue back(JsonElement e) {
        if (e.isJsonObject()) {
            LuaTable t = new LuaTable();
            for (var x : e.getAsJsonObject().entrySet()) {
                String k = x.getKey().substring(1);
                t.set(x.getKey().charAt(0) == 'n' ? LuaValue.valueOf(Double.parseDouble(k)) : LuaValue.valueOf(k), back(x.getValue()));
            }
            return t;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        return p.isBoolean() ? LuaValue.valueOf(p.getAsBoolean()) : p.isNumber() ? LuaValue.valueOf(p.getAsDouble()) : LuaValue.valueOf(p.getAsString().substring(1));
    }

    private boolean resuming() {
        return keep != null;
    }

    // ---- small helpers for the functions below

    private void def(String name, LuaKit.Fn f) {
        g.set(name, LuaKit.fn(a -> {
            calls.computeIfAbsent(current, k -> new TreeSet<>()).add(name);
            return f.call(a);
        }));
    }

    /** A function that is known but does nothing here, because the thing it moves doesn't exist in Minecraft (cameras, menus). */
    private void quiet(LuaValue answer, String... names) {
        for (String n : names) def(n, a -> answer);
    }

    private static LuaValue v(boolean b) { return LuaValue.valueOf(b); }
    private static LuaValue v(double d) { return d == Math.rint(d) && Math.abs(d) < 1e9 ? LuaValue.valueOf((int) d) : LuaValue.valueOf(d); }
    private static LuaValue v(String s) { return LuaValue.valueOf(s == null ? "" : s); }

    private LuaValue ref(Object o) {
        if (o == null) return LuaValue.NIL;
        return handles.computeIfAbsent(o, k -> new LuaUserdata(k, META));
    }

    @SuppressWarnings("unchecked")
    private static <T> T get(Varargs a, int i, Class<T> c) {
        Object o = a.arg(i).touserdata();
        if (c.isInstance(o)) return (T) o;
        throw new LuaError("argument " + i + " should be a " + c.getSimpleName().toLowerCase() + ", got " + a.arg(i).typename());
    }

    private Side side(Varargs a, int i) { return get(a, i, Side.class); }

    private Squad squad(Varargs a, int i) {
        LuaValue x = a.arg(i);
        if (x.isnumber()) {
            Squad q = arena.squad(x.toint());
            if (q != null) return q;
        }
        return get(a, i, Squad.class);
    }

    private Ent ent(Varargs a, int i) { return get(a, i, Ent.class); }

    private Group group(Varargs a, int i, boolean squads) {
        LuaValue x = a.arg(i);
        if (x.isstring()) {
            Group gr = arena.group(squads, x.tojstring(), true);
            arena.clean(gr);
            return gr;
        }
        Group gr = get(a, i, Group.class);
        arena.clean(gr);
        return gr;
    }

    private LuaValue pos(double wx, double wy, double wz) {
        LuaTable t = new LuaTable();
        t.set("x", LuaValue.valueOf(arena.lx(wx)));
        t.set("y", LuaValue.valueOf(0));
        t.set("z", LuaValue.valueOf(arena.lz(wz)));
        return t;
    }

    private double px(Varargs a, int i) { return arena.wx(a.checktable(i).get("x").todouble()); }
    private double pz(Varargs a, int i) { return arena.wz(a.checktable(i).get("z").todouble()); }
    private BlockPos block(Varargs a, int i) { LuaTable t = a.checktable(i); return arena.block(t.get("x").todouble(), t.get("z").todouble()); }

    /** Any kind of Dawn of War text: a number, "$number", words, or a text table. */
    public static String text(LuaValue v) {
        if (v.isnil()) return "";
        if (v.istable()) return v.get(1).isnil() ? "" : v.get(1).tojstring();
        if (v.type() == LuaValue.TNUMBER) return UaFiles.text(String.valueOf(v.toint()));
        return UaFiles.text(v.tojstring());
    }

    private static LuaValue loc(String s) {
        LuaTable t = new LuaTable();
        t.set(1, s);
        LuaTable m = new LuaTable();
        m.set("__concat", LuaKit.fn(a -> LuaValue.valueOf(text(a.arg1()) + text(a.arg(2)))));
        m.set("__tostring", LuaKit.fn(a -> LuaValue.valueOf(s)));
        t.setmetatable(m);
        return t;
    }

    private static String fill(String f, String... args) {
        String s = f;
        for (int i = 0; i < args.length; i++) s = s.replaceAll("%" + (i + 1) + "[A-Za-z_]*%", java.util.regex.Matcher.quoteReplacement(args[i]));
        return s;
    }

    /** How many times longer than in UA every script takes. */
    private static double slow() { return Math.max(0.1, gg.dowcraft.apoc.world.Match.settings().get(WorldOption.SCRIPT_TIME)); }

    private static String clock(int s) {
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    private double hp(Squad q) { if (q.away || q.ghost) return q.want * 20 * q.part; double n = 0; for (Census.Rec r : q.members()) n += r.hp; return n; }
    private double maxHp(Squad q) { if (q.away || q.ghost) return q.want * 20; double n = 0; for (Census.Rec r : q.members()) n += r.maxHp; return Math.max(1, n); }

    // ---- constants

    private void constants() {
        String[] zero = "AD_Easy AD_Standard AD_Hard AD_Advanced AD_Insane".split(" ");
        for (int i = 0; i < zero.length; i++) g.set(zero[i], i);
        String[] rt = "RT_Requisition RT_Power RT_Pop RT_Faith RT_Souls RT_Relic RT_Time RT_CP RT_CapPopulation RT_CapSquad RT_CapSupport".split(" ");
        for (int i = 0; i < rt.length; i++) g.set(rt[i], i);
        String[] mat = "MAT_Entity MAT_EntityType MAT_Player MAT_Squad MAT_SquadType MAT_Weapon MAT_WeaponType".split(" ");
        for (int i = 0; i < mat.length; i++) g.set(mat[i], i);
        g.set("MUT_Addition", Mods.ADD);
        g.set("MUT_Multiplication", Mods.MULTIPLY);
        g.set("MUT_Enable", Mods.ENABLE);
        String[][] sets = {"R_ENEMY R_ALLY R_NEUTRAL R_UNDEFINED".split(" "), "OS_Off OS_Incomplete OS_Complete OS_Failed".split(" "), "RS_Locked RS_Available RS_Researching RS_Complete".split(" "),
                "PQ_Squad PQ_Research PQ_AddOn".split(" "), "PC_Music PC_Ambient".split(" "), "CT_None CT_Attacking CT_Resourcing CT_BuildUnits CT_BuildBuildings CT_SquadCap CT_SupportCap".split(" "),
                "CMD_DefaultAction CMD_Stop CMD_Destroy CMD_BuildSquad CMD_CancelProduction CMD_Upgrade CMD_RallyPoint CMD_Unload CMD_UnloadSquad".split(" "),
                "SQUADSTATEID_Idle SQUADSTATEID_Move SQUADSTATEID_Combat SQUADSTATEID_Construction SQUADSTATEID_Capture SQUADSTATEID_Retreat".split(" "),
                "SCMD_DefaultAction SCMD_Move SCMD_Stop SCMD_Destroy SCMD_BuildStructure SCMD_Capture SCMD_Attack SCMD_ReinforceTrooper SCMD_ReinforceLeader SCMD_Upgrade SCMD_Load SCMD_Unload SCMD_AttackMove SCMD_AttackGround SCMD_Stance SCMD_StanceMelee SCMD_Jump SCMD_Attach SCMD_SetInfiltrating SCMD_Entrench SCMD_Uproot SCMD_Rampage SCMD_ReinforceTrooperOverwatch SCMD_HarvestSpawnSlotA SCMD_HarvestSpawnSlotB SCMD_HarvestSpawnSlotC".split(" ")};
        for (String[] s : sets) for (int i = 0; i < s.length; i++) g.set(s[i], i);
        g.set("TEAM_NEUTRAL", -1);
        g.set("print", LuaKit.fn(a -> LuaValue.NIL));
    }

    // ---- the world, time and rules

    private void world() {
        def("import", a -> {
            String n = a.checkjstring(1).replace('\\', '/');
            if (!imported.add(n.toLowerCase(Locale.ROOT))) return LuaValue.NIL;
            run("scar/" + n);
            return LuaValue.NIL;
        });
        def("Scar_AddInit", a -> {
            LuaFunction f = a.checkfunction(1);
            if (!inits.contains(f)) inits.add(f);
            initFrom.putIfAbsent(f, current);
            return LuaValue.NIL;
        });
        def("Scar_InitExists", a -> v(inits.contains(a.arg1())));
        def("Scar_AddEnd", a -> { ends.add(a.checkfunction(1)); return LuaValue.NIL; });
        quiet(LuaValue.NIL, "Scar_AddLoad", "Scar_RemoveInit");
        def("Rule_Add", a -> { addRule(a.arg1(), 0, 0.125, false, -1); return LuaValue.NIL; });
        def("Rule_AddOneShot", a -> { addRule(a.arg1(), a.optdouble(2, 0), 0, true, -1); return LuaValue.NIL; });
        def("Rule_AddInterval", a -> { addRule(a.arg1(), a.optdouble(2, 1), a.optdouble(2, 1), false, -1); return LuaValue.NIL; });
        def("Rule_AddIntervalEx", a -> { addRule(a.arg1(), a.optdouble(2, 1), a.optdouble(2, 1), false, a.optint(3, 1)); return LuaValue.NIL; });
        def("Rule_AddIntervalDelay", a -> { addRule(a.arg1(), a.optdouble(3, 0), a.optdouble(2, 1), false, -1); return LuaValue.NIL; });
        def("Rule_Exists", a -> v(a.arg1().isfunction() && rules.containsKey(a.arg1().checkfunction())));
        def("Rule_Remove", a -> { if (a.arg1().isfunction()) rules.remove(a.arg1().checkfunction()); return LuaValue.NIL; });
        def("Rule_RemoveAll", a -> { rules.clear(); return LuaValue.NIL; });
        def("Event_IsAnyRunning", a -> LuaValue.FALSE);
        def("Event_Start", a -> { a.checkfunction(1).call(); return LuaValue.NIL; });
        def("World_IsNight", a -> v(arena.world.isNight()));
        def("World_GetGameTime", a -> LuaValue.valueOf(time));
        def("World_GetRand", a -> {
            int lo = (int) Math.floor(a.checkdouble(1)), hi = (int) Math.floor(a.checkdouble(2));
            return v(hi <= lo ? lo : lo + random.nextInt(hi - lo + 1));
        });
        def("World_GetPlayerCount", a -> v(arena.sides.size()));
        def("World_GetPlayerAt", a -> {
            int i = a.checkint(1);
            if (i < 0 || i >= arena.sides.size()) throw new LuaError("there is no player " + i);
            return ref(arena.sides.get(i));
        });
        def("World_GetPlayerIndex", a -> v(side(a, 1).index));
        def("World_Pos", a -> {
            LuaTable t = new LuaTable();
            t.set("x", a.arg(1));
            t.set("y", a.arg(2));
            t.set("z", a.arg(3));
            return t;
        });
        def("World_DistancePointToPoint", a -> LuaValue.valueOf(Math.hypot(px(a, 1) - px(a, 2), pz(a, 1) - pz(a, 2)) / Arena.SCALE));
        def("World_PointPointProx", a -> v(Math.hypot(px(a, 1) - px(a, 2), pz(a, 1) - pz(a, 2)) / Arena.SCALE <= a.checkdouble(3)));
        def("World_DistanceSGroupToPoint", a -> distance(group(a, 1, true), a));
        def("World_DistanceEGroupToPoint", a -> distance(group(a, 1, false), a));
        def("World_GetSpawnablePosition", a -> a.arg1());
        def("World_GetNumStrategicPoints", a -> v(arena.points().stream().filter(e -> arena.dow.points.get(e.point).type == 0).count()));
        def("World_GetNumStrategicObjectives", a -> v(arena.points().stream().filter(e -> arena.dow.points.get(e.point).type == 1).count()));
        def("World_GetStrategicPoints", a -> {
            Group gr = group(a, 1, false);
            gr.items.clear();
            gr.items.addAll(arena.points());
            return LuaValue.NIL;
        });
        def("World_OwnsSquad", a -> v(squad(a, 1).side == null));
        def("World_OwnsEntity", a -> v(ent(a, 1).side == null));
        def("World_DoesRaceUseRequisition", a -> v(!a.arg1().tojstring().contains("necron")));
        def("World_GetPossibleBuildingsCount", a -> v(buildings(a.arg1()).size()));
        def("World_GetPossibleBuildingsName", a -> {
            List<String> l = buildings(a.arg1());
            int i = a.checkint(2);
            return v(i >= 0 && i < l.size() ? l.get(i) : "");
        });
        def("World_SetTeamWin", a -> {
            Side w = side(a, 1);
            Match.won(this, w.team, text(a.arg(2)));
            return LuaValue.NIL;
        });
        def("World_SetPlayerLose", a -> { Match.defeat(this, side(a, 1), text(a.arg(2))); return LuaValue.NIL; });
        def("World_SetGameOver", a -> { over = true; Match.over(this); return LuaValue.NIL; });
        def("World_FXEvent", a -> { fx(a.arg1().tojstring(), px(a, 2), pz(a, 2)); return v(0); });
        def("World_FXEventLooping", a -> { fx(a.arg1().tojstring(), px(a, 2), pz(a, 2)); return v(0); });
        def("World_FXEventSquad", a -> {
            Group gr = group(a, 2, true);
            for (Object o : gr.items) fx(a.arg1().tojstring(), ((Squad) o).x, ((Squad) o).z);
            return v(0);
        });
        quiet(LuaValue.NIL, "World_FXEventDestroy");
        // markers are places drawn on Dawn of War maps. Minecraft has none, so a named one is only there if a script made it
        def("Marker_Exists", a -> v(markers.containsKey(a.arg1().tojstring())));
        def("Marker_FromName", a -> {
            Object m = markers.get(a.arg1().tojstring());
            if (m == null) {
                wait("map marker " + a.arg1().tojstring());
                m = new Marker(a.arg1().tojstring(), arena.origin.getX(), arena.origin.getZ(), 10);
                markers.put("?" + a.arg1().tojstring(), m);
            }
            return ref(m);
        });
        def("Marker_GetPosition", a -> { Marker m = get(a, 1, Marker.class); return pos(m.x(), 0, m.z()); });
        def("Marker_GetProximity", a -> LuaValue.valueOf(get(a, 1, Marker.class).r()));
        def("Marker_InProximity", a -> { Marker m = get(a, 1, Marker.class); return v(Math.hypot(m.x() - px(a, 2), m.z() - pz(a, 2)) / Arena.SCALE <= m.r()); });
        quiet(v(0), "MetaMap_GetAttackingRaceStartingEntitiesCount", "MetaMap_GetRaceStartingSquadsCount");
        quiet(v(""), "MetaMap_GetAttackingRaceStartingEntity", "MetaMap_GetRaceStartingSquadName");
        quiet(LuaValue.NIL, "Setup_SetPlayerRace", "Cpu_SetLippy");
        def("Setup_SetPlayerName", a -> { side(a, 1).name = text(a.arg(2)); return LuaValue.NIL; });
    }

    private static List<String> buildings(LuaValue race) {
        List<String> l = new ArrayList<>();
        String r = race.tojstring();
        for (int f = 0; f < gg.dowcraft.Sheets.FACTIONS.size(); f++) {
            if (!Blueprints.race(f).equals(r) && !(race.isnumber() && race.toint() == f)) continue;
            String id = gg.dowcraft.Sheets.FACTIONS.get(f).id();
            for (var p : gg.dowcraft.Sheets.PARTS) if (p.faction().equals(id)) l.add(Blueprints.base(p.ebps()));
        }
        return l;
    }

    private LuaValue distance(Group gr, Varargs a) {
        double best = 1e9, x = px(a, 2), z = pz(a, 2);
        for (Object o : gr.items) best = Math.min(best, o instanceof Squad q ? Math.hypot(q.x - x, q.z - z) : Math.hypot(((Ent) o).x - x, ((Ent) o).z - z));
        return LuaValue.valueOf(best / Arena.SCALE);
    }

    private void fx(String name, double x, double z) {
        BlockPos p = BlockPos.ofFloored(x, 64, z);
        if (arena.near(x, z, 128) == null || !arena.world.isChunkLoaded(p)) return;
        p = gg.dowcraft.world.DowWorld.surface(arena.world, p.getX(), p.getZ());
        String n = name.toLowerCase(Locale.ROOT);
        ParticleEffect e = n.contains("blood") ? ParticleTypes.DAMAGE_INDICATOR : n.contains("heal") || n.contains("faith") ? ParticleTypes.HAPPY_VILLAGER
                : n.contains("explo") || n.contains("nuke") || n.contains("bomb") ? ParticleTypes.EXPLOSION_EMITTER : n.contains("necron") ? ParticleTypes.SCULK_SOUL
                : n.contains("warp") || n.contains("chaos") || n.contains("daemon") ? ParticleTypes.PORTAL : n.contains("fire") || n.contains("flame") ? ParticleTypes.FLAME : ParticleTypes.END_ROD;
        arena.world.spawnParticles(e, p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5, e == ParticleTypes.EXPLOSION_EMITTER ? 1 : 24, 0.6, 0.8, 0.6, 0.05);
    }

    // ---- players

    private void players() {
        def("Player_FromId", a -> { int i = a.checkint(1) - 1000; return i >= 0 && i < arena.sides.size() ? ref(arena.sides.get(i)) : LuaValue.NIL; });
        def("Player_GetID", a -> v(1000 + side(a, 1).index));
        def("Player_GetTeam", a -> v(side(a, 1).team));
        def("Player_SetTeam", a -> { side(a, 1).team = a.checkint(2); return LuaValue.NIL; });
        def("Player_IsAlive", a -> v(side(a, 1).alive));
        def("Player_IsHuman", a -> v(side(a, 1).human));
        def("Player_GetRaceName", a -> v(side(a, 1).race));
        def("Player_GetRace", a -> v(side(a, 1).faction));
        def("Player_GetDisplayName", a -> loc(side(a, 1).name));
        def("Player_GetStartPosition", a -> { Side s = side(a, 1); return pos(s.start.getX(), 0, s.start.getZ()); });
        def("Player_GetRelationship", a -> { Side x = side(a, 1), y = side(a, 2); return v(x == y || x.team == y.team ? 1 : x.team < 0 || y.team < 0 ? 2 : 0); });
        def("Player_Kill", a -> { Match.defeat(this, side(a, 1), ""); return LuaValue.NIL; });
        def("Player_IsAnnihilated", a -> { Side s = side(a, 1); return v(arena.squads(s).isEmpty() && arena.entities(s).stream().noneMatch(e -> e.point < 0)); });
        def("Player_GetResource", a -> LuaValue.valueOf(arena.resource(side(a, 1), a.checkint(2))));
        def("Player_SetResource", a -> {
            if (!resuming()) arena.setResource(side(a, 1), a.checkint(2), a.checkdouble(3));
            if (a.checkint(2) > 2) wait("resource " + a.checkint(2));
            return LuaValue.NIL;
        });
        def("Player_GetNumStrategicPoints", a -> v(count(side(a, 1), 0)));
        def("Player_GetNumStrategicObjectives", a -> v(count(side(a, 1), 1)));
        def("Player_GetStrategicPoints", a -> { Side s = side(a, 1); Group gr = group(a, 2, false); for (Ent e : arena.points()) if (e.side == s) gr.items.add(e); return LuaValue.NIL; });
        def("Player_GetSquads", a -> { Side s = side(a, 1); Group gr = arena.group(true, "__Player" + s.index + "Squads", true); gr.items.clear(); gr.items.addAll(arena.squads(s)); return ref(gr); });
        def("Player_GetEntities", a -> { Side s = side(a, 1); Group gr = arena.group(false, "__Player" + s.index + "Entities", true); gr.items.clear(); gr.items.addAll(arena.entities(s)); return ref(gr); });
        def("Player_GetEntityCount", a -> v(arena.entities(side(a, 1)).size()));
        def("Player_GetEntityName", a -> { List<Ent> l = arena.entities(side(a, 1)); int i = a.checkint(2); return v(i >= 0 && i < l.size() ? l.get(i).ebp : ""); });
        def("Player_GetSquadCount", a -> v(arena.squads(side(a, 1)).size()));
        def("Player_GetUnitCount", a -> { int n = 0; for (Squad q : arena.squads(side(a, 1))) n += q.away ? q.want : q.members().size(); return v(n); });
        def("Player_GetBuildingSpawnedCount", a -> v(arena.entities(side(a, 1)).stream().filter(e -> e.point < 0).count()));
        def("Player_GetCurrentSquadCap", a -> v(Match.squadsUsed(side(a, 1).faction)));
        def("Player_GetMaxSquadCap", a -> v(Match.squadCap(side(a, 1).faction, false)));
        def("Player_SetMaxSquadCap", a -> { Match.setCap(side(a, 1).faction, false, a.checkint(2)); return LuaValue.NIL; });
        def("Player_SetMaxSupportCap", a -> { Match.setCap(side(a, 1).faction, true, a.checkint(2)); return LuaValue.NIL; });
        def("Player_GetAllSquadsNearPos", a -> {
            Side s = side(a, 1);
            Group gr = group(a, 2, true);
            double x = px(a, 3), z = pz(a, 3), d = a.checkdouble(4) * Arena.SCALE;
            for (Squad q : arena.squads(s)) if (Math.hypot(q.x - x, q.z - z) <= d) gr.items.add(q);
            return LuaValue.NIL;
        });
        def("Player_GetAllEntitiesNearPos", a -> {
            Side s = side(a, 1);
            Group gr = group(a, 2, false);
            double x = px(a, 3), z = pz(a, 3), d = a.checkdouble(4) * Arena.SCALE;
            for (Ent e : arena.entities(s)) if (Math.hypot(e.x - x, e.z - z) <= d) gr.items.add(e);
            return LuaValue.NIL;
        });
        def("Player_CanSeePosition", a -> v(arena.near(px(a, 2), pz(a, 2), 64) != null));
        def("Player_CanSeeSquad", a -> { Squad q = squad(a, 2); return v(!q.away && arena.near(q.x, q.z, 64) != null); });
        def("Player_CanSeeEntity", a -> { Ent e = ent(a, 2); return v(arena.near(e.x, e.z, 64) != null); });
        for (String[] k : new String[][]{{"Squad", "squad"}, {"Building", "building"}, {"AddOn", "addon"}, {"Research", "research"}, {"Ability", "ability"}, {"Weapon", "weapon"}}) {
            def("Player_Restrict" + k[0], a -> { Mods.ban(side(a, 1).faction, k[1] + ":" + Blueprints.base(a.arg(2).tojstring()), true); return LuaValue.NIL; });
            def("Player_UnRestrict" + k[0], a -> { Mods.ban(side(a, 1).faction, k[1] + ":" + Blueprints.base(a.arg(2).tojstring()), false); return LuaValue.NIL; });
        }
        def("Player_GrantResearch", a -> {
            Side s = side(a, 1);
            String r = Blueprints.base(a.arg(2).tojstring());
            s.research.add(r);
            if (!Match.grantResearch(s, r)) wait("UA research");
            return LuaValue.NIL;
        });
        def("Player_GetResearchState", a -> v(side(a, 1).research.contains(Blueprints.base(a.arg(2).tojstring())) ? 3 : 1));
        def("Stats_PlayerUnitsKilled", a -> v(byNumber(a).killed));
        def("Stats_PlayerUnitsLost", a -> v(byNumber(a).lost));
        def("Stats_PlayerStructuresRazed", a -> v(byNumber(a).razed));
        def("Stats_PlayerStructuresLost", a -> v(byNumber(a).fell));
        quiet(v(0), "Stats_ActiveArmyCost", "Stats_PlayerCountHuman", "Stats_PlayerMilitaryScore", "Stats_PlayerResGathered", "Stats_PlayerResSpent", "Stats_PlayerStructuresLost",
                "Stats_PlayerTechResearched", "Stats_PlayerTotalScore", "Stats_PlayerUnitsReinforced");
        quiet(v("minecraft"), "Stats_GameScenarioName");
        def("Tut_GetLocalPlayerIndex", a -> v(0));
        def("Misc_GetLocalPlayerID", a -> v(1000));
        // the computer players
        def("Cpu_IsCpuPlayer", a -> v(!side(a, 1).human));
        def("Cpu_IsEnabled", a -> { Side s = side(a, 1); return v(!s.human && s.cpu); });
        def("Cpu_Enable", a -> { Side s = side(a, 1); s.cpu = a.arg(2).toboolean(); if (!s.human) Match.enemyActive(s.faction, s.cpu); return LuaValue.NIL; });
        def("Cpu_EnableAll", a -> { for (Side s : arena.sides) if (!s.human) { s.cpu = a.arg1().toboolean(); Match.enemyActive(s.faction, s.cpu); } return LuaValue.NIL; });
        def("Cpu_EnableComponent", a -> { Side s = side(a, 1); if (a.optint(3, 0) == 1) Match.enemyRaids(s.faction, a.arg(2).toboolean()); return LuaValue.NIL; });
        def("Cpu_GetDifficulty", a -> v(switch (arena.world.getDifficulty()) { case PEACEFUL, EASY -> 0; case NORMAL -> 1; case HARD -> 2; }));
        def("Cpu_CounterVictoryObj", a -> { Match.enemyWantsObjective(side(a, 1).faction); return LuaValue.NIL; });
        def("Cpu_DoString", a -> { wait("UA's own AI"); return LuaValue.NIL; });
        quiet(LuaValue.NIL, "Cpu_SetDifficulty", "Cpu_LockSquad", "Cpu_UnlockSquad", "Cpu_LockEntity", "Cpu_UnlockEntity", "Cpu_NotifyAssassinate", "Cpu_SetBuildDemand", "Cpu_SetBuildingLimit");
    }

    private Side byNumber(Varargs a) {
        if (a.arg1().isuserdata()) return side(a, 1);
        int i = a.checkint(1);
        if (i >= 1000) i -= 1000;
        return arena.sides.get(Math.max(0, Math.min(arena.sides.size() - 1, i)));
    }

    private long count(Side s, int type) {
        return arena.points().stream().filter(e -> e.side == s && arena.dow.points.get(e.point).type == type).count();
    }

    // ---- squads

    private void squads() {
        def("SBP_Exists", a -> v(Blueprints.squadExists(a.arg1().tojstring())));
        def("EBP_Exists", a -> v(Blueprints.entityExists(a.arg1().tojstring())));
        def("Squad_Create", a -> {
            String n = Blueprints.base(a.arg1().tojstring());
            Blueprints.Unit u = Blueprints.unit(n, side(a, 2).faction);
            if (u == null || !u.exact()) wait("UA units (closest one used)");
            Squad q = arena.create(side(a, 2), n, a.arg(3).istable() ? px(a, 3) : 0, 0, a.arg(3).istable() ? pz(a, 3) : 0, a.optint(4, 1));
            return ref(q);
        });
        def("Squad_Spawn", a -> { Squad q = squad(a, 1); if (resuming()) arena.ghost(q); else arena.spawn(q, px(a, 2), pz(a, 2)); return LuaValue.NIL; });
        def("Squad_DeepStrikeToPos", a -> {
            Group gr = group(a, 1, true);
            for (Object o : gr.items) {
                Squad q = (Squad) o;
                if (q.spawned) continue;
                fx("explosion", px(a, 3), pz(a, 3));
                if (resuming()) arena.ghost(q); else arena.spawn(q, px(a, 3), pz(a, 3));
            }
            return LuaValue.TRUE;
        });
        def("Squad_DeSpawn", a -> { Squad q = squad(a, 1); for (Census.Rec r : q.members()) if (r.live != null) r.live.discard(); q.ids.clear(); q.spawned = false; q.away = false; return LuaValue.NIL; });
        def("Squad_Destroy", a -> { arena.destroy(squad(a, 1)); return LuaValue.NIL; });
        def("Squad_Exists", a -> { Squad q = arena.squad(a.arg1().isnumber() ? a.checkint(1) : squad(a, 1).id); return v(q != null && !Arena.gone(q)); });
        def("Squad_GetGameID", a -> v(squad(a, 1).id));
        def("Squad_GetSquadFromGameID", a -> ref(arena.squad(a.checkint(1))));
        def("Squad_GetPlayerOwner", a -> ref(squad(a, 1).side));
        def("Squad_SetPlayerOwner", a -> { wait("changing sides"); return LuaValue.NIL; });
        def("Squad_GetPosition", a -> { Squad q = squad(a, 1); return pos(q.x, q.y, q.z); });
        def("Squad_GetPositionDeSpawned", a -> { Squad q = squad(a, 1); return pos(q.x, q.y, q.z); });
        def("Squad_GetBlueprintName", a -> v(squad(a, 1).sbp));
        def("Squad_GetBaseUnitName", a -> { Squad q = squad(a, 1); Blueprints.Squad s = Blueprints.squad(q.sbp); return v(s == null || s.trooper().isEmpty() ? q.sbp : s.trooper()); });
        def("Squad_GetLeaderBP", a -> { Blueprints.Squad s = Blueprints.squad(squad(a, 1).sbp); return v(s == null ? "" : s.leader()); });
        def("Squad_Count", a -> { Squad q = squad(a, 1); return v(q.spawned && !q.away ? q.members().size() : q.want); });
        def("Squad_GetMax", a -> v(Match.squadMax(squad(a, 1))));
        def("Squad_GetMin", a -> v(1));
        def("Squad_CountLeaders", a -> v(squad(a, 1).members().stream().filter(r -> r.leader).count()));
        def("Squad_HasLeader", a -> v(squad(a, 1).members().stream().anyMatch(r -> r.leader)));
        LuaKit.Fn leader = a -> { Match.addLeader(squad(a, 1)); return LuaValue.NIL; };
        def("Squad_AddLeader", leader);
        def("Squad_AddLeaderAtIndex", leader);
        def("Squad_GetHealth", a -> LuaValue.valueOf(hp(squad(a, 1)) * 20));
        def("Squad_GetHealthMax", a -> LuaValue.valueOf(maxHp(squad(a, 1)) * 20));
        def("Squad_SetHealth", a -> { double n = a.checkdouble(2); squad(a, 1).part = n; for (Census.Rec r : squad(a, 1).members()) if (r.live != null) r.live.setHealth((float) Math.max(1, r.live.getMaxHealth() * n)); return LuaValue.NIL; });
        def("Squad_SetHealthInvulnerable", a -> { squad(a, 1).invulnerable = a.arg(2).toboolean(); return LuaValue.NIL; });
        def("Squad_GetHealthInvulnerable", a -> v(squad(a, 1).invulnerable));
        def("Squad_HasMorale", a -> v(Morale.max(squad(a, 1)) > 0));
        def("Squad_GetMorale", a -> { Squad q = squad(a, 1); return LuaValue.valueOf(Morale.get(q) * Morale.max(q)); });
        def("Squad_SetMorale", a -> { Morale.set(squad(a, 1), a.checkdouble(2)); return LuaValue.NIL; });
        def("Squad_IsMoraleBroken", a -> v(Morale.broken(squad(a, 1))));
        quiet(LuaValue.FALSE, "Squad_GetMoraleInvulnerable", "Squad_IsAttached", "Squad_IsInHold", "Squad_IsInfiltrated", "Squad_IsReinforcing", "Squad_IsReinforcingLeader", "Squad_IsUpgrading", "Squad_IsInCover");
        quiet(LuaValue.NIL, "Squad_SetMoraleInvulnerable", "Squad_Detach");
        quiet(v(""), "Squad_GetAttachedBlueprintName");
        quiet(v(0), "Squad_WeaponCount");
        def("Squad_IsUnderAttack", a -> v(squad(a, 1).hitAt + 30 > arena.world.getTime()));
        def("Squad_IsUnderAttackByPlayer", a -> { Squad q = squad(a, 1); return v(q.hitAt + 30 > arena.world.getTime() && q.hitBy == side(a, 2).faction); });
        def("Squad_GetActiveCommand", a -> {
            Squad q = squad(a, 1);
            if (q.hitAt + 60 > arena.world.getTime()) return v(2);
            for (Census.Rec r : q.members()) if (r.live instanceof net.minecraft.entity.mob.MobEntity m) { if (m.getTarget() != null) return v(2); if (!m.getNavigation().isIdle()) return v(1); }
            return v(q.away && q.goal != null ? 1 : 0);
        });
        def("Squad_ForceUpgradeWeapons", a -> { Match.upgradeWeapons(squad(a, 1), a.optint(3, 1)); return v(a.optint(3, 1)); });
        def("Squad_HasArmourType", a -> v(Match.hasArmour(squad(a, 1), Blueprints.base(a.arg(2).tojstring()))));
        def("Squad_CanSeeSquad", a -> { Squad p = squad(a, 1), q = squad(a, 2); return v(Math.hypot(p.x - q.x, p.z - q.z) < 40); });
        def("Squad_CanSeeEntity", a -> { Squad p = squad(a, 1); Ent q = ent(a, 2); return v(Math.hypot(p.x - q.x, p.z - q.z) < 40); });
        def("Camera_IsSquadOnScreen", a -> { Squad q = squad(a, 1); return v(!q.away && arena.near(q.x, q.z, 40) != null); });
        def("Misc_IsSquadSelected", a -> v(near(squad(a, 1))));
        def("Misc_IsEntitySelected", a -> { Ent e = ent(a, 1); return v(arena.near(e.x, e.z, 12) != null); });
        def("Misc_GetSelectedSquads", a -> { Group gr = group(a, 1, true); gr.items.clear(); for (Side s : arena.sides) if (s.human) for (Squad q : arena.squads(s)) if (near(q)) gr.items.add(q); return LuaValue.NIL; });
    }

    /** There is no selection box on foot: "selected" means your troops close to you. */
    private boolean near(Squad q) {
        return q.side != null && q.side.human && !q.away && arena.near(q.x, q.z, 48) != null;
    }

    // ---- buildings and points

    private void entities() {
        def("Entity_Create", a -> {
            Ent e = new Ent();
            e.id = -1;
            e.ebp = Blueprints.base(a.arg1().tojstring());
            e.side = side(a, 2);
            e.x = px(a, 3);
            e.z = pz(a, 3);
            e.planned = true;
            return ref(e);
        });
        def("Entity_Spawn", a -> {
            Ent e = ent(a, 1);
            if (!e.planned || resuming()) return LuaValue.NIL;
            Ent made = place(e.side, e.ebp, e.x, e.z, 1);
            e.planned = false;
            if (made == null) e.gone = true; else e.uuid = made.uuid;
            return LuaValue.NIL;
        });
        LuaKit.Fn building = a -> {
            Group gr = group(a, 2, false);
            boolean atMarker = a.arg(4).isstring();
            double x, z;
            if (atMarker) { Marker m = (Marker) g.get("Marker_FromName").call(a.arg(4), v("basic_marker")).touserdata(); x = m.x(); z = m.z(); }
            else { x = px(a, 4); z = pz(a, 4); }
            if (resuming()) return LuaValue.TRUE;
            Side to = side(a, 1);
            if (!to.human && arena.near(x, z, 160) == null) { Match.enemyBuilds(to.faction); return LuaValue.TRUE; }
            Ent e = place(to, a.arg(3).tojstring(), x, z, (float) a.optdouble(5, 1));
            if (e != null) gr.items.add(e);
            return v(e != null);
        };
        def("Entity_CreateBuildingPosition", building);
        def("Entity_CreateBuildingMarker", building);
        def("Entity_Destroy", a -> { kill(ent(a, 1)); return LuaValue.NIL; });
        def("Entity_DeSpawn", a -> { kill(ent(a, 1)); return LuaValue.NIL; });
        def("Entity_GetGameID", a -> v(ent(a, 1).id));
        def("Entity_GetBlueprintName", a -> v(ent(a, 1).ebp));
        def("Entity_GetBlueprintID", a -> v(Math.abs(ent(a, 1).ebp.hashCode()) % 1_000_000));
        def("Entity_GetBlueprintIDFromName", a -> v(Math.abs(Blueprints.base(a.arg1().tojstring()).hashCode()) % 1_000_000));
        def("Entity_GetPlayerOwner", a -> ref(ent(a, 1).side));
        def("Entity_GetPosition", a -> { Ent e = ent(a, 1); return pos(e.x, e.y, e.z); });
        def("Entity_GetHealth", a -> { Census.Rec r = rec(ent(a, 1)); return LuaValue.valueOf(r == null ? 1000 : r.hp * 20); });
        def("Entity_GetHealthMax", a -> { Census.Rec r = rec(ent(a, 1)); return LuaValue.valueOf(r == null ? 1000 : r.maxHp * 20); });
        def("Entity_SetHealth", a -> { Census.Rec r = rec(ent(a, 1)); if (r != null && r.live != null) r.live.setHealth((float) Math.max(1, r.live.getMaxHealth() * a.checkdouble(2))); return LuaValue.NIL; });
        def("Entity_SetHealthInvulnerable", a -> { Match.invulnerable(ent(a, 1).uuid, a.arg(2).toboolean()); return LuaValue.NIL; });
        def("Entity_GetHealthInvulnerable", a -> v(Match.invulnerable(ent(a, 1).uuid)));
        def("Entity_IsBuilding", a -> v(ent(a, 1).point < 0));
        def("Entity_IsStrategicPoint", a -> v(ent(a, 1).point >= 0));
        def("Entity_StrategicPointHasStructure", a -> { Ent e = ent(a, 1); return v(e.point >= 0 && Match.postOn(arena, e)); });
        def("Entity_IsCapturedByPlayer", a -> v(ent(a, 1).side == side(a, 2)));
        def("Entity_Uncapture", a -> { Ent e = ent(a, 1); if (e.point >= 0) { var p = arena.dow.points.get(e.point); p.owner = -1; p.attacker = -1; p.progress = 0; e.side = null; } return LuaValue.NIL; });
        def("Entity_GetBuildingProgress", a -> LuaValue.valueOf(ent(a, 1).progress));
        def("Entity_SetConstructionComplete", a -> { Census.Rec r = rec(ent(a, 1)); if (r != null && r.live instanceof gg.dowcraft.entity.StructureEntity s && !s.built()) s.build(1); return LuaValue.NIL; });
        def("Entity_ContainsAddOn", a -> { wait("building add-ons"); return LuaValue.FALSE; });
        def("Entity_ForceAddOn", a -> { wait("building add-ons"); return LuaValue.NIL; });
        def("Entity_SetPlayerOwner", a -> { wait("changing sides"); return LuaValue.NIL; });
        def("Entity_IsUnderAttack", a -> v(Match.hitLately(ent(a, 1).uuid)));
        def("Entity_IsUnderAttackByPlayer", a -> v(Match.hitLately(ent(a, 1).uuid)));
        def("Entity_CanSeeEntity", a -> { Ent p = ent(a, 1), q = ent(a, 2); return v(Math.hypot(p.x - q.x, p.z - q.z) < 40); });
        def("Entity_CanSeeSquad", a -> { Ent p = ent(a, 1); Squad q = squad(a, 2); return v(Math.hypot(p.x - q.x, p.z - q.z) < 40); });
        quiet(v(0), "Entity_GetActiveCommand", "Entity_GetProductionQueueSize", "Entity_GetProductionQueueItemType", "Entity_GetCoverType");
        quiet(v(""), "Entity_GetProductionQueueItemName");
        quiet(LuaValue.FALSE, "Entity_HasProductionQueue", "Entity_IsAbilityActive", "Entity_IsRelocating");
        quiet(LuaValue.NIL, "Entity_ResetConstructionState", "Entity_SetActionVariableFloat", "Entity_SetPosition", "Entity_SetWorldOwner");
    }

    private Ent place(Side s, String ebp, double x, double z, float done) {
        String n = Blueprints.base(ebp);
        if (n.contains("mine_field") || n.contains("mines")) { Match.mines(arena, s, x, z); return null; }
        Ent e = arena.createBuilding(s, n, x, z, Math.max(0.02f, done));
        if (e == null) wait("building " + n);
        return e;
    }

    private Census.Rec rec(Ent e) { return e.uuid == null ? null : Census.get(e.uuid); }

    private void kill(Ent e) {
        Census.Rec r = rec(e);
        if (r != null && r.live != null) r.live.kill();
        e.gone = true;
    }

    // ---- groups

    private void groups() {
        for (boolean squads : new boolean[]{true, false}) {
            String p = squads ? "SGroup_" : "EGroup_";
            def(p + "Create", a -> { Group n = arena.group(squads, a.arg1().tojstring(), true); return ref(n); });
            def(p + "FromName", a -> { Group n = arena.group(squads, a.arg1().tojstring(), true); arena.clean(n); return ref(n); });
            def(p + "Exists", a -> v(a.arg1().isstring() && arena.group(squads, a.arg1().tojstring(), false) != null));
            def(p + "Destroy", a -> { if (a.arg1().isnil()) return LuaValue.NIL; Group n = group(a, 1, squads); (squads ? arena.sgroups : arena.egroups).remove(n.name); handles.remove(n); return LuaValue.NIL; });
            def(p + "Clear", a -> { group(a, 1, squads).items.clear(); return LuaValue.NIL; });
            def(p + "GetName", a -> v(group(a, 1, squads).name));
            def(p + "Add", a -> { Object o = a.arg(2).isnumber() ? squad(a, 2) : a.arg(2).touserdata(); if (o != null) group(a, 1, squads).items.add(o); return LuaValue.NIL; });
            def(p + "Remove", a -> { Object o = a.arg(2).touserdata(); if (o != null) group(a, 1, squads).items.remove(o); return LuaValue.NIL; });
            def(p + "AddGroup", a -> { Group to = group(a, 1, squads); to.items.addAll(new ArrayList<>(group(a, 2, squads).items)); return LuaValue.NIL; });
            def(p + "Count", a -> v(group(a, 1, squads).items.size()));
            def(p + "CountSpawned", a -> v(group(a, 1, squads).items.stream().filter(Scar::spawned).count()));
            def(p + "CountDeSpawned", a -> v(group(a, 1, squads).items.stream().filter(o -> !spawned(o)).count()));
            LuaKit.Fn at = a -> {
                int i = a.checkint(2);
                for (Object o : group(a, 1, squads).items) if (spawned(o) && --i == 0) return ref(o);
                return LuaValue.NIL;
            };
            def(p + (squads ? "GetSpawnedSquadAt" : "GetSpawnedEntityAt"), at);
            def(p + (squads ? "ContainsSquad" : "ContainsEntity"), a -> v(group(a, 1, squads).items.contains(a.arg(2).touserdata())));
            def(p + "GetPosition", a -> {
                double x = 0, z = 0;
                int n = 0;
                for (Object o : group(a, 1, squads).items) {
                    x += o instanceof Squad q ? q.x : ((Ent) o).x;
                    z += o instanceof Squad q ? q.z : ((Ent) o).z;
                    n++;
                }
                return n == 0 ? pos(arena.origin.getX(), 0, arena.origin.getZ()) : pos(x / n, 0, z / n);
            });
            def(p + "ForEach", a -> each(group(a, 1, squads), a.checkfunction(2), true, true));
            def(p + "ForEachEx", a -> each(group(a, 1, squads), a.checkfunction(2), a.arg(3).toboolean(), a.arg(4).toboolean()));
            def(p + "ForEachExPosition", a -> each(group(a, 1, squads), a.checkfunction(2), true, true));
            def(p + "ForEachAllOrAny", a -> any(group(a, 1, squads), a.arg(2).toboolean(), a.checkfunction(3), true, true));
            def(p + "ForEachAllOrAnyEx", a -> any(group(a, 1, squads), a.arg(2).toboolean(), a.checkfunction(3), a.arg(4).toboolean(), a.arg(5).toboolean()));
        }
        def("SGroup_ContainsBlueprints", a -> {
            Group gr = group(a, 1, true);
            Set<String> names = new HashSet<>();
            LuaValue t = a.arg(2);
            if (t.istable()) for (LuaValue k : ((LuaTable) t).keys()) names.add(Blueprints.base(t.get(k).tojstring())); else names.add(Blueprints.base(t.tojstring()));
            boolean all = a.arg(3).toboolean();
            int n = 0;
            for (Object o : gr.items) if (names.contains(((Squad) o).sbp)) n++;
            return v(all ? n > 0 && n == gr.items.size() : n > 0);
        });
        def("SGroup_WasAttacked", a -> v(group(a, 1, true).items.stream().anyMatch(o -> ((Squad) o).hitAt + 30 > arena.world.getTime())));
        quiet(LuaValue.NIL, "SGroup_FacePosition");
    }

    private static boolean spawned(Object o) {
        return o instanceof Squad q ? q.spawned : !((Ent) o).planned;
    }

    private LuaValue each(Group gr, LuaFunction f, boolean in, boolean out) {
        int i = 0;
        for (Object o : new ArrayList<>(gr.items)) {
            if (spawned(o) ? !in : !out) continue;
            i++;
            if (f.call(ref(gr), v(i), ref(o)).toboolean()) return LuaValue.TRUE;
        }
        return LuaValue.FALSE;
    }

    private LuaValue any(Group gr, boolean all, LuaFunction f, boolean in, boolean out) {
        int i = 0, yes = 0;
        for (Object o : new ArrayList<>(gr.items)) {
            if (spawned(o) ? !in : !out) continue;
            i++;
            if (f.call(ref(gr), v(i), ref(o)).toboolean()) { yes++; if (!all) return LuaValue.TRUE; } else if (all) return LuaValue.FALSE;
        }
        return v(all && i > 0 && yes == i);
    }

    // ---- modifiers

    private void modifiers() {
        def("Modifier_Create", a -> {
            String type = a.arg(2).tojstring().toLowerCase(Locale.ROOT);
            if (!Match.works(type)) wait("effect " + type);
            return ref(new ModSpec(a.checkint(1), Blueprints.base(type), a.checkint(3), a.arg(4).toboolean(), a.arg(5).isboolean() ? (a.arg(5).toboolean() ? 1 : 0) : a.checkdouble(5), Blueprints.base(a.arg(6).isnil() ? "" : a.arg(6).tojstring())));
        });
        def("Modifier_ApplyToPlayer", a -> { ModSpec m = get(a, 1, ModSpec.class); return v(Mods.apply(side(a, 2).faction, m.type(), m.usage(), m.exclusive(), m.value(), m.app() == 2 ? "" : m.target())); });
        def("Modifier_ApplyToSquad", a -> { ModSpec m = get(a, 1, ModSpec.class); Squad q = squad(a, 2); return v(Mods.apply(q.side.faction, m.type(), m.usage(), m.exclusive(), m.value(), "#" + q.id)); });
        def("Modifier_ApplyToEntity", a -> { ModSpec m = get(a, 1, ModSpec.class); Ent e = ent(a, 2); if (e.side == null) return v(0); return v(Mods.apply(e.side.faction, m.type(), m.usage(), m.exclusive(), m.value(), "#" + e.uuid)); });
        def("Modifier_Destroy", a -> { handles.remove(a.arg1().touserdata()); return LuaValue.NIL; });
        def("Modifier_Remove", a -> { Mods.remove(a.checkint(1)); return LuaValue.NIL; });
        def("Modifier_Exists", a -> v(Mods.has(a.checkint(1))));
        def("Modifier_IsAppliedToEntity", a -> LuaValue.FALSE);
        quiet(LuaValue.NIL, "Modifier_Player_FX_Enable", "Modifier_SGroup_FX_Toggle");
    }

    // ---- what players see and hear

    private void screen() {
        def("Loc_ConvertNumber", a -> loc(a.arg1().isnumber() ? String.valueOf((long) Math.floor(a.checkdouble(1))) : text(a.arg1())));
        def("Loc_FormatText1", a -> loc(fill(text(a.arg1()), text(a.arg(2)))));
        def("Loc_FormatText2", a -> loc(fill(text(a.arg1()), text(a.arg(2)), text(a.arg(3)))));
        def("Loc_FormatText3", a -> loc(fill(text(a.arg1()), text(a.arg(2)), text(a.arg(3)), text(a.arg(4)))));
        def("Loc_FormatTime", a -> loc(clock((int) (a.checkdouble(2) * slow()))));
        def("EventCue_DoEvent", a -> { if (!resuming()) Hud.cue(arena.server, text(a.arg(3)), text(a.arg(4)), a.arg(1).tojstring()); return LuaValue.NIL; });
        def("W40k_TextTitleFade", a -> { Hud.title(arena.server, text(a.arg1())); return LuaValue.NIL; });
        def("WinWarning_Add", a -> { if (a.arg1().tojstring().startsWith("AITrashTalk")) return LuaValue.NIL; Hud.line("w" + a.arg1().tojstring(), text(a.arg(3))); return LuaValue.NIL; });
        def("WinWarning_Exists", a -> v(Hud.has("w" + a.arg1().tojstring())));
        def("WinWarning_SetText", a -> { if (a.arg1().tojstring().startsWith("AITrashTalk")) { String x = text(a.arg(2)); if (!x.isBlank()) for (var q : gg.dowcraft.apoc.world.Match.server().getPlayerManager().getPlayerList()) q.sendMessage(net.minecraft.text.Text.literal("<" + x.replaceFirst(": ", "> ")).formatted(net.minecraft.util.Formatting.GRAY)); return LuaValue.NIL; } Hud.line("w" + a.arg1().tojstring(), text(a.arg(2))); return LuaValue.NIL; });
        def("WinWarning_Remove", a -> { Hud.remove("w" + a.arg1().tojstring()); return LuaValue.NIL; });
        def("Taskbar_SetStrategicUITimer", a -> { Hud.line("t" + a.arg1().tojstring(), side(a, 2).name + ": " + clock((int) (a.checkdouble(3) * slow()))); return LuaValue.NIL; });
        def("Taskbar_HideStrategicUITimer", a -> { Hud.remove("t" + a.arg1().tojstring()); return LuaValue.NIL; });
        def("Objective_AddInternal", a -> { objective(a); return LuaValue.NIL; });
        def("Objective_AddInternalPlayer", a -> { objective(a); return LuaValue.NIL; });
        def("Objective_AddSubInternal", a -> { objective(a); return LuaValue.NIL; });
        def("Objective_Exists", a -> v(objectives.containsKey(a.arg1().toint())));
        def("Objective_GetState", a -> v(objectives.getOrDefault(a.arg1().toint(), 0)));
        def("Objective_SetState", a -> {
            int id = a.arg1().toint(), st = a.checkint(2);
            objectives.put(id, st);
            Hud.objective(id, Hud.objectiveText(id), st);
            return LuaValue.NIL;
        });
        quiet(LuaValue.NIL, "Objective_ShowScreen", "Taskbar_EnableStrategicUI", "EventCue_Enable", "Fade_Start", "W40k_Letterbox", "W40k_Autosave", "W40k_ImageFade", "W40k_SelectEGroup", "W40k_SwitchToPlayer",
                "W40k_StopMinimapPing", "Camera_FocusOnTargetPos", "CPath_Start", "CPath_CutToPoint", "Anim_PushNISAction", "Anim_PopNISAction", "Anim_PlaySGroupAnim", "Flash_OtherButton",
                "FOW_RevealArea", "FOW_UnRevealArea", "FOW_RevealSGroup", "FOW_TagEGroup");
        quiet(v(0), "Objective_PingAdd", "W40k_MinimapPing", "SU_Timer_GetRemaining");
        quiet(LuaValue.FALSE, "Misc_DetectKeyboardInput", "Misc_DetectMouseInput");
        def("FOW_RevealAll", a -> { Match.revealAll(true); return LuaValue.NIL; });
        def("Sound_Play", a -> { if (!resuming()) Hud.sound(arena.server, a.arg1().tojstring()); return v(1); });
        def("Sound_PlayStinger", a -> { Hud.music(arena.server, a.arg1().tojstring()); return LuaValue.NIL; });
        LuaKit.Fn speech = a -> LuaValue.NIL;
        def("W40k_PlaySpeech", speech);
        def("W40k_PlaySquadSpeech", speech);
        def("Sound_PlaylistClear", a -> { Hud.playlist.clear(); return LuaValue.NIL; });
        def("Sound_PlaylistAddTrack", a -> { Hud.playlist.add(a.arg(2).tojstring().replace('\\', '/')); return LuaValue.NIL; });
        def("Sound_PlaylistPlayNow", a -> { Hud.music(arena.server, a.arg(2).tojstring()); return LuaValue.NIL; });
        quiet(LuaValue.NIL, "Sound_PlaylistMute", "Sound_PlaylistUnMute", "Sound_PlaylistSetLooping", "Sound_PlaylistSetSilence", "Sound_PlaylistSetorder", "Sound_PlaylistStart");
        // two helpers the ported add-ons expect; UA's folder doesn't have them
        def("Player_GetNextAvailableScarButton", a -> v(buttons.size() + 1));
        def("Player_SetScarButton", a -> LuaValue.TRUE);
        // buttons that rules put on the screen: shown in our own panel
        LuaKit.Fn add = a -> {
            Button b = new Button();
            b.id = buttons.size() + 1;
            b.visible = a.arg(a.arg1().isboolean() ? 1 : 2).toboolean();
            buttons.put(b.id, b);
            return v(b.id);
        };
        def("Button_Add", add);
        def("Button_AddAbility", add);
        def("Button_SetTooltip", a -> { Button b = buttons.get(a.checkint(1)); if (b != null) b.title = text(a.arg(2)); return LuaValue.NIL; });
        def("Button_SetVisible", a -> { Button b = buttons.get(a.checkint(1)); if (b != null) b.visible = a.arg(2).toboolean(); return LuaValue.NIL; });
        def("Button_GetPressed", a -> { Button b = buttons.get(a.checkint(1)); if (b == null || !b.pressed) return LuaValue.FALSE; b.pressed = false; return LuaValue.TRUE; });
        def("Button_GetPressedPosition", a -> { ServerPlayerEntity p = arena.world.getPlayers().isEmpty() ? null : arena.world.getPlayers().get(0); return p == null ? pos(arena.origin.getX(), 0, arena.origin.getZ()) : pos(p.getX(), 0, p.getZ()); });
        def("Button_Remove", a -> { buttons.remove(a.checkint(1)); return LuaValue.NIL; });
        quiet(LuaValue.NIL, "Button_SetTextures", "Button_SetIndexHint", "Button_SetEnabled", "Button_VisibilityAddEGroup", "Button_VisibilityAddNoSelection", "Button_VisibilityAddSGroup", "Button_VisibilityRemove", "Button_VisibilityUpdateAll");
        g.set("UA_CampaignAddons", LuaValue.NIL);
        quiet(LuaValue.NIL, "UA_MatchData");
    }

    private void objective(Varargs a) {
        int id = a.arg1().toint();
        objectives.put(id, 1);
        String t = text(a.arg1());
        // Instant Action's own title is a stray line in UA's text list
        Hud.objective(id, t.startsWith("ULTIMATE APOCALYPSE") ? "Instant Action" : t.replaceFirst("^Win/lose: ", ""), 1);
    }

    // ---- orders

    private void orders() {
        def("Command_Squad", a -> {
            int c = a.checkint(3);
            for (Object o : members(a, 2)) {
                Squad q = (Squad) o;
                if (is(c, "SCMD_Stop")) arena.stop(q);
                else if (is(c, "SCMD_Destroy")) { for (Census.Rec r : q.members()) if (r.live != null) r.live.kill(); q.gone = true; }
                else if (is(c, "SCMD_ReinforceTrooper")) Match.reinforce(arena, q);
                else if (is(c, "SCMD_ReinforceLeader")) Match.addLeader(q);
            }
            return LuaValue.NIL;
        });
        def("Command_SquadExt", a -> {
            int c = a.checkint(3);
            for (Object o : members(a, 2)) if (is(c, "SCMD_ReinforceTrooper") || is(c, "SCMD_ReinforceTrooperOverwatch")) for (int i = 0; i < Math.max(1, a.optint(4, 1)); i++) Match.reinforce(arena, (Squad) o);
                else if (is(c, "SCMD_ReinforceLeader")) Match.addLeader((Squad) o);
            return LuaValue.NIL;
        });
        def("Command_SquadPos", a -> { BlockPos p = block(a, 4); for (Object o : members(a, 2)) arena.order((Squad) o, p); return LuaValue.NIL; });
        def("Command_SquadMoveToPosOffset", a -> { BlockPos p = block(a, 3); for (Object o : members(a, 2)) arena.order((Squad) o, p); return LuaValue.NIL; });
        LuaKit.Fn follow = a -> {
            for (Object t : members(a, 3)) {
                BlockPos p = BlockPos.ofFloored(((Squad) t).x, ((Squad) t).y, ((Squad) t).z);
                for (Object o : members(a, 2)) arena.order((Squad) o, p);
                break;
            }
            return LuaValue.NIL;
        };
        def("Command_SquadMoveToSGroupOffset", follow);
        def("Command_SquadSquad", a -> {
            for (Object t : members(a, 4)) { for (Object o : members(a, 2)) arena.order((Squad) o, BlockPos.ofFloored(((Squad) t).x, ((Squad) t).y, ((Squad) t).z)); break; }
            return LuaValue.NIL;
        });
        def("Command_SquadEntity", a -> {
            Object t = a.arg(4).isstring() || a.arg(4).touserdata() instanceof Group ? group(a, 4, false).items.stream().findFirst().orElse(null) : a.arg(4).touserdata();
            if (t instanceof Ent e) for (Object o : members(a, 2)) arena.order((Squad) o, BlockPos.ofFloored(e.x, e.y, e.z));
            return LuaValue.NIL;
        });
        LuaKit.Fn ability = a -> {
            wait("UA abilities");
            for (Object o : members(a, 2)) for (Census.Rec r : ((Squad) o).members()) if (r.live != null) Match.useAbility(r.live);
            return LuaValue.NIL;
        };
        for (String n : new String[]{"Command_SquadAbilitySelf", "Command_SquadAbilitySGroup", "Command_SquadAbilityEGroup", "Command_SquadAbilityPos"}) def(n, ability);
        LuaKit.Fn power = a -> { wait("UA building abilities"); return LuaValue.NIL; };
        for (String n : new String[]{"Command_EntityAbilitySelf", "Command_EntityAbilitySGroup", "Command_EntityAbilityPos"}) def(n, power);
        def("Command_Entity", a -> {
            if (is(a.checkint(3), "CMD_Destroy")) for (Object o : entMembers(a, 2)) kill((Ent) o);
            return LuaValue.NIL;
        });
        def("Command_ConstructBuilding", a -> { wait("building orders"); return LuaValue.NIL; });
        def("Command_EntityBuild", a -> { wait("training orders"); return LuaValue.NIL; });
        def("Command_EntityRelocate", a -> { wait("moving buildings"); return LuaValue.NIL; });
        def("Command_SquadPossesion", a -> { wait("possession"); return LuaValue.NIL; });
    }

    private boolean is(int c, String name) { return g.get(name).toint() == c; }

    private List<Object> members(Varargs a, int i) {
        LuaValue x = a.arg(i);
        if (x.touserdata() instanceof Squad q) return List.of(q);
        return new ArrayList<>(group(a, i, true).items);
    }

    private List<Object> entMembers(Varargs a, int i) {
        if (a.arg(i).touserdata() instanceof Ent e) return List.of(e);
        return new ArrayList<>(group(a, i, false).items);
    }

    public void ended() {
        for (LuaFunction f : ends) call(f, "");
    }

    public void hurt(LivingEntity e, int byFaction) {
        Squad q = arena.squadOf(e);
        if (q == null) return;
        q.hitAt = arena.world.getTime();
        q.hitBy = byFaction;
    }
}
