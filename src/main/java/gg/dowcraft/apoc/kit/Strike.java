package gg.dowcraft.apoc.kit;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.apoc.world.Teams;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Deep strike, from UA's own files. A building with a deep_strike_ext throws squads onto the field; its max_distance says how far, 0 is the whole map.
 * Who may go is what UA writes under the unit: (Deepstrike), or the crew of a building made for it, like the Orbital Relay. A race without it has none.
 */
public final class Strike {
    /** A building that sends squads. */
    public record Gate(String ebp, String race, String name, double far, double delay, double again, String way, double harm, List<String> crew, String out, String in, String words) {
        boolean special() { return !way.matches("deep_strike.*|summon"); }
    }

    private static final class Drop { ServerWorld w; BlockPos at; List<Entity> who; int left, side; Gate g; }

    private static final Map<String, Gate> gates = new ConcurrentHashMap<>();
    private static final Gate NONE = new Gate("", "", "", 0, 0, 0, "", 0, List.of(), "", "", "");
    private static final Map<UUID, Long> ready = new HashMap<>();
    private static final List<Drop> drops = new ArrayList<>();

    private Strike() {}

    public static void clear() { ready.clear(); drops.clear(); }

    /** The gate this building is, or null. */
    public static Gate gate(String ebps) {
        Gate g = gates.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.read(k);
            if (b == null) return NONE;
            Rgd r = Rgd.parse(b);
            if (!(r.get("deep_strike_ext") instanceof Map<?, ?>)) return NONE;
            String race = Sheets.PARTS.stream().filter(x -> x.ebps().equals(k)).map(Sheets.PartRow::faction).findFirst().orElse("");
            String way = null;
            if (((Map<?, ?>) r.get("deep_strike_ext")).get(0x874aeaa8) instanceof String s) way = s.toLowerCase();
            Object again = ((Map<?, ?>) r.get("deep_strike_ext")).get(0x7e75f750);
            List<String> crew = new ArrayList<>();
            for (String s : UaUnits.crew(k)) crew.add(Blueprints.base(s));
            return new Gate(Blueprints.base(k), race, UaUnits.nameOf(k), r.num(0, "deep_strike_ext", "max_distance"), r.num(0, "deep_strike_ext", "delay"), again instanceof Number n ? n.doubleValue() : 5,
                way == null ? "deep_strike" : way, r.num(0, "deep_strike_ext", "area_effect", "weapon_damage", "armour_damage", "max_damage"), crew, text(r, 0x627e49ad), text(r, 0xd3e92c50), String.join(" ", UaUnits.help(k)).toLowerCase());
        });
        return g == NONE ? null : g;
    }

    private static String text(Rgd r, int key) { return ((Map<?, ?>) r.get("deep_strike_ext")).get(key) instanceof String s ? s : ""; }

    /** Does UA say this unit drops in? */
    private static boolean says(String ebps) { return UaUnits.help(ebps).stream().anyMatch(s -> s.matches("(?is).*deep.?strik.*") && !s.matches("(?is).*cannot deep.?strik.*")); }

    private static final Map<String, Boolean> may = new ConcurrentHashMap<>();

    public static boolean can(Gate g, String ebps) { return g != null && may.computeIfAbsent(g.race + g.ebp + ">" + ebps, k -> ask(g, ebps)); }

    private static boolean ask(Gate g, String ebps) {
        String own = Blueprints.base(ebps);
        boolean mine = g.crew.contains(own) || Blueprints.squadsOf(own).stream().anyMatch(s -> g.crew.contains(Blueprints.base(s)));
        // gates for a whole race, in UA's words: "Can deepstrike drones and infantry", "all lesser and greater daemons"
        if (g.words.contains("infantry into") && Sheets.ROLES.stream().anyMatch(r -> r.faction().equals(g.race) && r.ebps().equals(ebps))) return true;
        if (g.race.equals("tyranids") && own.contains("ripper")) return true;
        if (says(ebps) && (mine || g.crew.isEmpty() || g.words.contains("all lesser"))) return true;
        return mine && !g.race.equals("tyranids") && (g.special() || g.way.contains("daemons_race") || g.words.contains("orbital relay") || g.words.contains("deepstrike multiple") || g.words.contains("all lesser"));
    }

    /** Buildings of this side that can send this unit. */
    private static List<Census.Rec> posts(int side, String ebps) {
        List<Census.Rec> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.built && r.faction == side && !r.hell) { Sheets.PartRow row = part(r.ebp, side); if (row != null && can(gate(row.ebps()), ebps)) l.add(r); }
        return l;
    }

    private static Sheets.PartRow part(String ebp, int side) { for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(Sheets.FACTIONS.get(side % 12).id()) && Blueprints.base(r.ebps()).equals(Blueprints.base(ebp))) return r; return null; }

    /** How far, in blocks: UA's distance times the rule. 0 is everywhere a global power reaches. */
    public static double far(Gate g) { return g.far >= 1000 ? 0 : g.far * Match.settings().get(WorldOption.STRIKE_REACH); }

    // ---- players

    public static String order(ServerPlayerEntity p, List<List<Census.Rec>> squads, BlockPos at) {
        ServerWorld w = p.getServer().getOverworld();
        int side = DowWorld.playerFaction(p), sent = 0;
        String why = "";
        long now = w.getTime();
        for (var q : squads) {
            Census.Rec lead = q.get(0);
            String ebps = ebps(lead);
            if (ebps == null) { why = "They are too far away."; continue; }
            List<Census.Rec> all = posts(side, ebps);
            if (all.isEmpty()) { why = hint(side, ebps); continue; }
            List<Census.Rec> near = all.stream().filter(r -> Math.hypot(r.x - lead.x, r.z - lead.z) < 45).toList();
            if (near.isEmpty()) { why = "They have to stand by a " + gate(part(all.get(0).ebp, side).ebps()).name() + " first (45 blocks)."; continue; }
            for (Census.Rec r : near) {
                Gate g = gate(part(r.ebp, side).ebps());
                long wait = ready.getOrDefault(r.id, 0L) - now;
                double far = far(g);
                if (wait > 0) { why = g.name() + " is ready again in " + wait / 20 + " seconds."; continue; }
                if (far > 0 && Math.hypot(at.getX() - r.x, at.getZ() - r.z) > far) { why = "Too far: a " + g.name() + " reaches " + (int) far + " blocks."; continue; }
                String no = far > 0 ? null : Mapped.refuse(p, at);
                if (no != null) { why = no; continue; }
                List<Entity> who = new ArrayList<>();
                for (Census.Rec x : q) if (x.live != null) who.add(x.live);
                if (who.isEmpty()) { why = "They are too far away."; break; }
                double t = Math.random() * Math.PI * 2;
                go(w, g, who, sent == 0 ? at : at.add((int) (Math.cos(t) * 9), 0, (int) (Math.sin(t) * 9)), side);
                ready.put(r.id, now + again(g));
                sent++;
                why = "";
                break;
            }
        }
        return sent == 0 ? why : sent + (sent == 1 ? " squad is" : " squads are") + " on the way." + (why.isEmpty() ? "" : " " + why);
    }

    private static long again(Gate g) { return (long) (20 * Math.max(15, g.again)); }

    private static String hint(int side, String ebps) {
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(Sheets.FACTIONS.get(side % 12).id()) && can(gate(r.ebps()), ebps)) return "They need a " + gate(r.ebps()).name() + ".";
        return "These troops can't deep strike.";
    }

    private static String ebps(Census.Rec r) { return r.live instanceof WarriorEntity m && m.baseRole() != null ? m.baseRole().row().ebps() : r.live instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : null; }

    /** For the army panel: can any building of yours send this squad? */
    public static boolean offers(int side, Census.Rec r) { String e = ebps(r); return e != null && !posts(side, e).isEmpty(); }

    // ---- computer armies

    /** A gate among these buildings that can send this unit, or null. */
    public static Gate army(int side, java.util.Set<String> built, String ebps) {
        for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(Sheets.FACTIONS.get(side % 12).id()) && (r.kind().equals("hq") || built.contains(r.id()) || built.contains(Blueprints.base(r.ebps()))) && can(gate(r.ebps()), ebps)) return gate(r.ebps());
        return null;
    }

    /** Lists what the files say, for the log. */
    public static List<String> report() {
        List<String> l = new ArrayList<>();
        for (Sheets.PartRow r : Sheets.PARTS) {
            Gate g = gate(r.ebps());
            if (g == null) continue;
            List<String> who = new ArrayList<>();
            for (Sheets.RoleRow x : Sheets.ROLES) if (x.faction().equals(r.faction()) && can(g, x.ebps())) who.add(x.id().substring(x.id().indexOf('.') + 1));
            for (Sheets.VehicleRow x : Sheets.VEHICLES) if (x.faction().equals(r.faction()) && can(g, x.ebps())) who.add(x.id().substring(x.id().indexOf('.') + 1));
            l.add(r.id() + " (" + g.name() + ") " + g.way() + " far " + g.far() + " delay " + g.delay() + ": " + who);
        }
        return l;
    }

    // ---- the way down

    private static void go(ServerWorld w, Gate g, List<Entity> who, BlockPos at, int side) {
        w.getChunk(at);
        Mapped.wake(w, at, 3);
        for (Entity e : who) leave(w, g, e);
        Drop d = new Drop();
        d.w = w; d.g = g; d.who = who; d.side = side;
        d.at = DowWorld.surface(w, at.getX(), at.getZ());
        d.left = (int) (20 * Math.max(2, Math.min(12, g.delay)));
        drops.add(d);
    }

    private static boolean pod(Gate g) { return g.way.contains("pod") || g.way.contains("spore"); }
    private static boolean plane(Gate g) { return g.way.matches(".*(valkyrie|thunderhawk|orca|transporter|bomma|vulture).*"); }

    private static ParticleEffect dust(Gate g) {
        return switch (g.race) { case "chaos", "daemons" -> ParticleTypes.SOUL_FIRE_FLAME; case "necrons" -> ParticleTypes.HAPPY_VILLAGER; case "eldar" -> ParticleTypes.END_ROD; case "sisters" -> ParticleTypes.TOTEM_OF_UNDYING; case "tyranids" -> ParticleTypes.SPORE_BLOSSOM_AIR; default -> ParticleTypes.ELECTRIC_SPARK; };
    }

    private static void leave(ServerWorld w, Gate g, Entity e) {
        w.spawnParticles(pod(g) || plane(g) ? ParticleTypes.CLOUD : dust(g), e.getX(), e.getY() + 1, e.getZ(), 24, 0.5, 0.9, 0.5, 0.02);
        w.playSound(null, e.getBlockPos(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.NEUTRAL, 0.7f, 1.3f);
        // out of the world until they land: held high above the target would load land twice
        e.setInvisible(true);
        if (e instanceof LivingEntity l) l.setInvulnerable(true);
        if (e instanceof net.minecraft.entity.mob.MobEntity m) { m.setAiDisabled(true); m.setTarget(null); }
    }

    public static void tick(MinecraftServer s) {
        for (Drop d : new ArrayList<>(drops)) {
            d.left--;
            double x = d.at.getX() + 0.5, y = d.at.getY(), z = d.at.getZ() + 0.5;
            if (d.left % 8 == 0 && d.left > 0) d.w.spawnParticles(ParticleTypes.DUST_PLUME, x, y + 0.2, z, 6, 1.6, 0.1, 1.6, 0.02);
            if (pod(d.g) && d.left <= 24 && d.left > 0) { double h = d.left * 2.2; d.w.spawnParticles(ParticleTypes.FLAME, x, y + h, z, 14, 0.5, 1.4, 0.5, 0.01); d.w.spawnParticles(ParticleTypes.LARGE_SMOKE, x, y + h + 3, z, 10, 0.4, 2, 0.4, 0.01); }
            if (plane(d.g) && d.left <= 40 && d.left > 0) { double h = 9 + d.left * 0.5; d.w.spawnParticles(ParticleTypes.CLOUD, x, y + h, z, 12, 2.5, 0.4, 2.5, 0.02); }
            if (!pod(d.g) && !plane(d.g) && d.left <= 40 && d.left > 0) for (int i = 0; i < 6; i++) { double t = (d.left + i * 7) * 0.35, r = 2.4 * d.left / 40.0 + 0.4; d.w.spawnParticles(dust(d.g), x + Math.cos(t) * r, y + 0.3 + (40 - d.left) * 0.06, z + Math.sin(t) * r, 1, 0, 0.1, 0, 0.01); }
            if (d.left == 38 && (pod(d.g) || plane(d.g))) d.w.playSound(null, d.at, SoundEvents.ITEM_ELYTRA_FLYING, SoundCategory.NEUTRAL, 3, 0.6f);
            if (d.left <= 0) { drops.remove(d); land(d); }
        }
    }

    private static void land(Drop d) {
        ServerWorld w = d.w;
        boolean hard = pod(d.g);
        // UA's own landing, with its sound; Minecraft's only when it has none
        boolean ua = ApocNet.show(w, d.g.in, Vec3d.ofBottomCenter(d.at), null, 1);
        if (!ua) w.playSound(null, d.at, hard ? SoundEvents.ENTITY_GENERIC_EXPLODE.value() : SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE, SoundCategory.NEUTRAL, 3, hard ? 0.7f : 0.8f);
        if (!ua || hard) w.spawnParticles(hard ? ParticleTypes.EXPLOSION : dust(d.g), d.at.getX() + 0.5, d.at.getY() + 1, d.at.getZ() + 0.5, hard ? 6 : 60, 1.8, 1, 1.8, 0.05);
        // who stands under a pod gets hurt, as UA has it
        if (d.g.harm > 0) for (LivingEntity x : w.getEntitiesByClass(LivingEntity.class, new Box(d.at).expand(3.5, 3, 3.5), LivingEntity::isAlive)) { int f = Siege.side(x); if (f != d.side && !(f >= 0 && Teams.allied(f, d.side)) && !d.who.contains(x)) x.damage(w.getDamageSources().generic(), (float) Math.min(40, d.g.harm / 8)); }
        int i = 0;
        for (Entity e : d.who) {
            if (e.isRemoved()) continue;
            int r = 1 + i / 8;
            double t = i * Math.PI / 4 + r * 0.4;
            BlockPos p = e instanceof VehicleEntity ? d.at : DowWorld.surface(w, d.at.getX() + (int) Math.round(Math.cos(t) * r * 2), d.at.getZ() + (int) Math.round(Math.sin(t) * r * 2));
            if (Math.abs(p.getY() - d.at.getY()) > 5) p = d.at;
            e.teleport(w, p.getX() + 0.5, p.getY() + 0.1, p.getZ() + 0.5, java.util.Set.of(), e.getYaw(), 0);
            e.setInvisible(false);
            e.setInvulnerable(false);
            e.fallDistance = 0;
            if (i < 12) ApocNet.show(w, d.g.out, e.getPos(), e, 1);
            if (e instanceof net.minecraft.entity.mob.MobEntity m) m.setAiDisabled(false);
            Mapped.halt(e.getUuid());
            if (e instanceof WarriorEntity m) { m.clearFollow(); m.order(p, null); m.setHome(p); if (i == 0) gg.dowcraft.apoc.world.Speech.shout(m, "deepstrike"); } else if (e instanceof VehicleEntity v) { v.clearFollow(); v.order(p, null); }
            i++;
        }
    }

    /** What people near the spot see when a computer army drops in. */
    public static void herald(ServerWorld w, Gate g, BlockPos at, int ticks) {
        Drop d = new Drop();
        d.w = w; d.g = g; d.who = List.of(); d.at = DowWorld.surface(w, at.getX(), at.getZ()); d.left = ticks; d.side = -1;
        drops.add(d);
    }

}
