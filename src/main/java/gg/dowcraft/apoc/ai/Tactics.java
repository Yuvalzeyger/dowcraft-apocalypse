package gg.dowcraft.apoc.ai;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.kit.Buffs;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.kit.Leaders;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.script.LuaKit;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Morale;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/** Runs UA's own tactics files (data/ai) for enemy squads that meet somebody: which ability when and at whom, whom to join, when to fall back. Where they march is the commander's business. */
public final class Tactics {
    private static final ExecutorService loader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "UA tactics"); t.setDaemon(true); return t; });
    /** One world of scripts for each army. */
    private static final Map<Integer, Mind> minds = new HashMap<>();
    private static final Map<Integer, Future<Mind>> coming = new HashMap<>();
    private static final Set<String> told = new HashSet<>();
    /** Squads as the scripts see them, the same object as long as the squad lives. */
    private static final Map<String, Unit> units = new HashMap<>();
    private static int next = 10;
    public static int casts, joins, moves, steps, errors;

    private Tactics() {}

    public static void clear() { minds.clear(); coming.clear(); units.clear(); }

    // ---- a squad

    private static final class Unit {
        final String key;
        final int id = next++;
        List<Census.Rec> men = List.of();
        List<LivingEntity> live = List.of();
        LuaValue lua, tactic;
        int melee = 1, stance;
        float last = -1;
        long hurt = -9999, moved = -9999, lost;
        Vec3d pos = Vec3d.ZERO;

        Unit(String key) { this.key = key; }

        LivingEntity head() { return live.isEmpty() ? null : live.get(0); }
        String sbp() { return men.isEmpty() ? "" : men.get(0).sbp; }
        String ebps() { LivingEntity e = head(); return e instanceof WarriorEntity w ? w.baseRole() == null ? null : w.baseRole().row().ebps() : e instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : null; }
        boolean vehicle() { return head() instanceof VehicleEntity; }
        boolean human() { return head() instanceof ServerPlayerEntity; }
        DowData.Role role() { return head() instanceof WarriorEntity w ? w.role() : head() instanceof ServerPlayerEntity p ? DowWorld.playerRole(p) : null; }
        boolean ranged() { DowData.Role r = role(); return r == null || r.ranged() != null; }
        LivingEntity target() { for (LivingEntity e : live) if (e instanceof MobEntity m && m.getTarget() != null && m.getTarget().isAlive()) return m.getTarget(); return null; }

        void look(long now) {
            live = new ArrayList<>();
            float hp = 0;
            double x = 0, y = 0, z = 0;
            for (Census.Rec r : men) if (r.live != null && r.live.isAlive()) { live.add(r.live); hp += r.live.getHealth(); x += r.live.getX(); y += r.live.getY(); z += r.live.getZ(); }
            if (last >= 0 && hp < last - 0.5f) hurt = now;
            last = hp;
            if (!live.isEmpty()) pos = new Vec3d(x / live.size(), y / live.size(), z / live.size());
        }
    }

    // ---- one army's scripts

    private static final class Mind {
        final Globals g = LuaKit.plain();
        final int side;
        LuaValue race = LuaValue.NIL;
        LuaTable mine = new LuaTable(), foes = new LuaTable();
        LuaTable unit;
        final List<String> ids = new ArrayList<>();
        ServerWorld w;
        long now;

        Mind(int side, String name) {
            this.side = side;
            unit = methods();
            g.set("J", bridge());
            try (InputStream in = Tactics.class.getResourceAsStream("/apoc_tactics/field.lua")) { LuaKit.load(g, new String(in.readAllBytes(), StandardCharsets.ISO_8859_1), "field").call(); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            LuaKit.budget(LuaKit.STEP_LIMIT);
            race = g.get("__race").call(LuaValue.valueOf(name));
        }

        LuaValue vec(double x, double y, double z) { return g.get("Vector3f").call(LuaValue.valueOf(x), LuaValue.valueOf(y), LuaValue.valueOf(z)); }
        LuaValue vec(BlockPos p) { return p == null ? vec(0, 0, 0) : vec(p.getX(), p.getY(), p.getZ()); }

        LuaValue wrap(Unit u) {
            if (u.lua == null) { u.lua = LuaValue.userdataOf(u); }
            LuaTable m = new LuaTable();
            m.set("__index", unit);
            u.lua.setmetatable(m);
            return u.lua;
        }

        private LuaTable bridge() {
            LuaTable j = new LuaTable();
            def(j, "load", a -> {
                String p = "ai/" + a.checkjstring(1);
                byte[] b = UaFiles.read(p);
                if (b == null) return LuaValue.NIL;
                try { LuaKit.load(g, new String(b, StandardCharsets.ISO_8859_1), p).call(); } catch (org.luaj.vm2.LuaError e) { tell(p + ": " + e.getMessage()); }
                return LuaValue.NIL;
            });
            def(j, "mine", a -> mine);
            def(j, "foes", a -> foes);
            def(j, "race", a -> LuaValue.valueOf(Blueprints.race(side)));
            def(j, "foerace", a -> LuaValue.valueOf(Blueprints.race(foe())));
            def(j, "home", a -> vec(home(side)));
            def(j, "foehome", a -> vec(home(foe())));
            def(j, "tier", a -> LuaValue.valueOf(Commander.tier(side)));
            def(j, "bank", a -> { double[] p = Commander.purse(side); int k = (int) a.optdouble(1, 0); return LuaValue.valueOf(p == null || k > 1 ? k == 2 ? 40 : 500 : p[k]); });
            def(j, "ability", a -> { String n = a.optjstring(1, "").toLowerCase(Locale.ROOT); Ability x = n.isEmpty() ? null : Ability.get(n); if (x == null) return LuaValue.NIL; if (!ids.contains(x.id())) ids.add(x.id()); return LuaValue.valueOf(ids.indexOf(x.id()) + 1); });
            def(j, "where", a -> { StringBuilder b = new StringBuilder(); for (StackTraceElement e : new Throwable().getStackTrace()) if (b.length() < 200 && e.getClassName().contains("Tactics")) b.append(e.getMethodName()).append(e.getLineNumber()).append(' '); return LuaValue.valueOf(b.toString()); });
            def(j, "building", a -> LuaValue.valueOf(Blueprints.base(a.optjstring(1, "")).toLowerCase(Locale.ROOT)));
            def(j, "research", a -> LuaValue.valueOf(a.optjstring(1, "")));
            def(j, "buildings", a -> { int n = 0; String b = a.arg1().tojstring(); for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.faction == side && r.ebp.equalsIgnoreCase(b)) n++; return LuaValue.valueOf(n); });
            def(j, "researched", a -> { String b = a.arg1().tojstring().toLowerCase(Locale.ROOT); for (String t : Commander.techs().getOrDefault(side, Set.of())) if (t.endsWith("/" + b)) return LuaValue.TRUE; return LuaValue.FALSE; });
            def(j, "foebase", a -> LuaValue.NIL);
            def(j, "refuge", a -> { Vec3d at = pos(a.arg1()); BlockPos b = at == null ? null : refuge(at); if (b == null) return LuaValue.NIL; LuaTable t = new LuaTable(); LuaValue v = vec(b); t.set("GetPosition", LuaKit.fn(q -> v)); for (String k : new String[] {"x", "y", "z"}) t.set(k, v.get(k)); return t; }); // UA uses it both as a thing with a place and as the place itself
            return j;
        }

        int foe() { Commander.Army a = Commander.army(side); return a == null || a.focus < 0 ? 0 : a.focus; }

        BlockPos home(int f) {
            DowState st = DowWorld.state(Match.server());
            for (DowState.Choice c : st.choices.values()) if (c.faction == f && c.hq != null) return c.hq;
            for (DowState.Base b : st.bases) if (b.faction == f && !b.defeated) return b.pos;
            return BlockPos.ORIGIN;
        }

        BlockPos refuge(Vec3d from) {
            DowState st = DowWorld.state(Match.server());
            BlockPos best = null;
            double d = 120 * 120;
            for (DowState.Base b : st.bases) if (b.faction == side && !b.defeated) { double x = b.pos.getSquaredDistance(from.x, b.pos.getY(), from.z); if (x < d) { d = x; best = b.pos.add(8, 0, 8); } }
            for (DowState.Point p : st.points) if (p.owner == side) { double x = p.pos.getSquaredDistance(from.x, p.pos.getY(), from.z); if (x < d) { d = x; best = p.pos; } }
            return best;
        }

        static Unit self(Varargs a) { return a.arg1().isuserdata() ? (Unit) a.arg1().touserdata() : null; }
        static Vec3d pos(LuaValue v) { return !v.istable() ? null : new Vec3d(v.get("x").todouble(), v.get("y").todouble(), v.get("z").todouble()); }

        private Ability ability(Unit u, LuaValue id) { int k = id.isnumber() ? id.toint() : 0; if (k < 1 || k > ids.size()) return null; for (Ability a : Ability.of(u.ebps())) if (a.id().equals(ids.get(k - 1))) return a; return null; }

        private boolean can(Unit u, LuaValue id) {
            Ability a = ability(u, id);
            LivingEntity e = u.head();
            return a != null && !a.passive() && e != null && !u.human() && !Buffs.mute(e.getUuid()) && Cast.ready(e, a, side);
        }

        private LuaValue cast(Unit u, LuaValue id, LivingEntity at, Vec3d spot) {
            Ability a = ability(u, id);
            if (a == null || !can(u, id)) return LuaValue.FALSE;
            LivingEntity by = u.head();
            for (LivingEntity x : u.live) if (at != null && x.squaredDistanceTo(at) < by.squaredDistanceTo(at)) by = x;
            Cast.use(by, a, at, spot, side);
            casts++;
            return LuaValue.TRUE;
        }

        private void go(Unit u, Vec3d to, boolean hurry) {
            // the commander leads the march; in a fight the squad may shift, give ground or close in
            if (to == null || u.human() || now - Math.max(u.hurt, u.target() == null ? -9999 : now) > 200 || to.squaredDistanceTo(u.pos) > 90 * 90 || now - u.moved < 30) return;
            u.moved = now;
            moves++;
            int i = 0;
            for (LivingEntity e : u.live) if (e instanceof MobEntity m) { m.getNavigation().startMovingTo(to.x + i % 3 * 1.5 - 1.5, DowWorld.surface(w, (int) to.x, (int) to.z).getY(), to.z + i / 3 * 1.5, hurry ? 1.35 : 1.1); i++; }
        }

        private LuaTable methods() {
            LuaTable m = new LuaTable();
            LuaValue no = LuaValue.FALSE, yes = LuaValue.TRUE;
            java.util.function.Function<Boolean, LuaValue> is = LuaValue::valueOf;
            def(m, "IsValid", a -> { Unit u = self(a); return is.apply(u != null && !u.live.isEmpty()); });
            def(m, "GetPosition", a -> { Vec3d p = self(a).pos; return vec(p.x, p.y, p.z); });
            def(m, "GetSquad", a -> a.arg1());
            def(m, "GetStats", a -> a.arg1());
            def(m, "GetID", a -> LuaValue.valueOf(self(a).id));
            def(m, "GetSquadName", a -> LuaValue.valueOf(self(a).sbp()));
            def(m, "GetName", a -> LuaValue.valueOf(self(a).sbp()));
            def(m, "GetClass", a -> LuaValue.valueOf(kind(self(a))));
            def(m, "GetProRatedCost", a -> { Unit u = self(a); return LuaValue.valueOf(worth(u)); });
            def(m, "GetCost", a -> LuaValue.valueOf(worth(self(a))));
            def(m, "GetEffectivenessRating", a -> { Unit u = self(a); String e = u.ebps(); int k = a.optint(2, 0); return LuaValue.valueOf(e == null ? 1 : gg.dowcraft.apoc.world.Scale.against(e, k < 0 || k >= CLASSES.length ? "tp_infantry_med" : CLASSES[k])); });
            def(m, "GetNumTroopers", a -> LuaValue.valueOf(self(a).live.size()));
            def(m, "GetMaxTroopers", a -> LuaValue.valueOf(self(a).men.size()));
            def(m, "GetLeaderCount", a -> LuaValue.valueOf(1));
            def(m, "GetMaxLeaderCount", a -> LuaValue.valueOf(1));
            def(m, "HasLeader", a -> yes);
            def(m, "GetHealthPercentage", a -> { Unit u = self(a); float n = 0, x = 0; for (LivingEntity e : u.live) { n += e.getHealth(); x += e.getMaxHealth(); } return LuaValue.valueOf(x <= 0 ? 0 : n / x); });
            def(m, "GetMoralePercentage", a -> is(self(a), false) ? LuaValue.valueOf(0.1) : LuaValue.valueOf(1));
            def(m, "IsBroken", a -> is.apply(is(self(a), false)));
            def(m, "IsInCombat", a -> is.apply(self(a).target() != null || now - self(a).hurt < 60));
            def(m, "IsAttacking", a -> is.apply(self(a).target() != null));
            def(m, "IsUnderAttack", a -> is.apply(now - self(a).hurt < 60));
            def(m, "WasRecentlyHurt", a -> is.apply(now - self(a).hurt < 100));
            def(m, "WasAttackedSince", a -> is.apply(now - self(a).hurt < 100));
            def(m, "IsInStateMove", a -> is.apply(self(a).target() == null && self(a).head() instanceof MobEntity e && !e.getNavigation().isIdle()));
            def(m, "IsInStateAttackMove", a -> no);
            def(m, "IsIdle", a -> is.apply(self(a).target() == null && self(a).head() instanceof MobEntity e && e.getNavigation().isIdle()));
            for (String s : new String[] {"IsCapturing", "IsLocked", "IsUsingAbility", "IsReinforcing", "HasUpgradableTrooper", "IsBuilding", "IsEngineer", "IsBuildProgressing", "CanReinforce", "CanDirectSpawn", "CanPossess", "CanUnload", "CanEntrench", "CanRepair", "CanHarvest", "CanMeleeDance", "CanCannibalize", "CanCapture", "CanBeRepaired", "IsDetector", "CanJump", "CanJumpToPosition"}) def(m, s, a -> no);
            for (String s : new String[] {"GetNumCorpses", "GetJumpDistance"}) def(m, s, a -> LuaValue.ZERO);
            def(m, "HasSetupTime", a -> is.apply(gg.dowcraft.apoc.kit.Traits.of(self(a).ebps()).setup() > 0));
            def(m, "IsRanged", a -> is.apply(self(a).vehicle() || self(a).ranged()));
            def(m, "IsVehicle", a -> is.apply(self(a).vehicle()));
            def(m, "IsInfiltrating", a -> { LivingEntity e = self(a).head(); return is.apply(e != null && (e.isInvisible() || Buffs.hidden(e.getUuid()))); });
            def(m, "GetEntities", a -> { int[] i = {0}; LuaValue s = a.arg1(); return LuaKit.fn(x -> i[0]++ == 0 ? s : LuaValue.NIL); });
            def(m, "GetEntity", a -> a.arg1());
            def(m, "GetMeleeStance", a -> LuaValue.valueOf(self(a).melee));
            def(m, "DoSetMeleeStance", a -> { self(a).melee = a.optint(2, 1); return LuaValue.NIL; });
            def(m, "DoSetDefaultMeleeStance", a -> LuaValue.NIL);
            def(m, "GetStance", a -> LuaValue.valueOf(self(a).stance));
            def(m, "DoSetStance", a -> { self(a).stance = a.optint(2, 0); return LuaValue.NIL; });
            def(m, "GetTactic", a -> tactic(self(a)));
            // leaders
            def(m, "CanAttachTo", a -> { Unit u = self(a), h = a.arg(2).isuserdata() ? (Unit) a.arg(2).touserdata() : null; return is.apply(h != null && !u.men.isEmpty() && !h.men.isEmpty() && Leaders.may(u.men.get(0), h.men.get(0))); });
            def(m, "DoAttachSquad", a -> { Unit u = self(a), h = a.arg(2).isuserdata() ? (Unit) a.arg(2).touserdata() : null; if (h != null && !u.men.isEmpty() && !h.men.isEmpty() && Leaders.join(u.men.get(0), h.men.get(0))) joins++; return LuaValue.NIL; });
            def(m, "DoDetachSquad", a -> { Unit u = self(a); if (!u.men.isEmpty()) Leaders.leave(u.men.get(0)); return LuaValue.NIL; });
            def(m, "IsAttached", a -> is.apply(!self(a).men.isEmpty() && Leaders.joined(self(a).men.get(0))));
            def(m, "HasSquadAttached", a -> { Unit u = self(a); if (u.men.isEmpty()) return no; for (Census.Rec r : Leaders.of(u.men.get(0))) if (a.arg(2).isnil() || r.sbp.equals(a.arg(2).tojstring())) return yes; return no; });
            def(m, "GetAttachedHealthPercentage", a -> { Unit u = self(a); for (Census.Rec r : u.men.isEmpty() ? List.<Census.Rec>of() : Leaders.of(u.men.get(0))) if (r.live != null) return LuaValue.valueOf(r.live.getHealth() / r.live.getMaxHealth()); return LuaValue.valueOf(1); });
            // abilities
            def(m, "CanDoAbility", a -> is.apply(can(self(a), a.arg(2))));
            def(m, "GetAbilityRange", a -> { Ability x = ability(self(a), a.arg(2)); return LuaValue.valueOf(x == null ? 0 : Math.max(x.range(), x.aimed() ? 0 : x.radius())); });
            def(m, "DoSpecialAbility", a -> cast(self(a), a.arg(2), null, null));
            def(m, "DoSpecialAbilitySquad", a -> { Unit t = a.arg(3).isuserdata() ? (Unit) a.arg(3).touserdata() : null; return cast(self(a), a.arg(2), t == null ? null : t.head(), null); });
            def(m, "DoSpecialAbilityEntity", a -> { Unit t = a.arg(3).isuserdata() ? (Unit) a.arg(3).touserdata() : null; return cast(self(a), a.arg(2), t == null ? null : t.head(), null); });
            def(m, "DoSpecialAbilityPos", a -> { Vec3d p = pos(a.arg(3)); return p == null ? no : cast(self(a), a.arg(2), null, new Vec3d(p.x, DowWorld.surface(w, (int) p.x, (int) p.z).getY(), p.z)); });
            // moving
            def(m, "DoMove", a -> { go(self(a), pos(a.arg(2)), false); return LuaValue.NIL; });
            def(m, "DoAttackMove", a -> { go(self(a), pos(a.arg(2)), false); return LuaValue.NIL; });
            def(m, "DoMoveToClosestSafePoint", a -> { BlockPos b = refuge(self(a).pos); if (b != null) { Vec3d d = Vec3d.ofCenter(b).subtract(self(a).pos); go(self(a), d.length() < 24 ? Vec3d.ofCenter(b) : self(a).pos.add(d.normalize().multiply(24)), true); } return b == null ? no : yes; });
            LuaTable last = new LuaTable();
            last.set("__index", LuaKit.fn(a -> { String n = a.arg(2).tojstring(); boolean asks = n.startsWith("Is") || n.startsWith("Can") || n.startsWith("Has"); return LuaKit.fn(q -> asks ? no : LuaValue.NIL); }));
            m.setmetatable(last);
            return m;
        }

        private static boolean is(Unit u, boolean def) { return u.head() instanceof WarriorEntity x ? Morale.broken(x) : def; }

        LuaValue tactic(Unit u) {
            if (u.tactic == null) {
                u.tactic = LuaValue.NIL;
                try { u.tactic = g.get("__tactic").call(race, wrap(u), LuaValue.valueOf(u.vehicle())); } catch (RuntimeException e) { tell("new " + u.sbp() + ": " + e.getMessage()); }
            }
            return u.tactic;
        }

        void step(Unit u) {
            LuaKit.budget(3_000_000);
            if (u.human() || tactic(u).isnil()) return;
            LivingEntity t = u.target();
            Vec3d at = t == null ? u.pos : t.getPos();
            LuaKit.budget(3_000_000);
            steps++;
            try { g.get("__step").invoke(LuaValue.varargsOf(new LuaValue[] {u.tactic, LuaValue.valueOf(t != null), LuaValue.valueOf(at.x), LuaValue.valueOf(at.z), LuaValue.valueOf(now / 20.0)})); } catch (RuntimeException e) { errors++; tell(u.sbp() + ": " + e.getMessage()); }
        }
    }

    private static void def(LuaTable t, String n, LuaKit.Fn f) { t.set(n, LuaKit.fn(f)); }

    private static void tell(String s) { if (told.size() < 60 && told.add(s.replaceFirst("^[a-z_]+: ", ""))) Apocalypse.LOG.info("UA tactics: {}", s.length() > 260 ? s.substring(0, 260) : s); }

    /** The armour each of UA's unit classes wears, in its order. */
    private static final String[] CLASSES = {"tp_infantry_low", "tp_infantry_med", "tp_infantry_high", "tp_infantry_heavy_med", "tp_infantry_heavy_high", "tp_vehicle_low", "tp_vehicle_med", "tp_vehicle_high", "tp_monster_med", "tp_monster_high", "tp_commander", "tp_building_low", "tp_building_med", "tp_building_high", "tp_air_low", "tp_air_med", "tp_air_high"};

    /** UA's classes of units, by armour and price. */
    private static int kind(Unit u) {
        if (u.head() instanceof ServerPlayerEntity) return 10;
        String arm = u.head() == null ? "" : gg.dowcraft.apoc.world.Scale.armourOf(u.head());
        DowData.Role r = u.role();
        if (r != null && r.row().tier().equals("commander")) return 10;
        if (arm.contains("air") || u.head() instanceof VehicleEntity v && v.row() != null && v.row().kind().equals("air")) return 15;
        if (arm.contains("vehicle")) return arm.contains("low") ? 5 : arm.contains("high") || arm.contains("titan") ? 7 : 6;
        if (arm.contains("monster") || arm.contains("living") || arm.contains("daemon")) return arm.contains("high") ? 9 : 8;
        if (arm.contains("heavy")) return arm.contains("high") ? 4 : 3;
        if (arm.contains("commander")) return 10;
        return arm.contains("high") ? 2 : arm.contains("low") ? 0 : u.vehicle() ? 6 : 1;
    }

    private static double worth(Unit u) { String e = u.ebps(); if (e == null) return 300; Apex.Price p = Apex.price(Blueprints.base(e), Math.max(1, u.live.size())); return p.req() + p.power() * 2; }

    // ---- the round, once a second

    private static Unit unit(String key) { return units.computeIfAbsent(key, Unit::new); }

    public static void tick(ServerWorld w) {
        if (!Match.settings().on(WorldOption.UA_TACTICS) || !Match.settings().on(WorldOption.ENEMY_AI) || !UaFiles.ready()) return;
        long now = w.getTime();
        Map<String, List<Census.Rec>> squads = new LinkedHashMap<>();
        for (Census.Rec r : Census.all()) if (r.live != null && r.live.isAlive() && r.live.getWorld() == w && (r.kind == Census.Kind.WARRIOR || r.kind == Census.Kind.VEHICLE)) squads.computeIfAbsent(Leaders.key(r), k -> new ArrayList<>()).add(r);
        units.keySet().removeIf(k -> !squads.containsKey(k) && !k.startsWith("p"));
        Map<Integer, List<Unit>> bySide = new HashMap<>();
        for (var e : squads.entrySet()) { Unit u = unit(e.getKey()); u.men = e.getValue(); u.look(now); bySide.computeIfAbsent(u.men.get(0).faction, k -> new ArrayList<>()).add(u); }
        for (ServerPlayerEntity p : w.getPlayers()) {
            if (!p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            int f = DowWorld.playerFaction(p);
            Unit u = unit("p" + p.getUuid());
            Census.Rec r = new Census.Rec();
            r.live = p; r.faction = f; r.kind = Census.Kind.WARRIOR; r.id = p.getUuid();
            DowData.Role role = f < 0 ? null : DowWorld.playerRole(p);
            r.sbp = role == null ? "" : Blueprints.squadOf(role.row().ebps());
            u.men = List.of(r);
            u.look(now);
            bySide.computeIfAbsent(f, k -> new ArrayList<>()).add(u);
        }
        for (var e : bySide.entrySet()) {
            int f = e.getKey();
            if (Commander.army(f) == null) continue;
            // only those who have somebody to fight
            List<Unit> foes = new ArrayList<>();
            for (var o : bySide.entrySet()) if (o.getKey() != f && !Teams.allied(f, o.getKey())) foes.addAll(o.getValue());
            List<Unit> busy = new ArrayList<>();
            for (Unit u : e.getValue()) if (!u.human() && !u.men.isEmpty() && u.men.get(0).owner == null && foes.stream().anyMatch(x -> x.pos.squaredDistanceTo(u.pos) < 60 * 60)) busy.add(u);
            if (busy.isEmpty()) continue;
            Mind m = mind(f);
            if (m == null) continue;
            m.w = w; m.now = now;
            m.mine = table(m, e.getValue()); m.foes = table(m, foes);
            int n = 0, fresh = 0;
            for (Unit u : busy) { if (u.tactic == null && fresh++ >= 2) continue; if ((u.id + now / 20) % Math.max(1, busy.size() / 14 + 1) != 0) continue; m.step(u); if (++n >= 16) break; }
        }
    }

    /** For the self tests: every unit of a race meets a few enemies, and its tactic runs a few rounds. */
    public static String lab(ServerWorld w, int f, BlockPos at) {
        steps = casts = joins = moves = errors = 0;
        long t = System.nanoTime();
        Mind m = new Mind(f, Blueprints.race(f));
        double load = (System.nanoTime() - t) / 1e6;
        List<Unit> mine = new ArrayList<>(), foes = new ArrayList<>();
        List<LivingEntity> made = new ArrayList<>();
        int squad = 7000;
        for (int side : new int[] {f, (f + 1) % 9}) for (int n = 0; n < DowData.faction(side).roles().size(); n++) {
            DowData.Role r = DowData.faction(side).role(n);
            if (side != f && foes.size() > 6) break;
            Unit u = new Unit("lab" + side + r.row().id());
            List<Census.Rec> l = new ArrayList<>();
            squad++;
            for (int i = 0; i < 3; i++) {
                WarriorEntity x = gg.dowcraft.DowCraft.WARRIOR.create(w);
                BlockPos b = DowWorld.surface(w, at.getX() + squad % 9 * 3, at.getZ() + (side == f ? 0 : 14) + squad / 9 % 5);
                x.refreshPositionAndAngles(b.getX(), b.getY(), b.getZ(), 0, 0);
                x.setup(side, side, n, null);
                x.setSquad(squad);
                w.spawnEntity(x);
                made.add(x);
                Census.Rec c = Census.get(x.getUuid());
                if (c == null) { c = new Census.Rec(); c.id = x.getUuid(); c.live = x; c.kind = Census.Kind.WARRIOR; c.faction = side; c.squad = squad; }
                c.sbp = Blueprints.squadOf(r.row().ebps());
                l.add(c);
            }
            u.men = l;
            u.look(0);
            (side == f ? mine : foes).add(u);
        }
        m.w = w;
        for (Unit u : mine) if (u.head() instanceof MobEntity x) x.setTarget(foes.get(0).head());
        double most = 0;
        for (int k = 0; k < 6; k++) {
            m.now = w.getTime() + k * 100;
            m.mine = table(m, mine); m.foes = table(m, foes);
            for (Unit u : mine) { if (k == 2) u.hurt = m.now; long a = System.nanoTime(); m.step(u); most = Math.max(most, (System.nanoTime() - a) / 1e6); }
        }
        made.forEach(LivingEntity::discard);
        return Blueprints.race(f) + ": load " + Math.round(load) + " ms, " + mine.size() + " units, " + steps + " steps, slowest " + Math.round(most) + " ms, casts " + casts + ", joins " + joins + ", moves " + moves + ", errors " + errors;
    }

    private static LuaTable table(Mind m, Collection<Unit> l) { LuaTable t = new LuaTable(); int i = 1; for (Unit u : l) if (!u.live.isEmpty()) t.set(i++, m.wrap(u)); return t; }

    private static Mind mind(int f) {
        Mind m = minds.get(f);
        if (m != null) return m;
        Future<Mind> c = coming.get(f);
        if (c == null) { String race = Blueprints.race(f); coming.put(f, loader.submit(() -> new Mind(f, race))); return null; }
        if (!c.isDone()) return null;
        try { m = c.get(); minds.put(f, m); Apocalypse.LOG.info("UA tactics of {} are in use", Blueprints.race(f)); return m; } catch (Exception e) { tell("race " + f + ": " + e); minds.remove(f); return null; }
    }
}
