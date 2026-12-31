package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Listening posts the way UA has them: each one is upgraded by itself, for more Requisition from its point, more health and a gun. */
public final class Outposts {
    private static final Identifier HEALTH = Identifier.of("dowcraft_apocalypse", "post_health");
    private static final Map<UUID, Set<String>> has = new HashMap<>();
    private static final List<Job> jobs = new ArrayList<>();
    private static final Map<String, String[]> guns = new ConcurrentHashMap<>();

    private static final class Job { UUID post, player; String item; double left, whole; }

    /** A building that shows it has fired. */
    public interface Shooter { void apoc$shot(); }

    private Outposts() {}

    public static void clear() { has.clear(); jobs.clear(); }

    private static boolean kind(Sheets.PartRow r) { return r != null && (r.kind().equals("listening_post") || r.kind().equals("turret")); }

    /** Add-ons that belong to one listening post or one turret alone. */
    public static boolean is(Tech.Item i) {
        if (!i.addon() || i.at().isEmpty()) return false;
        for (String a : i.at()) { Sheets.PartRow r = gg.dowcraft.DowData.partRow(a); if (!kind(r)) return false; }
        return true;
    }

    private static List<Tech.Item> items(StructureEntity s) {
        List<Tech.Item> l = new ArrayList<>();
        for (Tech.Item i : Tech.every(Sheets.FACTIONS.get(s.faction()).id())) if (is(i) && i.at().contains(s.row().id())) l.add(i);
        l.sort(Comparator.comparingInt((Tech.Item i) -> i.needs().stream().anyMatch(n -> n.contains("post") || n.contains("addon")) ? 1 : 0).thenComparingInt(i -> i.req() + i.power()));
        return l;
    }

    /** What this post has. The computer's armies upgrade all of theirs at once. */
    private static Set<String> of(UUID post, UUID owner, int side) {
        if (owner != null) return has.getOrDefault(post, Set.of());
        Set<String> l = new HashSet<>();
        for (String t : gg.dowcraft.apoc.ai.Commander.techs().getOrDefault(side, Set.of())) { Tech.Item i = Tech.get(t); if (i != null && is(i)) l.add(t); }
        return l;
    }

    private static double effect(Set<String> l, String type, boolean times) {
        double n = times ? 1 : 0;
        for (String t : l) { Tech.Item i = Tech.get(t); if (i != null) for (Tech.Effect e : i.effects()) if (e.type().equals(type)) n = times ? n * e.value() : n + e.value(); }
        return n;
    }

