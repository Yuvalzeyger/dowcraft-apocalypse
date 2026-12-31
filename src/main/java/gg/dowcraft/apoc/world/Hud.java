package gg.dowcraft.apoc.world;

import gg.dowcraft.net.Payloads;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** What the rules show: the list of goals and scores at the side of the screen, messages and titles. */
public final class Hud {
    public record Goal(String text, int state) {}

    private static final Map<String, String> lines = new LinkedHashMap<>();
    private static final Map<Integer, Goal> goals = new LinkedHashMap<>();
    public static final List<String> playlist = new ArrayList<>();
    private static String lastCue = "";
    private static long lastCueAt;
    public static int version;

    private Hud() {}

    public static void clear() {
        lines.clear();
        goals.clear();
        playlist.clear();
        version++;
    }

    public static boolean has(String id) { return lines.containsKey(id); }

    public static void line(String id, String text) {
        if (!text.equals(lines.put(id, text))) version++;
    }

    public static void remove(String id) {
        if (lines.remove(id) != null) version++;
    }

    public static String objectiveText(int id) {
        return goals.containsKey(id) ? goals.get(id).text() : "";
    }

    public static void objective(int id, String text, int state) {
        goals.put(id, new Goal(text, state));
        version++;
    }

    /** The panel as lines of text. "+" done, "x" failed, "o" still to do, "=" a score. */
    public static List<String> panel() {
        List<String> l = new ArrayList<>();
        for (Goal g : goals.values()) if (!g.text().isBlank()) l.add((g.state() == 2 ? "+" : g.state() == 3 ? "x" : "o") + g.text());
        for (String s : lines.values()) if (!s.isBlank()) l.add("=" + s);
        return l;
    }

    public static void cue(MinecraftServer server, String title, String text, String icon) {
        String all = title + "|" + text;
        if (all.equals(lastCue) && System.currentTimeMillis() - lastCueAt < 4000) return;
        lastCue = all;
        lastCueAt = System.currentTimeMillis();
        Text t = Text.literal(title).formatted(icon.contains("warn") || icon.contains("skull") ? Formatting.RED : Formatting.GOLD, Formatting.BOLD);
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!title.isBlank()) p.sendMessage(t);
            if (!text.isBlank() && !text.equals(title)) p.sendMessage(Text.literal(text).formatted(Formatting.YELLOW));
            p.playSoundToPlayer(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), SoundCategory.MASTER, 0.7f, icon.contains("warn") ? 0.7f : 1.2f);
        }
    }

    public static void title(MinecraftServer server, String text) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) title(p, text, "", Formatting.GOLD);
    }

    public static void title(ServerPlayerEntity p, String text, String under, Formatting f) {
        // titles are four times normal size, so long lines go in the smaller one below
        boolean wide = text.length() > 24;
        p.networkHandler.sendPacket(new SubtitleS2CPacket(wide ? Text.literal(under.isBlank() ? text : text + ". " + under).formatted(f) : Text.literal(under)));
        p.networkHandler.sendPacket(new TitleS2CPacket(wide ? Text.literal(" ") : Text.literal(text).formatted(f)));
    }

    public static void sound(MinecraftServer server, String path) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) p.playSoundToPlayer(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), SoundCategory.MASTER, 0.5f, 1);
    }

    /** Plays a Dawn of War track through the mod's own player, where it knows it. */
    public static void music(MinecraftServer server, String track) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) ServerPlayNetworking.send(p, new Payloads.Music(track));
    }
}
