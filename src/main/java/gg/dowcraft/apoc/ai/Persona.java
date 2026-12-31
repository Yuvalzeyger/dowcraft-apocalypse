package gg.dowcraft.apoc.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.dowcraft.apoc.Apocalypse;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Commanders the player made in the launcher: one for a race, with a name, a character and a way of talking. */
public final class Persona {
    private static JsonObject all;
    private static long read;

    private Persona() {}

    private static synchronized JsonObject all() {
        long now = System.currentTimeMillis();
        if (all == null || now - read > 30000) {
            read = now;
            all = new JsonObject();
            Path p = FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-commanders.json");
            if (Files.isRegularFile(p)) try { all = JsonParser.parseString(Files.readString(p)).getAsJsonObject(); } catch (Exception e) { Apocalypse.LOG.warn("Your commanders can't be read", e); }
        }
        return all;
    }

    /** The one for this race, or null. */
    static JsonObject of(String race) {
        try { JsonObject o = all().has(race) ? all().getAsJsonObject(race) : null; return o != null && o.has("on") && o.get("on").getAsBoolean() ? o : null; } catch (RuntimeException e) { return null; }
    }

    static String text(JsonObject o, String k) { return o != null && o.has(k) ? o.get(k).getAsString().strip() : ""; }

    static Genes.One genes(String race) {
        JsonObject o = of(race);
        if (o == null) return null;
        Genes.One g = new Genes.One();
        for (int i = 0; i < g.g.length; i++) if (o.has(Genes.NAMES[i])) g.g[i] = Math.max(0.3, Math.min(3, o.get(Genes.NAMES[i]).getAsDouble()));
        return g;
    }
}
