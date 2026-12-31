package gg.dowcraft.apoc.script;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** The match as Dawn of War's scripts see it: players, squads, buildings and points, on top of the Minecraft world. */
public final class Arena {
    /** Blocks for one Dawn of War metre. */
    public static final double SCALE = 0.8;
    /** Dawn of War resources for one of the mod's. */
    public static final double RES = 1;

    public static final class Side {
        public int index, faction, army, team;
        public boolean human, alive = true;
        public String name = "", race = "";
        public BlockPos start = BlockPos.ORIGIN;
        public final Set<UUID> players = new LinkedHashSet<>();
        public final Map<Integer, Double> res = new HashMap<>();
        public final Set<String> research = new HashSet<>();
        public int killed, lost, razed, fell;
        public boolean cpu = true;
        private String hq;

        String ebpHq() {
            if (hq == null) {
                String f = Sheets.FACTIONS.get(faction).id();
                for (Sheets.PartRow p : Sheets.PARTS) if (p.faction().equals(f) && p.kind().equals("hq")) { hq = Blueprints.base(p.ebps()); break; }
            }
            return hq;
        }
    }

    public static final class Squad {
        public int id, want = 1;
        public Side side;
        public String sbp = "";
        public final Set<UUID> ids = new LinkedHashSet<>();
        public boolean spawned, made, away, vehicle, invulnerable, gone, ghost;
        public double part = 1;
        public double x, y, z;
        public BlockPos goal;
        public long hitAt = -1000;
        public int hitBy = -1;
        String key;

        public List<Census.Rec> members() {
            List<Census.Rec> l = new ArrayList<>(ids.size());
            for (UUID u : ids) {
                Census.Rec r = Census.get(u);
                if (r != null) l.add(r);
            }
            return l;
        }

        public boolean dead() {
            if (gone) return true;
            if (!spawned || away || ghost) return false;
            for (UUID u : ids) if (Census.get(u) != null) return false;
            return true;
        }
    }

    /** A building, a point, or an enemy Headquarters that isn't loaded. */
    public static final class Ent {
        public int id;
        public UUID uuid;
        public int point = -1, base = -1;
        public String ebp = "";
        public Side side;
        public double x, y, z;
        public boolean gone, planned;
        public float progress = 1;
    }

    public static final class Group {
        public final String name;
        public final boolean squads;
        public final LinkedHashSet<Object> items = new LinkedHashSet<>();

        Group(String name, boolean squads) {
            this.name = name;
            this.squads = squads;
        }
    }

    public final MinecraftServer server;
    public final ServerWorld world;
    public final DowState dow;
    public final List<Side> sides = new ArrayList<>();
    public final Map<String, Group> sgroups = new LinkedHashMap<>(), egroups = new LinkedHashMap<>();
    private final Map<String, Squad> byKey = new LinkedHashMap<>();
    private final Map<UUID, Squad> byMember = new HashMap<>();
    private final Map<Integer, Squad> byId = new HashMap<>();
    private final Map<UUID, Ent> ents = new LinkedHashMap<>();
    private final Map<Integer, Ent> points = new HashMap<>(), hqs = new HashMap<>();
    private int nextId = 1000;
    public BlockPos origin = BlockPos.ORIGIN;

    public Arena(MinecraftServer server) {
        this.server = server;
        this.world = server.getOverworld();
        this.dow = DowWorld.state(server);
    }

    // ---- set-up

