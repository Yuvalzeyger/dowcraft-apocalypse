package gg.dowcraft.apoc.files;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.world.Scale;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.loader.api.FabricLoader;

/** Whom you can start as: UA's own commander of the race, or one of its early soldiers. Units that are too strong for the first minute are left out. */
public final class Starters {
    /** A choice inside a race: which god, which kind of marines. */
    public record Kind(String id, String name, String tip) {}

    private static final Map<String, String> LEAD = Map.ofEntries(Map.entry("space_marines", "force_commander"), Map.entry("chaos", "chaos_lord"), Map.entry("orks", "ork_warboss"), Map.entry("eldar", "eldar_farseer"), Map.entry("guard", "guard_leaders_captain"), Map.entry("necrons", "necron_lord"),
        Map.entry("tau", "tau_commander"), Map.entry("sisters", "sisters_canoness"), Map.entry("dark_eldar", "dark_eldar_leader_archon"), Map.entry("inquisition", "inquisition_inquisitor_lord"), Map.entry("tyranids", "tyranids_hive_tyrant"));
    private static final Map<String, List<Kind>> KINDS = Map.of(
        "space_marines", List.of(new Kind("codex", "Space Marine Chapter", "Tactical Marines, Scouts, Assault and Devastator squads."), new Kind("lotd", "Legion of the Damned", "Burning ghosts in black armour, led by their own commander.")),
        "chaos", List.of(new Kind("undivided", "Chaos Undivided", "All gods, no favourite."), new Kind("khorne", "Khorne", "Blood and close combat: Berserkers."), new Kind("nurgle", "Nurgle", "Disease and toughness: Plague Marines."), new Kind("slaanesh", "Slaanesh", "Speed and noise: Noise Marines."), new Kind("tzeentch", "Tzeentch", "Sorcery: Rubric Marines and Horrors.")),
        "daemons", List.of(new Kind("khorne", "Khorne", "Bloodletters and Flesh Hounds."), new Kind("nurgle", "Nurgle", "Plaguebearers and Nurglings."), new Kind("slaanesh", "Slaanesh", "Daemonettes and Fiends."), new Kind("tzeentch", "Tzeentch", "Horrors and Screamers.")));
    private static final Map<String, String> GOD = Map.of("khorne", "khorne|bloodletter|flesh_hound|raptor", "nurgle", "nurgle|plague|nurgling", "slaanesh", "slaanesh|noise|daemonette|fiend", "tzeentch", "tzeentch|rubric|horror|screamer|sorcerer");
    private Starters() {}

    public static List<Kind> kinds(String race) { return KINDS.getOrDefault(race, List.of()); }

