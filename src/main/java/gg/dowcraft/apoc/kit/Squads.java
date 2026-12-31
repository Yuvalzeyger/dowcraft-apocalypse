package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.rules.Mods;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Morale;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/** One squad in the field, as in UA: fill it up, give it a sergeant, special weapons, a hero to walk with it. */
public final class Squads {
    /** Somebody who is paid for and on his way. */
    private static final class Coming { UUID owner; int squad, left, req, pow; String lead = ""; }
    private static final List<Coming> coming = new ArrayList<>();

    private Squads() {}

    public static void clear() { coming.clear(); }

    /** Sneak and right-click one of your men with an empty hand. */
    public static void register() {
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register((p, w, hand, e, hit) -> {
            if (!p.isSneaking() || hand != net.minecraft.util.Hand.MAIN_HAND || !p.getMainHandStack().isEmpty() || !(e instanceof WarriorEntity m) || p.isSpectator() || !p.getUuid().equals(m.owner())) return net.minecraft.util.ActionResult.PASS;
            if (p instanceof ServerPlayerEntity s) open(s, m, "");
            return net.minecraft.util.ActionResult.SUCCESS;
        });
    }

    // ---- who is who

    /** The living members, plain soldiers first. */
    public static List<WarriorEntity> members(UUID owner, int faction, int squad) {
        List<WarriorEntity> l = new ArrayList<>();
        if (squad > 0) for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && r.squad == squad && r.faction == faction && java.util.Objects.equals(r.owner, owner) && r.live instanceof WarriorEntity w && w.isAlive()) l.add(w);
        l.sort(Comparator.comparing(WarriorEntity::leader).thenComparingInt(net.minecraft.entity.Entity::getId));
        return l;
    }

    private static List<WarriorEntity> of(WarriorEntity w) { List<WarriorEntity> l = members(w.owner(), w.faction(), w.squad()); return l.isEmpty() ? new ArrayList<>(List.of(w)) : l; }
    private static WarriorEntity host(List<WarriorEntity> l) { return l.get(0); }
    private static String sbp(WarriorEntity w) { Census.Rec r = Census.get(w.getUuid()); return r == null || r.sbp.isEmpty() ? Blueprints.squadOf(w.baseRole().row().ebps()) : r.sbp; }

    public static int most(WarriorEntity h) { return (int) Math.round(Mods.get(h.faction(), "max_troopers_squad_modifier", Math.max(1, h.baseRole().row().squadMax()), sbp(h))); }
    private static int mostLeaders(WarriorEntity h) { UaUnits.Squad q = UaUnits.squad(h.baseRole().row().ebps()); return q.leaders() == 0 ? 0 : (int) Math.round(Mods.get(h.faction(), "max_leaders_squad_modifier", q.leaders(), sbp(h))); }
    private static int mostWeapons(WarriorEntity h) { return (int) Math.round(Mods.get(h.faction(), "max_upgrades_squad_modifier", UaUnits.squad(h.baseRole().row().ebps()).upgrades(), sbp(h))); }

    private static Sheets.RoleRow row(String race, String base) { for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race) && Blueprints.base(r.ebps()).equals(base)) return r; return null; }
    private static String name(UaUnits.Lead l) { return UaUnits.nameOf("attrib/" + l.ebp() + ".rgd"); }

    // ---- new men

    private static WarriorEntity spawn(WarriorEntity like, int slot) {
        ServerWorld w = (ServerWorld) like.getWorld();
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        if (e == null) return null;
        BlockPos at = DowWorld.surface(w, like.getBlockX() + w.random.nextInt(3) - 1, like.getBlockZ() + w.random.nextInt(3) - 1);
        if (Math.abs(at.getY() - like.getY()) > 4) at = like.getBlockPos();
        e.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, like.getYaw(), 0);
        e.setup(like.faction(), like.army(), slot, like.owner());
        e.setSquad(like.squad());
        if (like.owner() == null) e.setHome(like.getBlockPos()); else if (like.orderPos() != null) e.order(like.orderPos(), null); else if (gg.dowcraft.apoc.world.Marks.following(like)) e.followMe();
        w.spawnEntity(e);
        w.spawnParticles(ParticleTypes.CLOUD, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 10, 0.3, 0.6, 0.3, 0.02);
        Census.Rec r = Census.get(e.getUuid());
        if (r != null) r.sbp = sbp(like);
        return e;
    }

    /** This soldier becomes the first leader UA has for his squad. */
    public static void rank(WarriorEntity w) {
        if (w.baseRole() == null) return;
        List<UaUnits.Lead> l = UaUnits.leads(w.baseRole().row().ebps());
        UaUnits.Lead first = UaUnits.chief(l);
        Sheets.RoleRow r = first == null ? null : row(w.baseRole().row().faction(), first.base());
        if (r == null) return;
        w.setup(w.faction(), w.army(), DowData.localSlot(r), w.owner());
        w.makeLeader(name(first), 0);
    }

    /** A leader for this man's squad, at once and for nothing. */
    public static WarriorEntity lead(WarriorEntity like, UaUnits.Lead l) {
        Sheets.RoleRow r = row(like.baseRole().row().faction(), l.base());
        if (r == null) return null;
        WarriorEntity e = spawn(like, DowData.localSlot(r));
        if (e != null) e.makeLeader(name(l), 0);
        Census.Rec c = e == null ? null : Census.get(e.getUuid());
        if (c != null) c.leader = true;
        return e;
    }

    private static int waiting(WarriorEntity h, boolean leader) { int n = 0; for (Coming c : coming) if (c.squad == h.squad() && c.owner.equals(h.owner()) && c.lead.isEmpty() != leader) n++; return n; }

    private static String pay(ServerPlayerEntity p, int req, int pow) {
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c == null) return "You have no army.";
        if (p.isCreative()) return null;
        if (c.bankReq < req || c.bankPow < pow) return "Costs " + price(req, pow) + ".";
        c.bankReq -= req; c.bankPow -= pow;
        st.markDirty();
        return null;
    }

    private static String price(int req, int pow) { return req > 0 && pow > 0 ? req + " Requisition and " + pow + " Power" : pow > 0 ? pow + " Power" : req > 0 ? req + " Requisition" : "nothing"; }
    private static int[] cost(ServerPlayerEntity p, int req, int pow) {
        double k = DowWorld.costMult(p.getServer());
        boolean bones = Stock.race(DowWorld.playerFaction(p)).equals("necrons");
        return new int[] {bones ? 0 : (int) Math.round(req * k), (int) Math.round((pow + (bones ? req : 0)) * k)};
    }

    private static int[] one(ServerPlayerEntity p, WarriorEntity h) {
        if (Match.settings().on(WorldOption.FREE_REINFORCE)) return new int[2];
        var m = h.baseRole().row().reinforce();
        return cost(p, m.getOrDefault("dowcraft:requisition", 0), m.getOrDefault("dowcraft:power", 0));
    }

    private static void order(ServerPlayerEntity p, WarriorEntity h, String lead, float seconds, int[] paid) {
        Coming c = new Coming();
        c.owner = p.getUuid(); c.squad = h.squad(); c.lead = lead; c.req = p.isCreative() ? 0 : paid[0]; c.pow = p.isCreative() ? 0 : paid[1];
        c.left = (int) Math.max(1, Math.round(seconds * Math.max(0.05, Match.settings().eff(WorldOption.SLOW_RESEARCH))));
        coming.add(c);
    }

    /** One more soldier, for UA's price. */
    public static String reinforce(ServerPlayerEntity p, WarriorEntity w) {
        List<WarriorEntity> l = of(w);
        WarriorEntity h = host(l);
        if (h.squad() <= 0 || h.leader()) return "Only squads can take in new men.";
        long men = l.stream().filter(x -> !x.leader()).count() + waiting(h, false);
        if (men >= most(h)) return "The squad is full.";
        if (Morale.broken(h)) return "Not while their morale is broken.";
        String no = Stock.refuse(p, h.baseRole().row().ebps(), 1);
        int[] c = one(p, h);
        if (no == null) no = pay(p, c[0], c[1]);
        if (no != null) return no;
        Stock.take(p, Stock.cost(h.baseRole().row().ebps(), 1, h.faction()));
        order(p, h, "", UaUnits.squad(h.baseRole().row().ebps()).seconds(), c);
        return "A new soldier is on his way to the " + h.baseRole().name() + ".";
    }

    /** A leader, by the name of his file; empty: the first one UA has. */
    public static String promote(ServerPlayerEntity p, WarriorEntity w, String who) {
        List<WarriorEntity> l = of(w);
        WarriorEntity h = host(l);
        List<UaUnits.Lead> can = UaUnits.leads(h.baseRole().row().ebps());
        if (h.squad() <= 0 || can.isEmpty()) return "This squad has no leader in UA.";
        if (l.stream().filter(WarriorEntity::leader).count() + waiting(h, true) >= mostLeaders(h)) return mostLeaders(h) > 1 ? "It has all the leaders it can take." : "It has its leader.";
        UaUnits.Lead x = can.stream().filter(a -> a.base().equals(who)).findFirst().orElse(who.isEmpty() ? UaUnits.chief(can) : null);
        if (x == null) return "He doesn't lead this kind of squad.";
        if (l.stream().anyMatch(m -> m.leader() && Blueprints.base(m.baseRole().row().ebps()).equals(x.base())) || coming.stream().anyMatch(c -> c.squad == h.squad() && c.owner.equals(p.getUuid()) && c.lead.equals(x.base()))) return "It has a " + name(x) + " already.";
        int[] c = cost(p, x.req(), x.power());
        String no = pay(p, c[0], c[1]);
        if (no != null) return no;
        order(p, h, x.base(), x.seconds(), c);
        return name(x) + " is on the way to them.";
    }

    /** UA lets only so many of a squad carry a special weapon. */
    public static boolean room(WarriorEntity w) {
        if (w.leader() || w.rangedUp() >= 0 || w.meleeUp() >= 0) return true;
        List<WarriorEntity> l = of(w);
        return l.stream().filter(x -> !x.leader() && (x.rangedUp() >= 0 || x.meleeUp() >= 0)).count() < mostWeapons(host(l));
    }

    public static String full(WarriorEntity w) {
        int n = mostWeapons(host(of(w)));
        return n == 0 ? "This squad can't carry special weapons yet. Research may change that." : "This squad may carry " + n + " special weapon" + (n == 1 ? "" : "s") + ". Research can raise that.";
    }

    private static String arm(ServerPlayerEntity p, WarriorEntity w, int up) {
        List<WarriorEntity> l = of(w);
        WarriorEntity h = host(l);
        var ups = h.baseRole().row().upgrades();
        if (up < 0 || up >= ups.size()) return "";
        Sheets.Upgrade u = ups.get(up);
        List<String> miss = DowWorld.missingText(p, h.baseRole().row().faction(), u.needs());
        if (!miss.isEmpty()) return "Needs: " + String.join(", ", miss);
        WarriorEntity to = l.stream().filter(x -> !x.leader() && x.rangedUp() < 0 && x.meleeUp() < 0).findFirst().orElse(null);
        if (to == null) return "Everyone carries a special weapon already.";
        if (!room(to)) return full(h);
        int[] c = cost(p, u.req(), u.power());
        String no = pay(p, c[0], c[1]);
        if (no != null) return no;
        to.setUpgrades(u.melee() ? -1 : up, u.melee() ? up : -1);
        return "One of them carries a " + u.name() + " now.";
    }

    /** dowcraft's own buttons in the commander view (V) end here. */
    public static void buttons(ServerPlayerEntity p, List<? extends net.minecraft.entity.Entity> units, boolean leader) {
        java.util.Set<Integer> done = new java.util.HashSet<>();
        String said = "Select a squad.";
        for (var e : units) if (e instanceof WarriorEntity w && w.squad() > 0 && done.add(w.squad())) said = leader ? promote(p, w, "") : reinforce(p, w);
        p.sendMessage(Text.literal(said).formatted(said.contains("on his way") ? Formatting.GREEN : Formatting.YELLOW), true);
    }

    /** Once a second. */
    public static void tick(MinecraftServer s) {
        for (Coming c : new ArrayList<>(coming)) {
            if (--c.left > 0) continue;
            ServerPlayerEntity p = s.getPlayerManager().getPlayer(c.owner);
            if (p == null) { c.left = 5; continue; }
            List<WarriorEntity> l = members(c.owner, DowWorld.playerFaction(p), c.squad);
            if (l.isEmpty()) {
                // far away in land that sleeps: wait. Gone for good: the money comes back
                if (Census.all().stream().anyMatch(r -> r.squad == c.squad && c.owner.equals(r.owner))) { c.left = 5; continue; }
                coming.remove(c);
                DowState.Choice x = DowWorld.state(s).choices.get(c.owner);
                if (x != null) { x.bankReq += c.req; x.bankPow += c.pow; }
                p.sendMessage(Text.literal("The squad your new man was for is gone. You get your money back.").formatted(Formatting.YELLOW), false);
                continue;
            }
            coming.remove(c);
            WarriorEntity h = host(l);
            UaUnits.Lead x = UaUnits.leads(h.baseRole().row().ebps()).stream().filter(a -> a.base().equals(c.lead)).findFirst().orElse(null);
            WarriorEntity n = x == null ? spawn(h, h.slot()) : lead(h, x);
            if (n != null) p.sendMessage(Text.literal(x == null ? "A new soldier joined the " + h.baseRole().name() + "." : name(x) + " leads his squad now.").formatted(Formatting.GREEN), true);
        }
    }

    // ---- the screen

    public static void open(ServerPlayerEntity p, WarriorEntity w, String said) {
        List<WarriorEntity> l = of(w);
        WarriorEntity h = host(l);
        if (h.baseRole() == null) return;
        Sheets.RoleRow row = h.baseRole().row();
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        NbtCompound n = new NbtCompound();
        n.putString("t", "squad");
        n.putString("said", said);
        n.putInt("id", h.getId());
        n.putString("name", h.baseRole().name());
        n.putInt("men", (int) l.stream().filter(x -> !x.leader()).count());
        n.putInt("most", h.squad() <= 0 ? 1 : most(h));
        n.putInt("coming", waiting(h, false) + waiting(h, true));
        n.putInt("req", p.isCreative() ? 999999 : c == null ? 0 : c.bankReq);
        n.putInt("pow", p.isCreative() ? 999999 : c == null ? 0 : c.bankPow);
        n.putFloat("morale", (float) Morale.left(h));
        n.putBoolean("broken", Morale.broken(h));
        NbtList men = new NbtList();
        for (WarriorEntity x : l) {
            NbtCompound o = new NbtCompound();
            o.putFloat("hp", x.getHealth() / Math.max(1, x.getMaxHealth()));
            o.putString("name", x.leader() ? x.getName().getString() : x.rangedUp() >= 0 && x.rangedUp() < row.upgrades().size() ? row.upgrades().get(x.rangedUp()).name() : x.meleeUp() >= 0 && x.meleeUp() < row.upgrades().size() ? row.upgrades().get(x.meleeUp()).name() : "");
            o.putBoolean("lead", x.leader());
            men.add(o);
        }
        n.put("l", men);
        NbtList can = new NbtList();
        if (h.squad() > 0 && !row.reinforce().isEmpty() && most(h) > 1) { int[] k = one(p, h); button(can, "man", "", "Add a soldier", k, l.stream().filter(x -> !x.leader()).count() + waiting(h, false) < most(h), "One more man, until the squad is full."); }
        boolean free = l.stream().filter(WarriorEntity::leader).count() + waiting(h, true) < mostLeaders(h);
        if (h.squad() > 0) for (UaUnits.Lead x : UaUnits.leads(row.ebps())) {
            boolean has = l.stream().anyMatch(m -> m.leader() && Blueprints.base(m.baseRole().row().ebps()).equals(x.base())) || coming.stream().anyMatch(z -> z.squad == h.squad() && z.owner.equals(p.getUuid()) && z.lead.equals(x.base()));
            button(can, "lead", x.base(), name(x), cost(p, x.req(), x.power()), free && !has, has ? "They have one." : free ? "Joins this squad." : "The squad takes " + mostLeaders(h) + " of these.");
        }
        int most = mostWeapons(h), armed = (int) l.stream().filter(x -> !x.leader() && (x.rangedUp() >= 0 || x.meleeUp() >= 0)).count();
        for (Sheets.Upgrade u : row.upgrades()) {
            List<String> miss = DowWorld.missingText(p, row.faction(), u.needs());
            button(can, "arm", "" + u.index(), u.name(), cost(p, u.req(), u.power()), miss.isEmpty() && armed < most && armed < l.stream().filter(x -> !x.leader()).count(), miss.isEmpty() ? "For one of them. " + armed + " of " + most + " special weapons taken." : "Needs: " + String.join(", ", miss));
        }
        Census.Rec me = Census.get(h.getUuid());
        if (me != null) {
            for (Census.Rec r : Leaders.of(me)) if (r.live instanceof WarriorEntity x) button(can, "away", r.id.toString(), "Send away: " + x.getName().getString(), new int[2], true, "He goes his own way again.");
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && p.getUuid().equals(r.owner) && r.live instanceof WarriorEntity x && x.squaredDistanceTo(h) < 40 * 40 && Leaders.may(r, me)) button(can, "with", r.id.toString(), "Attach: " + x.getName().getString(), new int[2], true, "He walks with them, shares his courage, and his powers work on them.");
        }
        button(can, "arms", "", "Take their weapons", new int[2], true, "One item, to enchant. Right-click the squad with it to give them back. Until then they fight with their fists.");
        button(can, "become", "", "Become one of them", new int[2], true, "You step into his boots. The one you were fights on.");
        n.put("can", can);
        PlanNet.send(p, n);
    }

    private static void button(NbtList l, String what, String arg, String name, int[] cost, boolean on, String tip) {
        NbtCompound o = new NbtCompound();
        o.putString("what", what);
        o.putString("arg", arg);
        o.putString("name", name);
        o.putInt("req", cost[0]);
        o.putInt("pow", cost[1]);
        o.putBoolean("on", on);
        o.putString("tip", tip);
        l.add(o);
    }

    /** What a button of the screen does; the answer is a line for the player. */
    public static String run(ServerPlayerEntity p, WarriorEntity w, String what, String arg) {
        Census.Rec me = Census.get(host(of(w)).getUuid());
        switch (what) {
            case "man": return reinforce(p, w);
            case "lead": return promote(p, w, arg);
            case "arm": try { return arm(p, w, Integer.parseInt(arg)); } catch (NumberFormatException e) { return ""; }
            case "arms": return me == null ? "" : Arms.take(p, List.of(new ArrayList<>(List.of(me))));
            case "with": case "away": {
                Census.Rec r;
                try { r = Census.get(UUID.fromString(arg)); } catch (IllegalArgumentException e) { return ""; }
                if (r == null || me == null || !p.getUuid().equals(r.owner)) return "He isn't here any more.";
                return what.equals("with") ? Leaders.join(r, me) ? "He is with the squad now." : "They can't take him." : Leaders.leave(r) ? "He goes his own way again." : "";
            }
            default: return "";
        }
    }

    public static void act(ServerPlayerEntity p, NbtCompound n) {
        if (!(p.getServerWorld().getEntityById(n.getInt("id")) instanceof WarriorEntity w) || !w.isAlive() || !p.getUuid().equals(w.owner()) || w.baseRole() == null || w.squaredDistanceTo(p) > 96 * 96) return;
        String what = n.getString("what");
        if (what.equals("become")) { Become.take(p, host(of(w))); return; }
        open(p, w, what.isEmpty() ? "" : run(p, w, what, n.getString("arg")));
    }

    // ---- one hero of yours

    /** The panel for a commander who isn't you: orders and his powers. */
    public static void hero(ServerPlayerEntity p, NbtCompound n) {
        WarriorEntity h = null;
        String unit = n.getString("unit");
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && p.getUuid().equals(r.owner) && r.ebp.equals(unit) && r.live instanceof WarriorEntity w && w.isAlive() && w.getWorld() == p.getWorld() && (h == null || w.squaredDistanceTo(p) < h.squaredDistanceTo(p))) h = w;
        if (h == null) { p.sendMessage(Text.literal("He is too far away to hear you.").formatted(Formatting.YELLOW), true); return; }
        Census.Rec me = Census.get(h.getUuid());
        String what = n.getString("what"), said = "";
        if (me != null) switch (what) {
            case "follow", "hold", "look", "join", "leave" -> { gg.dowcraft.apoc.world.Muster.order(p, what, new ArrayList<>(List.of(new ArrayList<>(List.of(me))))); said = what.equals("look") ? "On his way." : "Yes."; }
            case "become" -> { Become.take(p, h); return; }
            case "rear" -> said = Leaders.rear(h.getUuid()) ? "He stays behind his men." : "He fights at the front.";
            case "cast" -> said = Cast.bid(p, h, n.getString("arg"));
            default -> {}
        }
        NbtCompound o = new NbtCompound();
        o.putString("t", "hero");
        o.putString("unit", unit);
        o.putString("name", h.getName().getString());
        o.putString("said", said);
        o.putInt("hp", Math.round(h.getHealth()));
        o.putInt("max", Math.round(h.getMaxHealth()));
        o.putInt("away", (int) h.distanceTo(p));
        o.putBoolean("with", me != null && Leaders.joined(me));
        o.putBoolean("rear", Leaders.stays(h.getUuid()));
        o.put("l", Cast.powers(p, h));
        PlanNet.send(p, o);
    }

    // ---- saving

    public static NbtList write() {
        NbtList l = new NbtList();
        for (Coming c : coming) { NbtCompound n = new NbtCompound(); n.putUuid("o", c.owner); n.putInt("s", c.squad); n.putInt("l", c.left); n.putInt("r", c.req); n.putInt("p", c.pow); n.putString("w", c.lead); l.add(n); }
        return l;
    }
    public static void read(NbtList l) {
        coming.clear();
        for (int i = 0; i < l.size(); i++) { NbtCompound n = l.getCompound(i); Coming c = new Coming(); c.owner = n.getUuid("o"); c.squad = n.getInt("s"); c.left = n.getInt("l"); c.req = n.getInt("r"); c.pow = n.getInt("p"); c.lead = n.getString("w"); coming.add(c); }
    }
}