    /** saved = the armies of a match that goes on; beaten ones keep their place so the scripts' numbers stay right. */
    public void build(MatchSettings settings, com.google.gson.JsonObject saved) {
        Map<Integer, Side> f = new LinkedHashMap<>();
        dow.choices.forEach((id, c) -> {
            Side s = f.computeIfAbsent(c.faction, k -> new Side());
            s.faction = c.faction;
            s.army = c.army;
            s.human = true;
            s.cpu = false;
            s.players.add(id);
            if (c.hq != null) s.start = c.hq;
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
            if (p != null) {
                s.name = s.name.isEmpty() ? p.getNameForScoreboard() : s.name;
                if (c.hq == null && s.start.equals(BlockPos.ORIGIN)) s.start = p.getBlockPos();
            }
        });
        for (DowState.Base b : dow.bases) {
            if (b.defeated || f.size() >= 8 && !f.containsKey(b.faction)) continue;
            Side s = f.computeIfAbsent(b.faction, k -> new Side());
            if (s.human || !s.name.isEmpty()) continue;
            s.faction = b.faction;
            s.army = b.army;
            s.start = b.pos;
            DowData.Faction d = DowData.faction(b.faction);
            s.name = d == null ? "army" : d.name();
        }
        Map<Side, Integer> place = new HashMap<>();
        if (saved != null) for (var e : saved.entrySet()) {
            if (!e.getValue().isJsonObject() || !e.getValue().getAsJsonObject().has("index")) continue;
            var o = e.getValue().getAsJsonObject();
            int id = Integer.parseInt(e.getKey());
            Side s = f.computeIfAbsent(id, k -> {
                Side n = new Side();
                n.faction = k;
                n.army = o.get("army").getAsInt();
                n.start = BlockPos.fromLong(o.get("start").getAsLong());
                DowData.Faction d = DowData.faction(k);
                n.name = d == null ? "army" : d.name();
                return n;
            });
            place.put(s, o.get("index").getAsInt());
        }
        List<Side> order = new ArrayList<>(f.values());
        order.sort((a, b) -> a.human != b.human ? (a.human ? -1 : 1) : 0);
        if (!place.isEmpty()) order.sort(java.util.Comparator.comparingInt(x -> place.getOrDefault(x, 100)));
        boolean united = settings.get(WorldOption.UNITED) == 1 || Match.survivalRule(settings);
        int team = 0;
        for (Side s : order) {
            s.index = sides.size();
            s.race = Blueprints.race(s.faction);
            if (!s.human) s.name = "Computer " + s.name + " " + (s.index + 1);
            else if (s.name.isEmpty()) s.name = "Player";
            s.team = s.human ? (united ? 0 : team++) : united ? 1 : team++;
            sides.add(s);
        }
        if (!sides.isEmpty()) origin = sides.get(0).start;
        refresh();
    }

    public Side side(int faction) {
        for (Side s : sides) if (s.faction == faction) return s;
        return null;
    }

    // ---- keeping up with the world

    public void refresh() {
        for (Census.Rec r : Census.all()) {
            Side s = side(r.faction);
            if (s == null) continue;
            if (r.kind == Census.Kind.BUILDING) {
                Ent e = ents.computeIfAbsent(r.id, k -> {
                    Ent n = new Ent();
                    n.id = nextId++;
                    n.uuid = k;
                    return n;
                });
                e.ebp = r.ebp;
                e.side = s;
                e.x = r.x;
                e.y = r.y;
                e.z = r.z;
                e.progress = r.live instanceof StructureEntity b ? b.progress() : r.built ? 1 : 0.5f;
                continue;
            }
            Squad known = byMember.get(r.id);
            if (known == null) {
                String key = r.squad > 0 && r.kind == Census.Kind.WARRIOR ? "s" + r.faction + ":" + r.owner + ":" + r.squad : "u" + r.id;
                known = byKey.computeIfAbsent(key, k -> {
                    Squad q = new Squad();
                    q.id = nextId++;
                    q.key = k;
                    byId.put(q.id, q);
                    return q;
                });
                known.ids.add(r.id);
                byMember.put(r.id, known);
                known.side = s;
                known.spawned = true;
                known.vehicle = r.kind == Census.Kind.VEHICLE;
                known.sbp = r.sbp.isEmpty() ? Blueprints.squadOf(r.ebp) : r.sbp;
            }
        }
        ents.values().removeIf(e -> {
            if (Census.get(e.uuid) == null) e.gone = true;
            return e.gone;
        });
        for (var it = byKey.values().iterator(); it.hasNext(); ) {
            Squad q = it.next();
            if (q.dead()) {
                q.gone = true;
                q.ids.forEach(byMember::remove);
                byId.remove(q.id);
                it.remove();
                continue;
            }
            List<Census.Rec> m = q.members();
            if (!m.isEmpty()) {
                double x = 0, y = 0, z = 0;
                for (Census.Rec r : m) { x += r.x; y += r.y; z += r.z; }
                q.x = x / m.size();
                q.y = y / m.size();
                q.z = z / m.size();
            }
        }
        for (int i = 0; i < dow.points.size(); i++) {
            DowState.Point p = dow.points.get(i);
            int n = i;
            Ent e = points.computeIfAbsent(i, k -> {
                Ent t = new Ent();
                t.id = nextId++;
                t.point = n;
                return t;
            });
            e.ebp = switch (p.type) { case 1 -> "strategic_objective_struct"; case 2 -> "relic_struct"; case 3 -> "slag_deposit"; default -> "strategic_point_flag"; };
            e.x = p.pos.getX() + 0.5;
            e.y = p.pos.getY();
            e.z = p.pos.getZ() + 0.5;
            e.side = p.owner < 0 ? null : side(p.owner);
        }
        for (int i = 0; i < dow.bases.size(); i++) {
            DowState.Base b = dow.bases.get(i);
            Ent have = hqs.get(i);
            Side s = side(b.faction);
            boolean real = s == null || b.defeated;
            if (!real) for (Ent e : ents.values()) if (e.side == s && e.ebp.contains("hq") && Math.abs(e.x - b.pos.getX()) < 24 && Math.abs(e.z - b.pos.getZ()) < 24) { real = true; break; }
            if (!real && s.ebpHq() == null) real = true;
            if (real) {
                if (have != null) { have.gone = true; hqs.remove(i); }
            } else if (have == null) {
                Ent t = new Ent();
                t.id = nextId++;
                t.base = i;
                t.ebp = s.ebpHq();
                t.side = s;
                t.x = b.pos.getX();
                t.y = b.pos.getY();
                t.z = b.pos.getZ();
                hqs.put(i, t);
            }
        }
    }

