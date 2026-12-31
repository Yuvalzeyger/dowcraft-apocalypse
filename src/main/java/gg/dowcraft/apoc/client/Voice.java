package gg.dowcraft.apoc.client;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.dow.DowFiles;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.entity.Entity;

/** What a unit says: the speech folder in UA's own file for it, and inside it the folder UA's speech script picks for the event. */
public final class Voice {
    private static final Map<String, Optional<Sheets.VoiceRow>> rows = new HashMap<>();
    /** UA's folder names that are written in more than one way. */
    private static final Map<String, String[]> OTHERS = Map.ofEntries(Map.entry("capturing", new String[] {"capture", "strategic_point_capture", "move"}), Map.entry("capture", new String[] {"strategic_point_capture", "move"}), Map.entry("charge", new String[] {"attack"}), Map.entry("fighting", new String[] {"charge", "attack"}), Map.entry("hurt", new String[] {"under_fire", "morale"}), Map.entry("spotting", new String[] {"attack"}), Map.entry("run", new String[] {"move"}), Map.entry("jump", new String[] {"move"}), Map.entry("loadtransport", new String[] {"move"}), Map.entry("unloadtransport", new String[] {"move"}), Map.entry("morale", new String[] {"damage"}), Map.entry("morale_restored", new String[] {"selection"}), Map.entry("deepstrike", new String[] {"unit_complete"}), Map.entry("join", new String[] {"move"}), Map.entry("detach", new String[] {"move"}), Map.entry("ability", new String[] {"attack"}));

    private Voice() {}

    private static String ebps(Entity e) {
        if (e instanceof WarriorEntity w) { DowData.Role r = w.baseRole(); return r == null ? null : r.row().ebps(); }
        return e instanceof VehicleEntity v && v.row() != null ? v.row().ebps() : null;
    }

    public static Sheets.VoiceRow row(Entity e, Sheets.VoiceRow old) {
        return row(ebps(e), old);
    }

    private static Sheets.VoiceRow row(String b, Sheets.VoiceRow old) {
        if (b == null) return old;
        return rows.computeIfAbsent(b, k -> {
            byte[] raw = UaFiles.read(k);
            if (raw == null) return Optional.empty();
            Rgd r = Rgd.parse(raw);
            Object s = r.get("ui_ext", "speech_directory");
            if (!(s instanceof String d) || d.isBlank()) return Optional.empty();
            String f = "sound/" + d.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("/+$", "");
            int i = f.lastIndexOf('/');
            return Optional.of(new Sheets.VoiceRow(old == null ? k : old.id(), f, i < 0 ? "-" : f.substring(0, i) + "/shared"));
        }).orElse(old);
    }

    /** Test only: which units have no recorded lines, without playing anything. */
    static void audit() {
        for (String ev : new String[] {"selection", "move", "attack", "unit_complete"}) {
            int ok = 0;
            List<String> bad = new java.util.ArrayList<>();
            for (var x : Sheets.ROLES) {
                Sheets.VoiceRow r = row(x.ebps(), null);
                if (r != null && (!DowFiles.list(r.folder() + "/" + ev).isEmpty() || !DowFiles.list(r.fallback() + "/" + ev).isEmpty())) ok++; else bad.add(x.id() + (r == null ? "(no folder)" : ""));
            }
            gg.dowcraft.apoc.Apocalypse.LOG.info("[voice] {}: {} of {} units; without: {}", ev, ok, Sheets.ROLES.size(), bad);
        }
    }

    /** The folder for one event; an ability has its own when UA recorded one for it. */
    public static String folder(Entity e, String event, String mods) {
        if (event.equals("fighting") && ThreadLocalRandom.current().nextInt(4) == 0) return "charge";
        if (event.equals("capturing")) return "strategic_point_capture";
        if (!event.startsWith("ability/")) return mods != null ? mods : event;
        Sheets.VoiceRow r = row(e, null);
        String best = "ability";
        if (r == null) return best;
        int most = 0;
        for (String f : UaFiles.folders(r.folder() + "/ability")) {
            int n = 0;
            for (String w : f.split("_")) if (w.length() > 3 && event.contains(w)) n++;
            if (n > most) { most = n; best = "ability/" + f; }
        }
        return best;
    }

    public static List<String> others(Entity e, String event) {
        Sheets.VoiceRow r = row(e, null);
        String[] o = OTHERS.get(event.startsWith("ability/") ? "ability" : event);
        if (r == null) return List.of();
        String ev = event.startsWith("ability/") ? "ability" : event;
        // the race's shared folder first (spotting and under fire only live there), then the nearest thing this unit has
        List<String> own = DowFiles.list(r.fallback() + "/" + ev);
        if (!own.isEmpty()) return own;
        if (o != null) for (String d : new String[] {r.folder(), r.fallback()}) for (String s : o) {
            List<String> l = DowFiles.list(d + "/" + s);
            if (!l.isEmpty()) return l;
        }
        return List.of();
    }
}
