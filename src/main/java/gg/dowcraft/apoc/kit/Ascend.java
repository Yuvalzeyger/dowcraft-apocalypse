package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Champions who give their body to a greater daemon, from UA's possess_ext: Khorne to Bloodthirster, Nurgle to Great Unclean One, Slaanesh to Keeper of
 * Secrets, the Sorcerer and the Daemon lords to a Daemon Prince. It takes the research, only one of each may walk, and when he falls the research is lost.
 */
public final class Ascend {
    public record Rite(String to, String research, boolean lost, double seconds, double radius, double low, double high) {}
    private static final class Run { LivingEntity who; Rite r; int left; Sheets.RoleRow to; }

    private static final String RISEN = "apoc_risen:", WAS = "apoc_was:";
    private static final Rite NONE = new Rite("", "", false, 0, 0, 0, 0);
    private static final Map<String, Rite> rites = new ConcurrentHashMap<>();
    private static final List<Run> runs = new ArrayList<>();

    private Ascend() {}

    public static void clear() { runs.clear(); }

    /** What this one can become, or null. Those without a research to lose are other things in UA, such as a change of armour. */
    public static Rite of(String ebps) {
        if (ebps == null) return null;
        Rite r = rites.computeIfAbsent(ebps, k -> {
            byte[] b = UaFiles.own(k);
            if (b == null) b = UaFiles.read(k);
            if (b == null) return NONE;
            Rgd x = Rgd.parse(b);
            String e = "possess_ext", to = x.str(e, "squad_replacement_name"), res = x.str(e, "research_to_revert");
            boolean lost = res != null && !res.isBlank();
            for (int i = 1; i <= 11 && (res == null || res.isBlank()); i++) res = x.str(e, "requirements", "required_" + i, "research_name");
            // shorter ones are a change of armour or a C'tan's visit, not a daemon
            if (to == null || to.isBlank() || res == null || res.isBlank() || x.num(0, e, "possession_motion_duration") < 7) return NONE;
            return new Rite(Blueprints.base(to), Blueprints.base(res), lost, x.num(8, e, "possession_motion_duration"), x.num(0, e, "area_effect", "area_effect_information", "radius"),
                x.num(0, e, "area_effect", "weapon_damage", "armour_damage", "min_damage"), x.num(0, e, "area_effect", "weapon_damage", "armour_damage", "max_damage"));
        });
        return r == NONE ? null : r;
    }

    /** The soldier he turns into, in this army's list, or null. */
    public static Sheets.RoleRow target(Rite r, int faction) { Blueprints.Unit u = r == null ? null : Blueprints.unit(r.to, faction); return u == null || !u.exact() ? null : u.role(); }

    public static Tech.Item research(Rite r) { return r == null ? null : Tech.named(r.research); }