    public List<Squad> squads(Side s) {
        List<Squad> l = new ArrayList<>();
        for (Squad q : byKey.values()) if (q.side == s && !q.gone && q.spawned) l.add(q);
        return l;
    }

    public List<Ent> entities(Side s) {
        List<Ent> l = new ArrayList<>();
        for (Ent e : ents.values()) if (e.side == s) l.add(e);
        for (Ent e : hqs.values()) if (e.side == s) l.add(e);
        for (Ent e : points.values()) if (e.side == s) l.add(e);
        return l;
    }

    public List<Ent> points() {
        List<Ent> l = new ArrayList<>();
        for (int i = 0; i < dow.points.size(); i++) if (points.containsKey(i)) l.add(points.get(i));
        return l;
    }

    public Squad squad(int id) {
        return byId.get(id);
    }

    public Squad squadOf(LivingEntity e) {
        return byMember.get(e.getUuid());
    }

    // ---- making and ordering troops

    public Squad create(Side s, String sbp, double x, double y, double z, int count) {
        Squad q = new Squad();
        q.id = nextId++;
        q.side = s;
        q.sbp = Blueprints.base(sbp);
        q.want = Math.max(1, Math.min(20, count));
        q.made = true;
        q.x = x;
        q.y = y;
        q.z = z;
        q.key = "m" + q.id;
        byId.put(q.id, q);
        byKey.put(q.key, q);
        return q;
    }

    /** Puts a made squad in the world. Troops far from every player march as a number until someone could see them. */
    public void spawn(Squad q, double x, double z) {
        q.x = x;
        q.z = z;
        q.spawned = true;
        q.away = true;
        arrive(q);
    }

    /** While a saved match picks up again, its rules may make their first troops a second time. Those are only pretended. */
    public void ghost(Squad q) {
        q.spawned = q.ghost = true;
    }

    public void dropGhosts() {
        for (Squad q : new ArrayList<>(byKey.values())) if (q.ghost) { q.gone = true; byKey.remove(q.key); byId.remove(q.id); }
    }

