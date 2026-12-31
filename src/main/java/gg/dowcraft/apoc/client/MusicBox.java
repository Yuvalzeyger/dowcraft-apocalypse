package gg.dowcraft.apoc.client;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.client.DowCraftClient;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;

/** Chooses what to play: your race's songs and UA's own, with battle music when a fight breaks out near you. */
public final class MusicBox {
    private static final String[] BATTLE = {"battle_ingame_01", "music_msd3_perc", "music_mso2", "music_apocalypse_main", "music_apocalypse_main_skirmish", "warhammer_xp_battle_bg", "music_survival", "torrents_of_wrath", "music_tank_march"};
    private static final String[] COMMON = {"music_apocalypse_ambient", "ambient_ingame_01", "ambient_ingame_02", "ambient_ingame_04", "uamod_music1", "uamod_music2", "uamod_music3", "uamod_music4", "uamod_music5", "uamod_music6", "uamod_music7", "uamod_music8", "uamod_music9", "uamod_music10", "uamod_music11", "uamod_music12"};
    private static final Map<Integer, List<String>> race = new HashMap<>();
    private static final Deque<String> last = new ArrayDeque<>();
    private static final Random rnd = new Random();
    private static long foughtAt, checked;

    private MusicBox() {}

    /** UA lists each race's songs in its "Race-Specific Themes" rule. */
    private static List<String> own(int faction) {
        return race.computeIfAbsent(faction, f -> {
            List<String> l = new ArrayList<>();
            String src = UaFiles.source("scar/winconditions/zzz_musicaddon_race_themed_music.scar");
            if (src != null) {
                Matcher m = Pattern.compile("t_music_" + Blueprints.race(f) + "\\s*=\\s*\\{(.*?)\\}", Pattern.DOTALL).matcher(src);
                if (m.find()) {
                    Matcher s = Pattern.compile("\"([^\"]+)\"").matcher(m.group(1));
                    while (s.find()) l.add(s.group(1));
                }
            }
            l.removeIf(x -> file(x) == null);
            return l;
        });
    }

    public static String file(String track) {
        String n = track.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (n.startsWith("sound/")) n = n.substring(6);
        if (n.startsWith("music/")) n = n.substring(6);
        if (n.endsWith(".fda")) n = n.substring(0, n.length() - 4);
        String p = "sound/music/" + n + ".fda";
        return UaFiles.exists(p) ? p : null;
    }

    /** A song for the mod's "race.theme", or null to leave its choice alone. */
    public static String pick(String id) {
        if (!id.endsWith(".theme")) return null;
        List<String> l = new ArrayList<>();
        if (fighting()) for (String s : BATTLE) l.add(s);
        else {
            l.addAll(ApocClient.tracks);
            if (l.isEmpty()) { l.addAll(own(DowCraftClient.myFaction)); l.addAll(own(DowCraftClient.myFaction)); for (String s : COMMON) l.add(s); }
        }
        List<String> files = new ArrayList<>();
        for (String s : l) { String f = file(s); if (f != null) files.add(f); }
        List<String> fresh = new ArrayList<>(files);
        fresh.removeAll(last);
        if (fresh.isEmpty()) fresh = files;
        if (fresh.isEmpty()) return null;
        String f = fresh.get(rnd.nextInt(fresh.size()));
        last.addLast(f);
        while (last.size() > 5) last.removeFirst();
        if (Boolean.getBoolean("apoc.shots")) gg.dowcraft.apoc.Apocalypse.LOG.info("[music] {} because {}", f, fighting() ? "a fight" : "at home");
        return f;
    }

    private static long atBase, cutAt;

    /** Dawn of War's music belongs to your base and to battles with other armies. Out in the world, Minecraft's own plays. */
    public static boolean ours() { return fighting() || System.currentTimeMillis() - atBase < 90000; }

    /** Once a second: is one of your buildings close? */
    public static void look(MinecraftClient c) {
        if (c.player == null || c.world == null || c.player.age % 20 != 0) return;
        for (StructureEntity s : c.world.getEntitiesByClass(StructureEntity.class, c.player.getBoundingBox().expand(72, 48, 72), x -> x.faction() == DowCraftClient.myFaction && x.playerSide() && !x.isWall())) { atBase = System.currentTimeMillis(); return; }
    }

    public static boolean fighting() { return System.currentTimeMillis() - foughtAt < 45000; }

    /** Looks once a second. True at the moment a real fight starts. */
    public static boolean startsFight(MinecraftClient c) {
        long now = System.currentTimeMillis();
        if (now - checked < 1000 || c.player == null || c.world == null) return false;
        checked = now;
        int foes = 0;
        for (LivingEntity e : c.world.getEntitiesByClass(LivingEntity.class, c.player.getBoundingBox().expand(36), x -> true)) {
            if (e instanceof net.minecraft.entity.LivingEntity && e.getType() == net.minecraft.entity.EntityType.PLAYER) continue;
            if (e instanceof WarriorEntity w && w.faction() != DowCraftClient.myFaction && w.age - w.lastShot() < 200 && w.lastShot() > 0) foes++;
            else if (e instanceof WarriorEntity w && w.faction() != DowCraftClient.myFaction && w.hurtTime > 0) foes++;
            else if (e instanceof VehicleEntity v && v.faction() != DowCraftClient.myFaction) foes += 2;
            else if (e instanceof StructureEntity s && s.faction() == DowCraftClient.myFaction && s.hurtTime > 0) foes += 3;
        }
        if (c.player.hurtTime > 0) foes += 2;
        if (foes < 4) return false;
        boolean fresh = !fighting() && now - cutAt > 120000;
        if (fresh) cutAt = now;
        foughtAt = now;
        return fresh;
    }

    static List<Sheets.MusicRow> rows() { return Sheets.MUSIC; }
}
