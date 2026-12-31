package gg.dowcraft.apoc.files;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import gg.dowcraft.apoc.Apocalypse;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** config/dowcraft-apocalypse.json: where the Ultimate Apocalypse folder is, and the last match settings used. */
public final class ApocConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static String uaDir = "C:/DOW TESTING/UltimateApocalypse_THB_test";
    /** Bring in UA's own units, buildings and tiers. Off = the original mod's. */
    public static boolean uaUnits = true;
    public static JsonObject lastRules = new JsonObject();

    private ApocConfig() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse.json");
    }

    private static Path rowsFile() { return FabricLoader.getInstance().getConfigDir().resolve("dowcraft-apocalypse-rows.json"); }

    private static JsonObject rowsIn() {
        try {
            if (Files.isRegularFile(rowsFile())) return GSON.fromJson(Files.readString(rowsFile()), JsonObject.class);
        } catch (Exception e) { Apocalypse.LOG.warn("Could not read the list of UA rows", e); }
        return new JsonObject();
    }

    /** The order UA's rows were added in, so saved games keep meaning the same units. */
    public static java.util.List<String> rows(String what) {
        java.util.List<String> l = new java.util.ArrayList<>();
        JsonObject o = rowsIn();
        if (o.has(what)) o.getAsJsonArray(what).forEach(e -> l.add(e.getAsString()));
        return l;
    }

    public static void keepRows(String what, java.util.List<String> order) {
        JsonObject o = rowsIn();
        o.add(what, GSON.toJsonTree(order));
        try {
            Files.createDirectories(rowsFile().getParent());
            Files.writeString(rowsFile(), GSON.toJson(o));
        } catch (Exception e) { Apocalypse.LOG.warn("Could not save the list of UA rows", e); }
    }

    public static void load() {
        try {
            if (Files.isRegularFile(file())) {
                JsonObject o = GSON.fromJson(Files.readString(file()), JsonObject.class);
                if (o != null && o.has("ua_dir")) uaDir = o.get("ua_dir").getAsString();
                if (o != null && o.has("ua_units")) uaUnits = o.get("ua_units").getAsBoolean();
                if (o != null && o.has("last_rules")) lastRules = o.getAsJsonObject("last_rules");
            } else {
                save();
            }
        } catch (Exception e) {
            Apocalypse.LOG.warn("Could not read dowcraft-apocalypse.json, using the defaults", e);
        }
    }

    public static void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("ua_dir", uaDir);
            o.addProperty("ua_units", uaUnits);
            o.add("last_rules", lastRules);
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(o));
        } catch (Exception e) {
            Apocalypse.LOG.warn("Could not save dowcraft-apocalypse.json", e);
        }
    }
}
