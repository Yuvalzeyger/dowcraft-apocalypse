package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import gg.dowcraft.apoc.files.Ability;
import gg.dowcraft.apoc.kit.Buffs;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.world.Match;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.*;

/** Every ability a commander can press, used once on a dummy: did it hurt, did it change anybody, and which of UA's effects does the mod not have. -Dapoc.mode=press */
final class Press {
    private Press() {}

    private record Case(Sheets.RoleRow r, Ability a, int f) {}
    private static final class Live { boolean sawFoe, sawPal, sawMe; Case c; WarriorEntity me, pal; LivingEntity foe; float foeHp, palHp, meHp; double heart; long due; String armour; }
    private static List<Case> todo;
    private static final List<Live> live = new ArrayList<>();
    private static int at, done, dead, weak, gaps;
    private static final Map<String, Integer> missing = new TreeMap<>();

    private static void log(String s, Object... o) { Play.log("PRESS " + s, o); }

    private static WarriorEntity man(ServerWorld w, Sheets.RoleRow r, int f, UUID owner, double x, double y, double z) {
        WarriorEntity e = DowCraft.WARRIOR.create(w);
        e.refreshPositionAndAngles(x, y, z, 0, 0);
        e.setup(f, 0, DowData.localSlot(r), owner);
        e.setAiDisabled(true);
        w.spawnEntity(e);
        return e;
    }

    private static int side(String id) { for (int k = 0; k < Sheets.FACTIONS.size(); k++) if (Sheets.FACTIONS.get(k).id().equals(id)) return k; return 0; }
    private static Sheets.RoleRow plain(int f) { for (Sheets.RoleRow r : Sheets.ROLES) if (side(r.faction()) == f && !r.tier().equals("commander")) return r; return null; }