    /** The one commander a new game begins with. */
    public static String leader(String race, String kind) {
        String s = race.equals("daemons") ? "daemon_" + kind + "_herald" : kind.equals("lotd") ? "force_commander_lotd" : LEAD.getOrDefault(race, "");
        // UA gives every god his own Chaos Lord
        if (race.equals("chaos")) for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals("chaos.chaos_lord_" + kind)) return r.id();
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals(race + "." + s)) return r.id();
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race) && r.tier().equals("commander")) return r.id();
        return "";
    }

    /** Too much for the first minute of a war, judged by UA's own needs: a late tier, relics, or the body of a monster. */
    private static boolean strong(Sheets.RoleRow r) {
        String b = Blueprints.base(r.ebps());
        if (b.matches(".*(_sp|_illusion|_spam|_seed|_support|_deathstrike|terminator|obliterator|grey_knight.*(paladin|terminator)|carnifex|trygon|woth|avatar|angel|saint|_primarch|greater|guo|keeper|lord_of|thirster|prince|riptide|titan|banner_bearer|icon_bearer|drone|skull|spore|assassin|_xv1.*|_xv89.*|_xv9_.*|vox|medic|broodlord|swarmlord|warp_spawn|laughing_god|lychguard|chapter_master|saturnine|exalted|astropath|exorcist|servo.*).*")) return true;
        if (gg.dowcraft.apoc.tech.Gear.RELICS.getOrDefault(b, 0) > 0) return true;
        return UaUnits.tierOf(r.ebps()) > 2 || Scale.health(r.ebps()) > 4 * Scale.health("ebps/races/space_marines/troops/space_marine_tactical.rgd") && Scale.health(r.ebps()) > 90;
    }

    private static final Set<String> never = new java.util.HashSet<>(), always = new java.util.HashSet<>();
    private static long banRead = -1;
    private static long banAsked;

    /** config/dowcraft-apocalypse-start.json: {"never": ["race.unit"], "always": ["race.unit"]}. Read again whenever it changes. */
    private static synchronized void ban() {
        long now = System.currentTimeMillis();
        if (now - banAsked < 1000) return;
        banAsked = now;
        Path f = FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-start.json");
        try {
            if (!Files.exists(f)) { never.clear(); always.clear(); banRead = -1; return; }
            long at = Files.getLastModifiedTime(f).toMillis();
            if (at == banRead) return;
            banRead = at;
            never.clear(); always.clear();
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            if (o.has("never")) o.getAsJsonArray("never").forEach(e -> never.add(e.getAsString()));
            if (o.has("always")) o.getAsJsonArray("always").forEach(e -> always.add(e.getAsString()));
        } catch (java.io.IOException | RuntimeException e) { Apocalypse.LOG.warn("Could not read {}", f, e); }
    }

    public static boolean banned(Sheets.RoleRow r) {
        // the Inquisition has its own Grey Knights
        if (gg.dowcraft.apoc.world.Match.gone(r.ebps())) return true;
        ban();
        return never.contains(r.id()) || !always.contains(r.id()) && strong(r);
    }

    /** Slots of the faction's roles: the commander first, then its soldiers. With all, also those on the ban list. */
    public static List<Integer> slots(DowData.Faction f, String kind, boolean all) {
        String race = f.row().id().replaceAll("_2$|2$", ""), lead = leader(race, kind);
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < f.roles().size(); i++) if (f.roles().get(i).row().id().equals(lead)) l.add(i);
        for (int i = 0; i < f.roles().size(); i++) {
            Sheets.RoleRow r = f.roles().get(i).row();
            if (r.tier().equals("commander") || r.tier().equals("boss") || r.tier().equals("support") || r.tier().equals("leader") || Blueprints.base(r.ebps()).matches(".*(corpse|_lord_|warlock_attachable).*") || !fits(race, kind, Blueprints.base(r.ebps()))) continue;
            if (all || !banned(r)) l.add(i);
        }
        return l;
    }

    private static boolean fits(String race, String kind, String b) {
        if (race.equals("chaos") || race.equals("daemons")) {
            if (kind.equals("undivided")) return true;
            for (var g : GOD.entrySet()) if (!g.getKey().equals(kind) && b.matches(".*(" + g.getValue() + ").*")) return false;
            return race.equals("chaos") || b.matches(".*(" + GOD.get(kind) + "|fury).*");
        }
        return !race.equals("space_marines") || !kind.equals("lotd") || b.matches(".*(tactical|assault|devastator|veteran).*");
    }

    /** Who starts as a plain soldier leads his squad: UA's sergeant, champion or exarch of that unit. */
    public static int sergeant(DowData.Faction f, int slot) {
        if (slot < 0 || slot >= f.roles().size()) return slot;
        Sheets.RoleRow r = f.roles().get(slot).row();
        List<UaUnits.Lead> l = r.tier().equals("commander") ? List.of() : UaUnits.leads(r.ebps());
        if (!l.isEmpty()) for (int i = 0; i < f.roles().size(); i++) if (Blueprints.base(f.roles().get(i).row().ebps()).equals(UaUnits.chief(l).base())) return i;
        return slot;
    }

    /** May this slot be chosen at all? The server asks this too. */
    public static boolean ok(DowData.Faction f, int slot) {
        String race = f.row().id();
        List<Kind> k = kinds(race);
        if (k.isEmpty()) return slots(f, "", false).contains(slot);
        for (Kind x : k) if (slots(f, x.id(), false).contains(slot)) return true;
        return false;
    }
}