    private static String name(Sheets.RoleRow r) { DowData.Faction f = DowData.faction(r.faction()); DowData.Role x = f == null ? null : f.role(DowData.localSlot(r)); return x == null ? "daemon" : x.name(); }
    private static String ebps(LivingEntity x) { if (x instanceof WarriorEntity w) return w.baseRole() == null ? null : w.baseRole().row().ebps(); DowData.Role r = x instanceof ServerPlayerEntity p ? DowWorld.playerRole(p) : null; return r == null ? null : r.row().ebps(); }
    private static boolean walks(int faction, UUID owner, Sheets.RoleRow to) {
        String e = Blueprints.base(to.ebps());
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && r.faction == faction && java.util.Objects.equals(r.owner, owner) && r.ebp.equals(e)) return true;
        if (owner != null) for (ServerPlayerEntity p : gg.dowcraft.apoc.world.Match.server().getPlayerManager().getPlayerList()) if (p.getUuid().equals(owner) && e.equals(Blueprints.base(String.valueOf(ebps(p))))) return true;
        return runs.stream().anyMatch(x -> x.to == to && Siege.side(x.who) == faction);
    }

    /** Null when he begins, or why he can't. */
    public static String begin(LivingEntity x, Set<String> have) {
        Rite r = of(ebps(x));
        int f = Siege.side(x);
        Sheets.RoleRow to = target(r, f);
        if (to == null) return "Only a Champion of a Chaos god, a Sorcerer or a Daemon lord can do that.";
        if (runs.stream().anyMatch(q -> q.who == x)) return "It has begun already.";
        Tech.Item i = research(r);
        if (i == null || !have.contains(i.id())) return "He needs research first: " + (i == null ? r.research : i.name()) + " (K).";
        if (walks(f, x instanceof WarriorEntity w ? w.owner() : x.getUuid(), to)) return "Your " + name(to) + " walks already. There can only be one.";
        if (x.hasVehicle()) return "He has to get out first.";
        Run q = new Run();
        q.who = x; q.r = r; q.to = to; q.left = Math.max(20, (int) (r.seconds * 20));
        runs.add(q);
        x.getWorld().playSound(null, x.getBlockPos(), SoundEvents.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 1, 0.6f);
        return null;
    }

    /** The army panel: the picked champions, or you yourself. */
    public static String order(ServerPlayerEntity p, List<List<Census.Rec>> picked) {
        Set<String> have = Tech.of(p.getUuid());
        String why = null;
        int ok = 0;
        for (var q : picked) for (Census.Rec r : q) if (r.live instanceof WarriorEntity m && of(ebps(m)) != null) { String no = begin(m, have); if (no == null) ok++; else why = no; }
        if (ok == 0 && of(ebps(p)) != null) { String no = begin(p, have); if (no == null) ok++; else if (why == null) why = no; }
        return ok > 0 ? "The daemon is taking his body. Keep him alive for a few seconds." : why == null ? "Pick a Champion of a Chaos god, a Sorcerer or a Daemon lord first." : why;
    }

    /** Every tick. */
    public static void tick() {
        for (Run q : new ArrayList<>(runs)) {
            LivingEntity x = q.who;
            if (x.isRemoved() || !x.isAlive() || !(x.getWorld() instanceof ServerWorld w)) { runs.remove(q); continue; }
            x.setVelocity(0, x.getVelocity().y, 0);
            if (x instanceof ServerPlayerEntity) x.velocityModified = q.left % 5 == 0;
            if (x instanceof MobEntity m) m.getNavigation().stop();
            double k = 1 - q.left / Math.max(1, q.r.seconds * 20);
            if (q.left % 2 == 0) {
                w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, x.getX(), x.getY() + 0.2, x.getZ(), 4, 0.7 + k, 0.1, 0.7 + k, 0.03);
                w.spawnParticles(ParticleTypes.LARGE_SMOKE, x.getX(), x.getY() + 1 + 2 * k, x.getZ(), 2, 0.4 + k, 0.6 + k, 0.4 + k, 0.01);
            }
            if (q.left % 30 == 0) w.playSound(null, x.getBlockPos(), SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 2, 0.6f + (float) k * 0.6f);
            if (--q.left > 0) continue;
            runs.remove(q);
            finish(w, x, q);
        }
    }

    private static void finish(ServerWorld w, LivingEntity x, Run q) {
        float hp = Math.max(0.05f, x.getHealth() / x.getMaxHealth());
        int slot = DowData.localSlot(q.to);
        Warp.blast(w, x, x.getPos(), q.r.radius, q.r.low, q.r.high, 45);
        if (x instanceof WarriorEntity m) {
            int was = m.baseRole().row().index();
            m.setup(m.faction(), m.army(), slot, m.owner());
            m.setUpgrades(-1, -1);
            m.calculateDimensions();
            m.addCommandTag(RISEN + (q.r.lost ? q.r.research : ""));
            Census.Rec r = Census.get(m.getUuid());
            if (r != null) { r.ebp = Blueprints.base(q.to.ebps()); r.sbp = Blueprints.squadOf(r.ebp); }
            if (m.owner() == null) Commander.risen(m.faction(), was, q.r, q.to);
            m.setHealth(Math.max(1, m.getMaxHealth() * hp));
        } else if (x instanceof ServerPlayerEntity p) {
            DowState st = DowWorld.state(p.getServer());
            DowState.Choice c = st.choices.get(p.getUuid());
            if (c == null) return;
            p.addCommandTag(RISEN + (q.r.lost ? q.r.research : ""));
            p.addCommandTag(WAS + c.slot);
            for (int i = 0; i < p.getInventory().size(); i++) { ItemStack s = p.getInventory().getStack(i); if (s.isOf(gg.dowcraft.DowCraft.DOW_RANGED) || s.isOf(gg.dowcraft.DowCraft.DOW_MELEE)) p.getInventory().setStack(i, ItemStack.EMPTY); }
            c.slot = slot;
            c.ups.remove(q.to.index());
            st.markDirty();
            DowWorldCalls.applyLoadout(p, c, true);
            p.setHealth(Math.max(1, p.getMaxHealth() * hp));
        }
        w.spawnParticles(ParticleTypes.EXPLOSION, x.getX(), x.getY() + 2, x.getZ(), 10, 2, 1.5, 2, 0);
        w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, x.getX(), x.getY() + 2, x.getZ(), 120, 1.5, 2, 1.5, 0.15);
        w.playSound(null, x.getBlockPos(), SoundEvents.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 4, 0.7f);
        String n = name(q.to);
        for (ServerPlayerEntity p : w.getPlayers(p -> p.squaredDistanceTo(x) < 90 * 90)) p.sendMessage(Text.literal(n + " has entered the world!").formatted(Formatting.DARK_RED), true);
    }

    private static String take(LivingEntity x, String start) {
        for (String t : new ArrayList<>(x.getCommandTags())) if (t.startsWith(start)) { x.removeCommandTag(t); return t.substring(start.length()); }
        return null;
    }

    /** The body a player leaves or takes over keeps its daemon. */
    static void pass(LivingEntity from, LivingEntity to) {
        String r = take(from, RISEN);
        take(from, WAS);
        if (r != null && to != null) to.addCommandTag(RISEN + r);
    }

    /** He falls: UA takes the research back, it has to be bought again. A player is his old self again. */
    public static void died(LivingEntity x) {
        String id = take(x, RISEN);
        if (id == null) return;
        Tech.Item i = id.isEmpty() ? null : Tech.named(id);
        UUID owner = x instanceof WarriorEntity m ? m.owner() : x.getUuid();
        String was = take(x, WAS);
        if (x instanceof ServerPlayerEntity p && was != null) { DowState st = DowWorld.state(p.getServer()); DowState.Choice c = st.choices.get(p.getUuid()); if (c != null) { c.slot = Integer.parseInt(was); st.markDirty(); } }
        if (i == null) return;
        if (owner == null) { Commander.unlearn(Siege.side(x), i.id()); return; }
        Tech.lose(owner, List.of(i.id()));
        ServerPlayerEntity p = gg.dowcraft.apoc.world.Match.server().getPlayerManager().getPlayer(owner);
        if (p == null) return;
        p.sendMessage(Text.literal("The daemon is cast back into the warp. " + i.name() + " has to be researched again.").formatted(Formatting.RED));
        Tech.tell(p);
    }

    /** Once a second: enemy champions begin when enemies are within 35 metres, as UA's own script has it. */
    public static void think() {
        for (Census.Rec c : Census.all()) {
            if (c.kind != Census.Kind.WARRIOR || c.owner != null || !(c.live instanceof WarriorEntity m) || !m.isAlive() || of(ebps(m)) == null) continue;
            Set<String> have = Commander.techs().get(c.faction);
            Tech.Item i = research(of(ebps(m)));
            if (have == null || i == null || !have.contains(i.id())) continue;
            boolean foe = m.getTarget() != null && m.getTarget().isAlive() && m.distanceTo(m.getTarget()) < 35 || !m.getWorld().getEntitiesByClass(LivingEntity.class, m.getBoundingBox().expand(35, 14, 35), e -> e.isAlive() && m.isEnemy(e)).isEmpty();
            if (foe) begin(m, have);
        }
    }
}
