package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

/** The army panel's side of the server: who you have, and orders for the squads you picked. */
public final class Muster {
    private Muster() {}

    static String key(Census.Rec r) { return r.kind == Census.Kind.WARRIOR && r.squad > 0 ? "s" + r.squad : r.id.toString(); }

    static Map<String, List<Census.Rec>> squads(ServerPlayerEntity p) {
        Map<String, List<Census.Rec>> m = new LinkedHashMap<>();
        for (Census.Rec r : Census.all()) if ((r.kind == Census.Kind.WARRIOR || r.kind == Census.Kind.VEHICLE) && p.getUuid().equals(r.owner)) m.computeIfAbsent(key(r), k -> new ArrayList<>()).add(r);
        return m;
    }

    public static void tell(ServerPlayerEntity p) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "army");
        NbtList l = new NbtList();
        for (var e : squads(p).entrySet()) {
            List<Census.Rec> q = e.getValue();
            Census.Rec lead = q.stream().filter(r -> r.live != null && !r.leader).findFirst().orElse(q.stream().filter(r -> r.live != null).findFirst().orElse(q.get(0)));
            NbtCompound s = new NbtCompound();
            s.putString("k", e.getKey());
            String name = lead.live instanceof WarriorEntity m && m.role() != null ? m.role().name() : lead.live instanceof VehicleEntity v ? v.getName().getString() : name(lead.ebp);
            s.putString("name", name);
            s.putInt("n", q.size());
            double hp = 0, max = 0;
            boolean fight = false, move = false;
            for (Census.Rec r : q) {
                hp += r.live == null ? r.hp : r.live.getHealth();
                max += r.live == null ? r.maxHp : r.live.getMaxHealth();
                if (r.live instanceof net.minecraft.entity.mob.MobEntity m) {
                    fight |= m.getTarget() != null && m.getTarget().isAlive();
                    move |= !m.getNavigation().isIdle() || Mapped.marching(r.id);
                }
            }
            s.putFloat("hp", (float) (max <= 0 ? 1 : hp / max));
            double x = lead.live == null ? lead.x : lead.live.getX(), z = lead.live == null ? lead.z : lead.live.getZ();
            s.putInt("d", (int) Math.hypot(x - p.getX(), z - p.getZ()));
            s.putFloat("way", (float) Math.toDegrees(Math.atan2(-(x - p.getX()), z - p.getZ())));
            if (lead.live instanceof VehicleEntity v && gg.dowcraft.apoc.kit.Hold.room(v.row().ebps()) > 0) { s.putString("name", name + " (" + gg.dowcraft.apoc.kit.Hold.used(v) + "/" + gg.dowcraft.apoc.kit.Hold.room(v) + " aboard" + (((gg.dowcraft.apoc.kit.Hold.Bay) v).apoc$chests() > 0 ? ", " + ((gg.dowcraft.apoc.kit.Hold.Bay) v).apoc$chests() + " chests" : "") + ")"); s.putBoolean("bay", true); }
            List<Census.Rec> chiefs = gg.dowcraft.apoc.kit.Leaders.of(lead);
            if (!chiefs.isEmpty()) s.putString("name", s.getString("name") + " + " + (chiefs.get(0).live instanceof WarriorEntity m && m.role() != null ? m.role().name() : name(chiefs.get(0).ebp)) + (chiefs.size() > 1 ? " and " + (chiefs.size() - 1) + " more" : ""));
            else if (gg.dowcraft.apoc.kit.Leaders.joined(lead)) s.putString("name", s.getString("name") + " (in a squad)");
            s.putBoolean("tank", lead.kind == Census.Kind.VEHICLE);
            s.putString("does", lead.live == null ? "Far away" : fight ? "Fighting" : move ? "Moving" : "Waiting");
            l.add(s);
        }
        n.put("l", l);
        PlanNet.send(p, n);
    }

    private static String name(String ebp) {
        String s = ebp.replaceFirst("^[a-z]+_(squad_)?", "").replace('_', ' ').strip();
        StringBuilder b = new StringBuilder();
        for (String x : s.split(" ")) if (!x.isEmpty()) b.append(b.isEmpty() ? "" : " ").append(Character.toUpperCase(x.charAt(0))).append(x.substring(1));
        return b.isEmpty() ? "Squad" : b.toString();
    }

    static List<List<Census.Rec>> pick(ServerPlayerEntity p, NbtCompound n) {
        Set<String> want = new HashSet<>();
        for (NbtElement e : n.getList("k", NbtElement.STRING_TYPE)) want.add(e.asString());
        List<List<Census.Rec>> l = new ArrayList<>();
        squads(p).forEach((k, v) -> { if (want.contains(k)) l.add(v); });
        return l;
    }

    public static void act(ServerPlayerEntity p, NbtCompound n) {
        Set<String> want = new HashSet<>();
        for (NbtElement e : n.getList("k", NbtElement.STRING_TYPE)) want.add(e.asString());
        List<List<Census.Rec>> l = new ArrayList<>();
        boolean near = n.getBoolean("near");
        squads(p).forEach((k, v) -> { if (want.contains(k) || near && Math.hypot(v.get(0).x - p.getX(), v.get(0).z - p.getZ()) < 48) l.add(v); });
        if (n.getString("what").equals("ascend")) { String r = gg.dowcraft.apoc.kit.Ascend.order(p, l); say(p, r, r.startsWith("The daemon")); tell(p); return; }
        if (n.getString("what").equals("mark")) { String r = Marks.look(p); say(p, r, !r.startsWith("No ") && !r.startsWith("That point is on")); return; }
        if (n.getString("what").equals("squad")) { for (var q : l) for (Census.Rec r : q) if (r.live instanceof WarriorEntity m) { gg.dowcraft.apoc.kit.Squads.open(p, m, ""); return; } say(p, l.isEmpty() ? "Pick a squad first." : "That squad is too far away.", false); return; }
        if (l.isEmpty()) { say(p, "Those troops are gone. Pick others in the army panel (J).", false); return; }
        order(p, n.getString("what"), l, n.getBoolean("later"), n.getInt("form"));
        tell(p);
    }

    public static void order(ServerPlayerEntity p, String what, List<List<Census.Rec>> l) { order(p, what, l, false, 0); }

    private static void order(ServerPlayerEntity p, String what, List<List<Census.Rec>> l, boolean later, int form) {
        // leaders go wherever the squad they are with goes
        if (!java.util.Set.of("join", "leave", "speak").contains(what)) { Map<String, List<Census.Rec>> all = squads(p); for (var q : new ArrayList<>(l)) for (Census.Rec r : gg.dowcraft.apoc.kit.Leaders.of(q.get(0))) { List<Census.Rec> x = all.get(key(r)); if (x != null && !l.contains(x)) l.add(x); } }
        if (!later && !java.util.Set.of("join", "leave", "speak", "arms").contains(what)) { Orders.drop(l); Marks.drop(l); }
        ServerWorld w = p.getServerWorld();
        int men = l.stream().mapToInt(List::size).sum();
        String many = men == 1 ? "1 unit" : men + " units";
        if (what.equals("speak")) { for (var q : l) for (Census.Rec r : q) if (r.live != null) { Speech.answer(r.live, "selection"); return; } return; }
        switch (what) {
            case "follow" -> {
                for (var q : l) for (Census.Rec r : q) {
                    Mapped.halt(r.id);
                    if (r.live instanceof WarriorEntity m) m.followMe();
                    else if (r.live instanceof VehicleEntity v) v.followMe();
                    else Mapped.send(w, r, p.getBlockPos());
                }
                say(p, many + ": following you.", true);
            }
            case "hold" -> {
                for (var q : l) for (Census.Rec r : q) {
                    Mapped.halt(r.id);
                    if (r.live instanceof WarriorEntity m) { m.clearFollow(); m.order(m.getBlockPos(), null); }
                    else if (r.live instanceof VehicleEntity v) { v.clearFollow(); v.order(v.getBlockPos(), null); }
                }
                say(p, many + ": holding here.", true);
            }
            case "scatter" -> {
                for (var q : l) for (Census.Rec r : q) { double a = w.random.nextDouble() * 6.28, d = 7 + w.random.nextInt(8); int x = (int) (r.x + Math.cos(a) * d), z = (int) (r.z + Math.sin(a) * d); if (w.isChunkLoaded(x >> 4, z >> 4)) Mapped.send(w, r, DowWorld.surface(w, x, z)); }
                say(p, many + ": spreading out.", true);
            }
            case "join" -> {
                List<Census.Rec> lead = new ArrayList<>();
                Census.Rec host = null;
                for (var q : l) if (gg.dowcraft.apoc.kit.Leaders.leads(q.get(0).sbp)) lead.addAll(q); else if (host == null && gg.dowcraft.apoc.kit.Leaders.takes(q.get(0).sbp)) host = q.get(0);
                int k = 0;
                for (Census.Rec x : lead) {
                    Census.Rec to = host;
                    if (to == null) to = squads(p).values().stream().map(q -> q.get(0)).filter(r -> gg.dowcraft.apoc.kit.Leaders.may(x, r)).min(Comparator.comparingDouble(r -> Math.hypot(r.x - x.x, r.z - x.z))).orElse(null);
                    if (gg.dowcraft.apoc.kit.Leaders.join(x, to)) k++;
                }
                say(p, lead.isEmpty() ? "Pick a leader too: a commander, Commissar, Priest, Librarian or the like." : k == 0 ? "No squad here can take him. Most squads take one leader." : k == 1 ? "He is with the squad now." : k + " leaders joined.", k > 0);
            }
            case "leave" -> {
                int k = 0;
                for (var q : l) { if (gg.dowcraft.apoc.kit.Leaders.leave(q.get(0))) k++; for (Census.Rec r : gg.dowcraft.apoc.kit.Leaders.of(q.get(0))) if (gg.dowcraft.apoc.kit.Leaders.leave(r)) k++; }
                say(p, k == 0 ? "No leader is with them." : "The leader is on his own again.", k > 0);
            }
            case "rally" -> {
                HitResult h = p.raycast(192, 1, false);
                if (h.getType() == HitResult.Type.MISS) { Orders.gather(p, null); say(p, "No rally point any more: new troops wait at their building.", true); }
                else { Orders.gather(p, BlockPos.ofFloored(h.getPos()).up()); say(p, "New troops will gather there. Look at the sky and press it again to end that.", true); }
            }
            case "warp" -> { String r = gg.dowcraft.apoc.kit.Warp.order(p, l); say(p, r, r.endsWith("teleporting.")); }
            case "arms" -> { String r = gg.dowcraft.apoc.kit.Arms.take(p, l); say(p, r, r.startsWith("You took") || r.startsWith("The squad")); }
            case "board" -> { String r = gg.dowcraft.apoc.kit.Hold.board(p, l); say(p, r, !r.startsWith("No")); }
            case "unload" -> {
                int n2 = 0;
                for (var q : l) for (Census.Rec r : q) if (r.live instanceof VehicleEntity v) n2 += gg.dowcraft.apoc.kit.Hold.unload(v, 1);
                say(p, n2 == 0 ? "Nobody is aboard." : n2 + " out.", n2 > 0);
            }
            default -> {
                BlockPos to = null;
                String where = "";
                if (what.equals("look") || what.equals("patrol")) {
                    HitResult h = p.raycast(192, 1, false);
                    if (h.getType() == HitResult.Type.MISS) { say(p, "Look at the ground where they should go.", false); return; }
                    to = BlockPos.ofFloored(h.getPos());
                    where = "on the way.";
                } else if (what.equals("base")) {
                    DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
                    if (c == null || c.hq == null) { say(p, "You have no Headquarters.", false); return; }
                    to = c.hq.add(12, 0, 12);
                    where = "going back to base.";
                } else if (what.equals("point")) {
                    int f = DowWorld.playerFaction(p);
                    BlockPos from = l.get(0).get(0).pos();
                    DowState.Point q = DowWorld.state(p.getServer()).points.stream().filter(x -> x.owner != f && !WorldMaker.planned(x.pos)).min(Comparator.comparingDouble(x -> Math.hypot(x.pos.getX() - from.getX(), x.pos.getZ() - from.getZ()))).orElse(null);
                    if (q == null) { say(p, "There is no known point left to take.", false); return; }
                    to = q.pos;
                    where = "taking the nearest point, " + (int) Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ()) + " blocks away.";
                } else if (what.equals("attack")) {
                    int f = DowWorld.playerFaction(p);
                    BlockPos from = l.get(0).get(0).pos();
                    Census.Rec q = Census.all().stream().filter(x -> x.owner == null && x.faction != f && x.faction >= 0 && x.kind != Census.Kind.WORKER && Math.hypot(x.x - from.getX(), x.z - from.getZ()) < 400).min(Comparator.comparingDouble(x -> Math.hypot(x.x - from.getX(), x.z - from.getZ()))).orElse(null);
                    if (q == null) { say(p, "No enemy within 400 blocks of them.", false); return; }
                    to = q.pos();
                    where = "attacking the nearest enemy, " + (int) Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ()) + " blocks away.";
                }
                if (to == null) return;
                if (what.equals("patrol")) { Orders.patrol(l, to); say(p, many + ": patrolling between here and there.", true); break; }
                if (later) { Orders.add(l, to); say(p, many + ": will go there afterwards.", true); break; }
                form(w, p, l, to, form);
                say(p, many + ": " + where, true);
            }
        }
    }

    /** 0 a line facing the way they go, 1 a block, 2 spread out so one shell doesn't get them all. */
    private static void form(ServerWorld w, ServerPlayerEntity p, List<List<Census.Rec>> l, BlockPos to, int form) {
        BlockPos from = l.get(0).get(0).pos();
        double a = Math.atan2(to.getZ() - from.getZ(), to.getX() - from.getX()), fx = Math.cos(a), fz = Math.sin(a);
        int all = l.stream().mapToInt(List::size).sum(), wide = form == 0 ? 12 : (int) Math.ceil(Math.sqrt(all));
        double gap = form == 2 ? 4.5 : 2;
        int i = 0;
        // tanks in front, then the squads in the order you picked them
        l.sort(Comparator.comparingInt(q -> q.get(0).kind == Census.Kind.VEHICLE ? 0 : 1));
        for (var q : l) for (Census.Rec r : q) {
            boolean tank = r.kind == Census.Kind.VEHICLE;
            double side = (i % wide - (Math.min(all, wide) - 1) / 2.0) * (tank ? gap * 2 : gap), back = i / wide * (tank ? gap * 2 : gap);
            int x = (int) Math.round(to.getX() - fz * side - fx * back), z = (int) Math.round(to.getZ() + fx * side - fz * back);
            BlockPos at = w.isChunkLoaded(x >> 4, z >> 4) ? DowWorld.surface(w, x, z) : new BlockPos(x, to.getY(), z);
            // indoors or under a cliff the surface is the wrong floor
            if (Math.abs(at.getY() - to.getY()) > 6) at = to;
            Mapped.send(w, r, at);
            i++;
        }
    }

    private static void say(ServerPlayerEntity p, String s, boolean good) { p.sendMessage(Text.literal(s).formatted(good ? Formatting.GREEN : Formatting.RED), true); }
}
