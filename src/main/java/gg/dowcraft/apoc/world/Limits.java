package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Tech;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** UA's "only one of these", and units that take each other's place: a captain, or the same captain in Terminator armour. */
public final class Limits {
    private Limits() {}

    /** Why this unit can't be trained now, or null. The owner is null for a computer army. */
    public static String refuse(UUID owner, int faction, String ebps, Set<String> tech) {
        for (String id : UaUnits.replacedBy(ebps)) {
            Tech.Item i = Tech.get(id) != null ? Tech.get(id) : Tech.named(Blueprints.base(id));
            if (i != null && tech.contains(i.id())) return "Replaced by a stronger one since " + i.name() + ".";
        }
        String me = Blueprints.base(ebps);
        for (UaUnits.Limit l : UaUnits.limits(ebps)) {
            boolean swap = l.most() <= 1;
            // plain numbers belong to the army limits; one captain instead of the other always holds
            if (!swap && !Match.settings().on(WorldOption.ARMY_CAP)) continue;
            if (count(owner, faction, l.with()) < Math.max(1, l.most())) continue;
            if (l.most() == 0) return "Not while you have the other one.";
            return l.with().stream().allMatch(me::equals) ? "You can have " + l.most() + " of these." : l.most() == 1 ? "You already have one of this kind. Only one at a time." : "You can have " + l.most() + " of this kind.";
        }
        return null;
    }

    /** Why there can't be another building of this kind, or null. */
    public static String building(UUID owner, int faction, Sheets.PartRow row) {
        if (!Match.settings().on(WorldOption.ARMY_CAP)) return null;
        String me = Blueprints.base(row.ebps());
        int have = -1;
        for (UaUnits.Limit l : UaUnits.limits(row.ebps())) {
            if (have < 0) have = stand(owner, faction, Set.of(me));
            // so many for each Headquarters
            int most = l.with().contains(me) ? l.most() : l.most() * Math.max(1, stand(owner, faction, l.with()));
            if (have >= most) return "You can have " + most + " of these" + (l.with().contains(me) ? "." : ". Another " + name(l.with()) + " gives room for " + l.most() + " more.");
        }
        return null;
    }

    private static String name(Set<String> ebp) {
        for (Sheets.PartRow p : Sheets.PARTS) if (ebp.contains(Blueprints.base(p.ebps()))) { String n = UaUnits.nameOf(p.ebps()); return n.isEmpty() ? "Headquarters" : n; }
        return "Headquarters";
    }

    private static boolean mine(Census.Rec r, UUID owner, int faction) { return owner == null ? r.owner == null && r.faction == faction : owner.equals(r.owner); }

    private static int stand(UUID owner, int faction, Set<String> what) {
        int n = 0;
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && what.contains(r.ebp) && mine(r, owner, faction)) n++;
        return n;
    }

    /** Squads alive or on their way out of a building. */
    private static int count(UUID owner, int faction, Set<String> what) {
        Set<Integer> squads = new HashSet<>();
        int n = Training.waiting(owner, faction, what);
        for (Census.Rec r : Census.all()) if (r.kind != Census.Kind.BUILDING && r.kind != Census.Kind.WORKER && !r.leader && what.contains(r.ebp) && mine(r, owner, faction) && (r.squad <= 0 || squads.add(r.squad))) n++;
        return n;
    }

    /** For the tests and the codex. */
    public static List<UaUnits.Limit> of(String ebps) { return UaUnits.limits(ebps); }
}