    /** The point under a post pays more once the post is upgraded. */
    public static double pays(DowState.Point p) {
        double n = 1;
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !r.built || r.faction != p.owner || Math.hypot(r.x - p.pos.getX(), r.z - p.pos.getZ()) > 16) continue;
            Sheets.PartRow row = Blueprints.building(r.ebp, r.faction);
            if (row != null && row.kind().equals("listening_post")) n = Math.max(n, effect(of(r.id, r.owner, r.faction), "garrison_requisition_modifier", true));
        }
        return n;
    }

    // ---- the card you get when you use the post

    public static boolean open(ServerPlayerEntity p, StructureEntity s) {
        if (!kind(s.row()) || !s.built() || !DowWorld.sameBase(p, s.owner())) return false;
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null) return false;
        NbtCompound n = new NbtCompound();
        n.putString("t", "post");
        n.putInt("id", s.getId());
        n.putString("name", s.getName().getString());
        n.putInt("hp", Math.round(s.getHealth()));
        n.putInt("max", Math.round(s.getMaxHealth()));
        DowState.Point at = under(s);
        n.putBoolean("gun", s.row().kind().equals("turret"));
        n.putInt("pays", at == null ? 0 : (int) Math.round(Income.now(at) * pays(at) * 60 * Match.incomeMul(c.faction, false) * (Income.slow(DowWorld.state(p.getServer())) ? 0.25 : 1)));
        n.putInt("req", c.bankReq);
        n.putInt("pow", c.bankPow);
        Set<String> mine = of(s.getUuid(), s.owner(), s.faction()), have = new LinkedHashSet<>(Tech.of(p.getUuid()));
        have.addAll(mine);
        Tech.ask(p);
        NbtList l = new NbtList();
        for (Tech.Item i : items(s)) {
            NbtCompound o = new NbtCompound();
            o.putString("id", i.id());
            o.putString("name", i.name());
            o.putInt("req", i.req());
            o.putInt("pow", i.power());
            o.putString("tip", String.join(" ", i.help()));
            o.putBoolean("done", mine.contains(i.id()));
            Job j = job(s.getUuid());
            o.putInt("left", j != null && j.item.equals(i.id()) ? (int) Math.ceil(j.left) : 0);
            Tech.Item no = Tech.blocked(i, have);
            o.putString("stop", no != null ? "You chose " + no.name() + " here." : String.join(", ", Tech.stops(i, have, Tech.built(p), c.tier)));
            l.add(o);
        }
        n.put("l", l);
        PlanNet.send(p, n);
        return true;
    }

    private static Job job(UUID post) { for (Job j : jobs) if (j.post.equals(post)) return j; return null; }

    private static DowState.Point under(StructureEntity s) {
        if (!(s.getWorld() instanceof ServerWorld w)) return null;
        return Outer.of(w).stream().filter(q -> q.owner == s.faction() && Math.hypot(q.pos.getX() - s.getX(), q.pos.getZ() - s.getZ()) < 16).findFirst().orElse(null);
    }

    public static void buy(ServerPlayerEntity p, int entity, String id) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || !(p.getServerWorld().getEntityById(entity) instanceof StructureEntity s) || !DowWorld.sameBase(p, s.owner()) || s.squaredDistanceTo(p) > 40 * 40 && !Remote.has(p)) return;
        Tech.Item i = Tech.get(id);
        if (i == null || !is(i) || s.row() == null || !i.at().contains(s.row().id())) return;
        Set<String> mine = has.computeIfAbsent(s.getUuid(), k -> new LinkedHashSet<>()), have = new LinkedHashSet<>(Tech.of(p.getUuid()));
        have.addAll(mine);
        Tech.ask(p);
        String no = mine.contains(id) ? "It has that already." : job(s.getUuid()) != null ? "It is being upgraded already." : Tech.blocked(i, have) != null ? "You chose " + Tech.blocked(i, have).name() + " here." : !Match.allowed(c.faction, "addon", id) ? "The match rules don't allow that." : null;
        List<String> stop = Tech.stops(i, have, Tech.built(p), c.tier);
        if (no == null && !stop.isEmpty()) no = "Needs: " + String.join(", ", stop);
        if (no == null && !p.isCreative() && (c.bankReq < i.req() || c.bankPow < i.power())) no = "Costs " + i.req() + " Requisition and " + i.power() + " Power.";
        if (no != null) { p.sendMessage(Text.literal(no).formatted(Formatting.RED), true); return; }
        java.util.Map<String, Integer> blocks = gg.dowcraft.apoc.net.Costs.extra(i);
        if (!p.isCreative() && !blocks.isEmpty() && (!Materials.has(p, blocks) || !Materials.pay(p, blocks))) return;
        if (!p.isCreative()) { c.bankReq -= i.req(); c.bankPow -= i.power(); DowWorld.state(p.getServer()).markDirty(); }
        Job j = new Job();
        j.post = s.getUuid(); j.player = p.getUuid(); j.item = id;
        j.whole = j.left = Math.max(1, i.seconds() * Math.max(0, Match.settings().eff(WorldOption.SLOW_BUILD)));
        jobs.add(j);
        open(p, s);
    }

    /** Once a second. */
    static void tick(MinecraftServer server) {
        for (Job j : new ArrayList<>(jobs)) {
            if (Census.get(j.post) == null) { jobs.remove(j); continue; }
            if (--j.left > 0) continue;
            jobs.remove(j);
            has.computeIfAbsent(j.post, k -> new LinkedHashSet<>()).add(j.item);
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(j.player);
            // later things may ask for "a listening post with this"
            Tech.know(j.player, j.item);
            if (p != null) p.sendMessage(Text.literal(Tech.get(j.item).name() + " is ready").formatted(Formatting.GREEN), true);
        }
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !(r.live instanceof StructureEntity s) || !s.isAlive() || !s.built() || !kind(s.row()) || !(s.getWorld() instanceof ServerWorld w)) continue;
            Set<String> l = of(r.id, r.owner, r.faction);
            var a = s.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
            double more = Scale.points(effect(l, "health_maximum_modifier", false));
            if (a != null) { var m = a.getModifier(HEALTH); if (m == null ? more > 0 : Math.abs(m.value() - more) > 0.5) { a.removeModifier(HEALTH); if (more > 0) { a.addPersistentModifier(new EntityAttributeModifier(HEALTH, more, EntityAttributeModifier.Operation.ADD_VALUE)); s.heal((float) (more - (m == null ? 0 : m.value()))); } } }
            for (int h = 1; h <= 2; h++) fire(w, s, h, (int) Math.round(effect(l, "default_weapon_modifier_hardpoint" + h, false)));
        }
        has.keySet().removeIf(k -> Census.get(k) == null);
    }

    /** Has UA a gun for this turret? Then dowcraft's own shot, which needs loading, is not used. */
    public static boolean armed(StructureEntity s) { for (int h = 1; h <= 2; h++) for (String g : guns(s, h)) if (g != null && !g.isBlank() && !g.contains("dummy") && Scale.arm(g).perSecond() > 0) return true; return false; }

    private static String[] guns(StructureEntity s, int h) {
        return guns.computeIfAbsent(h + s.row().ebps(), z -> {
            String e = s.row().ebps();
            byte[] b = UaFiles.own(e);
            if (b == null) b = UaFiles.read(e);
            String[] x = new String[11];
            if (b != null) for (int i = 1; i < 10; i++) x[i] = Rgd.parse(b).str("combat_ext", "hardpoints", "hardpoint_0" + h, "weapon_table", "weapon_0" + i, "weapon");
            return x;
        });
    }

    private static void fire(ServerWorld w, StructureEntity s, int h, int k) {
        String gun = guns(s, h)[Math.max(1, Math.min(10, k + 1))];
        if (gun == null || gun.isBlank() || gun.contains("dummy")) return;
        Scale.Arm arm = Scale.arm(gun);
        if (arm.perSecond() <= 0) return;
        double far = Math.min(60, Math.max(20, arm.range() * 0.85));
        LivingEntity foe = w.getEntitiesByClass(LivingEntity.class, Box.of(s.getPos(), far * 2, 40, far * 2), e -> e.isAlive() && !(e instanceof StructureEntity) && s.isEnemy(e) && e.squaredDistanceTo(s) < far * far).stream().min(Comparator.comparingDouble(e -> e.squaredDistanceTo(s))).orElse(null);
        if (foe == null) return;
        float n = (float) (Scale.one(arm, foe) * gg.dowcraft.apoc.kit.Bless.gun(s.getUuid()));
        if (n <= 0) return;
        foe.timeUntilRegen = 0;
        Scale.fixed = n;
        try { foe.damage(w.getDamageSources().mobAttack(s), n); } finally { Scale.fixed = -1; }
        Vec3d a = s.getPos().add(0, s.getHeight() * 0.8, 0), b = foe.getPos().add(0, foe.getHeight() * 0.6, 0), v = b.subtract(a).normalize();
        for (double i = 1; i < a.distanceTo(b); i += 1.6) w.spawnParticles(ParticleTypes.CRIT, a.x + v.x * i, a.y + v.y * i, a.z + v.z * i, 1, 0, 0, 0, 0);
        Siege.spark(w, b, s, foe);
        if (s.row().kind().equals("turret")) { ((Shooter) s).apoc$shot(); gg.dowcraft.apoc.files.Flash.fired(w, a, s); w.playSound(null, s.getBlockPos(), net.minecraft.sound.SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, net.minecraft.sound.SoundCategory.NEUTRAL, 0.7f, 1.3f); }
    }

    public static NbtCompound write() { NbtCompound n = new NbtCompound(); has.forEach((k, v) -> { NbtList l = new NbtList(); v.forEach(x -> l.add(NbtString.of(x))); n.put(k.toString(), l); }); return n; }
    public static void read(NbtCompound n) { clear(); for (String k : n.getKeys()) { Set<String> s = new LinkedHashSet<>(); for (NbtElement e : n.getList(k, NbtElement.STRING_TYPE)) s.add(e.asString()); has.put(UUID.fromString(k), s); } }

    /** For the self tests: finished at once. */
    public static void rush() { for (Job j : jobs) j.left = 0; }
}