    /** Troops still on the march, for the save file. */
    public JsonArray writeAway() {
        JsonArray l = new JsonArray();
        for (Squad q : byKey.values()) {
            if (!q.away || q.gone || q.side == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("f", q.side.faction);
            o.addProperty("s", q.sbp);
            o.addProperty("n", q.want);
            o.addProperty("x", q.x);
            o.addProperty("z", q.z);
            o.addProperty("p", q.part);
            if (q.goal != null) o.addProperty("g", q.goal.asLong());
            l.add(o);
        }
        return l;
    }

    public void readAway(JsonArray l) {
        for (JsonElement e : l) {
            JsonObject o = e.getAsJsonObject();
            Side s = side(o.get("f").getAsInt());
            if (s == null) continue;
            Squad q = create(s, o.get("s").getAsString(), o.get("x").getAsDouble(), 0, o.get("z").getAsDouble(), o.get("n").getAsInt());
            q.part = o.get("p").getAsDouble();
            if (o.has("g")) q.goal = BlockPos.fromLong(o.get("g").getAsLong());
            q.spawned = q.away = true;
        }
    }

    public ServerPlayerEntity near(double x, double z, double range) {
        ServerPlayerEntity best = null;
        double d = range * range;
        for (ServerPlayerEntity p : world.getPlayers()) {
            double a = p.getX() - x, b = p.getZ() - z, n = a * a + b * b;
            if (n < d) { d = n; best = p; }
        }
        return best;
    }

    private boolean arrive(Squad q) {
        if (!q.away || near(q.x, q.z, 80) == null || !world.isChunkLoaded(BlockPos.ofFloored(q.x, 64, q.z))) return false;
        Blueprints.Unit u = Blueprints.unit(q.sbp, q.side.faction);
        if (u == null) { q.gone = true; return false; }
        q.vehicle = u.vehicle() != null;
        UUID owner = q.side.human && !q.side.players.isEmpty() ? q.side.players.iterator().next() : null;
        int number = 0;
        DowState.Choice choice = owner == null ? null : dow.choices.get(owner);
        if (choice != null && !q.vehicle) number = ++choice.nextSquad;
        BlockPos home = q.side.start;
        int n = q.vehicle ? Math.max(1, Math.min(q.want, 2)) : q.want;
        for (int i = 0; i < n; i++) {
            BlockPos p = DowWorld.surface(world, (int) Math.floor(q.x) + (i % 4) * 2 - 3, (int) Math.floor(q.z) + (i / 4) * 2 - 1);
            LivingEntity e;
            if (q.vehicle) {
                VehicleEntity v = DowCraft.VEHICLE.create(world);
                if (v == null) break;
                v.refreshPositionAndAngles(p.getX() + 0.5 + i * 4, p.getY(), p.getZ() + 0.5, 0, 0);
                v.setup(u.vehicle().index(), q.side.army, VehicleEntity.AUTO, owner);
                e = v;
            } else {
                WarriorEntity w = DowCraft.WARRIOR.create(world);
                if (w == null) break;
                w.refreshPositionAndAngles(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0, 0);
                w.setup(q.side.faction, q.side.army, DowData.localSlot(u.role()), owner);
                if (number > 0) w.setSquad(number);
                w.setHome(q.goal != null ? q.goal : home);
                e = w;
            }
            e.addCommandTag("dowcraft_apocalypse");
            q.ids.add(e.getUuid());
            byMember.put(e.getUuid(), q);
            world.spawnEntity(e);
            Census.Rec r = Census.get(e.getUuid());
            if (r != null) r.sbp = q.sbp;
            if (q.part < 1) e.setHealth((float) Math.max(1, e.getMaxHealth() * q.part));
        }
        q.away = false;
        if (q.goal != null) order(q, q.goal);
        return true;
    }

    /** Moves the troops nobody can see. Called once a second. */
    public void march() {
        for (Squad q : new ArrayList<>(byKey.values())) {
            if (!q.away || q.gone) continue;
            if (q.goal != null) {
                double dx = q.goal.getX() - q.x, dz = q.goal.getZ() - q.z, d = Math.sqrt(dx * dx + dz * dz);
                double step = Math.min(d, q.vehicle ? 7 : 4.5);
                if (d > 1) { q.x += dx / d * step; q.z += dz / d * step; }
            }
            arrive(q);
        }
    }

    public void order(Squad q, BlockPos to) {
        q.goal = to;
        for (Census.Rec r : q.members()) {
            if (r.live instanceof WarriorEntity w) {
                if (w.owner() == null) {
                    w.setHome(to);
                    w.setObjective(to);
                } else w.order(to, null);
            } else if (r.live instanceof VehicleEntity v) v.order(to, null);
        }
    }

    public void stop(Squad q) {
        q.goal = null;
        for (Census.Rec r : q.members()) {
            if (r.live instanceof WarriorEntity w) {
                w.setObjective(null);
                if (w.owner() != null) w.order(w.getBlockPos(), null);
            } else if (r.live instanceof VehicleEntity v) v.order(v.getBlockPos(), null);
        }
    }

    public void destroy(Squad q) {
        for (Census.Rec r : q.members()) if (r.live != null) r.live.discard();
        q.gone = true;
        byKey.remove(q.key);
        byId.remove(q.id);
        q.ids.forEach(byMember::remove);
    }

    public Ent createBuilding(Side s, String ebp, double x, double z, float done) {
        Sheets.PartRow row = Blueprints.building(ebp, s.faction);
        if (row == null || near(x, z, 160) == null || !world.isChunkLoaded(BlockPos.ofFloored(x, 64, z))) return null;
        BlockPos p = DowWorld.surface(world, (int) Math.floor(x), (int) Math.floor(z));
        UUID owner = s.human && !s.players.isEmpty() ? s.players.iterator().next() : null;
        int base = -1;
        if (!s.human) for (int i = 0; i < dow.bases.size(); i++) if (dow.bases.get(i).faction == s.faction && !dow.bases.get(i).defeated) { base = i; break; }
        StructureEntity e = DowWorld.spawnStructure(world, s.faction, s.army, row.id(), p, 0, done, owner, base);
        if (e == null) return null;
        refresh();
        return ents.get(e.getUuid());
    }

    public Group group(boolean squads, String name, boolean make) {
        Map<String, Group> m = squads ? sgroups : egroups;
        Group g = m.get(name);
        if (g == null && make) m.put(name, g = new Group(name, squads));
        return g;
    }

    public static boolean gone(Object o) {
        return o instanceof Squad q ? q.gone || q.dead() : ((Ent) o).gone;
    }

    public void clean(Group g) {
        g.items.removeIf(Arena::gone);
    }

    // ---- numbers between the two worlds

    public double lx(double wx) { return (wx - origin.getX()) / SCALE; }
    public double lz(double wz) { return (wz - origin.getZ()) / SCALE; }
    public double wx(double lx) { return lx * SCALE + origin.getX(); }
    public double wz(double lz) { return lz * SCALE + origin.getZ(); }

    public BlockPos block(double lx, double lz) {
        int x = (int) Math.floor(wx(lx)), z = (int) Math.floor(wz(lz));
        int y = world.isChunkLoaded(x >> 4, z >> 4) ? DowWorld.surface(world, x, z).getY() : 70;
        return new BlockPos(x, y, z);
    }

    // ---- resources

    public double resource(Side s, int type) {
        if (s.human && type < 2) {
            double n = 0;
            for (UUID u : s.players) {
                DowState.Choice c = dow.choices.get(u);
                if (c != null) n = Math.max(n, type == 0 ? c.bankReq : c.bankPow);
            }
            return n * RES;
        }
        return s.res.getOrDefault(type, 0.0);
    }

    public void setResource(Side s, int type, double v) {
        double n = Math.max(0, v);
        if (s.human && type < 2) {
            for (UUID u : s.players) {
                DowState.Choice c = dow.choices.get(u);
                if (c == null) continue;
                int whole = (int) Math.round(Math.min(n, 40_000_000) / RES);
                if (type == 0) c.bankReq = whole; else c.bankPow = whole;
            }
            dow.markDirty();
            return;
        }
        double before = s.res.getOrDefault(type, 0.0);
        s.res.put(type, n);
        // the computer spends what it gets: more resources, more buildings, sooner
        if (!s.human && type < 2 && n > before) Match.enemyRich(s.faction, n - before);
    }
}