    /** The ability and everything it sets off. */
    private static List<Ability> chain(Ability a) {
        List<Ability> l = new ArrayList<>();
        for (Ability x = a; x != null && !l.contains(x) && l.size() < 12; x = x.child().isEmpty() ? null : Ability.get(x.child())) l.add(x);
        return l;
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        if (c == null || c.hq == null) return;
        ServerWorld w = p.getServerWorld();
        if (t == 5) {
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            todo = new ArrayList<>();
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.tier().equals("commander")) for (Ability a : Ability.active(r.ebps())) if (a.name().toLowerCase().contains(System.getProperty("apoc.only", "").toLowerCase())) todo.add(new Case(r, a, side(r.faction())));
            log("commanders' pressed abilities to try: {}", todo.size());
        }
        if (todo == null || t < 10) return;
        long now = w.getTime();
        for (Live l : live) for (Ability x : chain(l.c.a)) { l.sawFoe |= Buffs.from(l.foe.getUuid(), x.id()); l.sawPal |= Buffs.from(l.pal.getUuid(), x.id()); l.sawMe |= Buffs.from(l.me.getUuid(), x.id()); }
        for (Iterator<Live> it = live.iterator(); it.hasNext(); ) {
            Live l = it.next();
            if (now < l.due) continue;
            it.remove();
            Ability a = l.c.a;
            List<Ability> ch = chain(a);
            boolean wantHurt = ch.stream().anyMatch(x -> x.most() > 0), spawns = ch.stream().anyMatch(x -> !x.spawns().isEmpty());
            Set<String> types = new TreeSet<>(), lost = new TreeSet<>();
            for (Ability x : ch) for (Ability.Change g : x.changes()) if (!g.type().endsWith("_event")) { types.add(g.type()); if (!Match.works(g.type())) lost.add(g.type()); }
            float hurt = l.foe.isAlive() ? l.foeHp - l.foe.getHealth() : l.foeHp, palHurt = l.pal.isAlive() ? l.palHp - l.pal.getHealth() : l.palHp;
            boolean buffFoe = l.sawFoe, buffPal = l.sawPal, buffMe = l.sawMe;
            for (Ability x : ch) { buffFoe |= Buffs.from(l.foe.getUuid(), x.id()); buffPal |= Buffs.from(l.pal.getUuid(), x.id()); buffMe |= Buffs.from(l.me.getUuid(), x.id()); }
            if (Math.abs(hurt) < 1f) hurt = 0; if (Math.abs(palHurt) < 1f) palHurt = 0;
            boolean shaken = l.foe instanceof WarriorEntity fw && gg.dowcraft.apoc.world.Morale.left(fw) < l.heart - 0.01;
            boolean misfit = !a.only().isEmpty() && !a.only().contains(l.armour) && !a.kind();
            boolean toggle = a.act().equals("toggled");
            boolean nothing = !toggle && !misfit && !shaken && hurt <= 0 && palHurt == 0 && !buffFoe && !buffPal && !buffMe && !spawns;
            boolean noHurt = !misfit && wantHurt && hurt <= 0 && !a.kind();
            if (nothing) dead++; else if (noHurt) weak++;
            if (!lost.isEmpty()) gaps++;
            for (String x : lost) missing.merge(x, 1, Integer::sum);
            done++;
            log((misfit ? "(no dummy of the kind it works on) " : "") + (shaken ? "(shook the foe's morale) " : "") + "{}{} | {} | {} r{} on {} | UA damage {}-{} lasts {} s recharge {} s | foe -{}{} | changes on: {}{}{}{}{}{}", nothing ? "!! NOTHING " : noHurt ? "!! NO DAMAGE " : "", l.c.r.id(), a.name(), a.act(), a.radius(), a.filter(),
                (int) a.least(), (int) a.most(), a.duration(), a.recharge(), String.format("%.1f", hurt), l.foe.isAlive() ? "" : " dead", buffFoe ? "foe " : "", buffPal ? "friend " : "", buffMe ? "himself " : "", !buffFoe && !buffPal && !buffMe ? "nobody" : "",
                spawns ? " | leaves something behind" : "", (lost.isEmpty() ? "" : " | UA EFFECTS THE MOD LACKS: " + lost) + (nothing || noHurt ? " | WHY? foe armour " + l.armour + " only " + a.only() + " chain " + ch.stream().map(Ability::id).toList() + " types " + types + " pierce " + a.pierce().size() + " shot " + a.shot() + " spawns " + a.spawns() : ""));
            if (a.changes().stream().anyMatch(g2 -> g2.type().equals("health_resurrect_modifier"))) log("bodies on the field after {}: {} | soldiers standing near him {}", a.name(), gg.dowcraft.apoc.world.Bodies.count(), w.getEntitiesByClass(WarriorEntity.class, l.me.getBoundingBox().expand(8), x -> x.isAlive() && x != l.me && x != l.foe).size());
            l.me.discard(); l.foe.discard(); l.pal.discard();
        }
        if (live.isEmpty() && at < todo.size()) {
            Cast.clear();
            for (int k = 0; k < 12 && at < todo.size(); k++, at++) {
                Case q = todo.get(at);
                Sheets.RoleRow foeRow = plain((q.f + 1) % Sheets.FACTIONS.size()), palRow = plain(q.f);
                if (foeRow == null || palRow == null) { log("!! no dummy for {}", q.r.id()); continue; }
                double x = c.hq.getX() - 70 + k % 4 * 45, y = c.hq.getY() + 1, z = c.hq.getZ() - 60 + k / 4 * 45 + (k / 4 >= 1 ? 30 : 0);
                Live l = new Live();
                l.c = q;
                l.me = man(w, q.r, q.f, p.getUuid(), x, y, z);
                int g = (q.f + 1) % Sheets.FACTIONS.size();
                l.foe = man(w, foeRow, g, null, x + 3, y, z);
                l.armour = gg.dowcraft.apoc.world.Scale.armourOf(l.foe);
                if (!q.a.only().isEmpty() && !q.a.only().contains(l.armour) && !q.a.kind()) {
                    // it only works on machines: give it one
                    for (Sheets.VehicleRow v : Sheets.VEHICLES) if (side(v.faction()) == g && !gg.dowcraft.apoc.world.Heavy.superheavy(v.ebps())) {
                        gg.dowcraft.entity.VehicleEntity car = DowCraft.VEHICLE.create(w); car.refreshPositionAndAngles(x + 4, y, z, 0, 0); car.setup(v.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, null); car.setAiDisabled(true); w.spawnEntity(car);
                        String ar = gg.dowcraft.apoc.world.Scale.armourOf(car);
                        if (q.a.only().contains(ar)) { l.foe.discard(); l.foe = car; l.armour = ar; break; }
                        car.discard();
                    }
                }
                if (l.foe instanceof WarriorEntity fw) l.heart = gg.dowcraft.apoc.world.Morale.left(fw);
                l.pal = man(w, palRow, q.f, p.getUuid(), x - 3, y, z);
                l.me.setHealth(Math.max(1, l.me.getMaxHealth() * 0.5f)); l.pal.setHealth(Math.max(1, l.pal.getMaxHealth() * 0.5f));
                l.foeHp = l.foe.getHealth(); l.palHp = l.pal.getHealth(); l.meHp = l.me.getHealth();
                boolean raises = q.a.changes().stream().anyMatch(g2 -> g2.type().equals("health_resurrect_modifier"));
                if (raises) { l.pal.kill(); log("bodies on the field before {}: {}", q.a.name(), gg.dowcraft.apoc.world.Bodies.count()); }
                LivingEntity target = q.a.kind() ? l.me : l.foe;
                if (!raises && q.a.kind()) target = l.pal;
                Vec3d spot = q.a.aimed() || q.a.ground() ? target.getPos() : null;
                try { Cast.start(l.me, q.a, q.a.self() ? l.me : target, spot, q.f); } catch (RuntimeException e) { log("!! CRASH {} {} {}", q.r.id(), q.a.name(), e.toString()); }
                float wait = 0; for (Ability y2 : chain(q.a)) wait += y2.delay();
                l.due = now + 40 + (long) (Math.min(14, wait + Math.min(4, q.a.duration())) * 20);
                live.add(l);
            }
        }
        if (live.isEmpty() && at >= todo.size() && done >= 0) {
            log("SUMMARY tried {} | nothing happened {} | should hurt but did not {} | have UA effects the mod lacks {}", done, dead, weak, gaps);
            log("SUMMARY lacking effect types: {}", missing);
            done = -1;
        }
    }
}
