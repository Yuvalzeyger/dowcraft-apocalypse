package gg.dowcraft.apoc.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import gg.dowcraft.DowCraft;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.RuleCatalog;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.PathUtil;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

/** What the launcher outside the game asked for: make this world, or open that one. */
final class Autostart {
    private static final Path DIR = FabricLoader.getInstance().getConfigDir();
    private static boolean done;
    private static int wait;

    private Autostart() {}

    static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(c -> {
            Thread t = new Thread(Autostart::catalogue, "apocalypse-rule-list");
            t.setDaemon(true);
            t.start();
        });
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            if (done || !(c.currentScreen instanceof TitleScreen) || c.getOverlay() != null || ++wait < 10) return;
            done = true;
            start(c);
        });
    }

    /** The launcher shows the same rules as the game: it reads them from here. */
    private static void catalogue() {
        try {
            JsonArray l = new JsonArray();
            for (RuleCatalog.Rule r : RuleCatalog.all().values()) {
                if (r.alwaysOn() || RuleCatalog.hidden(r.id())) continue;
                JsonObject o = new JsonObject();
                o.addProperty("id", r.id());
                o.addProperty("kind", r.kind().title);
                o.addProperty("title", r.title());
                o.addProperty("text", r.description());
                o.addProperty("only", r.exclusive());
                l.add(o);
            }
            if (!l.isEmpty()) Files.writeString(DIR.resolve("dowcraft-apocalypse-rules.json"), new Gson().toJson(l));
        } catch (Exception | LinkageError e) {
            Apocalypse.LOG.warn("Could not write the rule list for the launcher", e);
        }
    }

    private static void start(MinecraftClient c) {
        Path f = DIR.resolve("dowcraft-apocalypse-launch.json");
        if (!Files.isRegularFile(f)) return;
        try {
            JsonObject o = new Gson().fromJson(Files.readString(f), JsonObject.class);
            // once only: the next start without the launcher shows the menu as usual
            Files.writeString(f, "{}");
            String what = o.has("action") ? o.get("action").getAsString() : "";
            if (what.equals("load")) {
                String w = o.get("world").getAsString();
                if (c.getLevelStorage().levelExists(w)) c.createIntegratedServerLoader().start(w, () -> c.setScreen(new TitleScreen()));
            } else if (what.equals("new")) {
                String name = o.get("name").getAsString().strip();
                if (name.isEmpty()) name = "Apocalypse";
                String mode = o.get("mode").getAsString(), seed = o.get("seed").getAsString();
                GameRules g = new GameRules();
                g.get(DowCraft.SURVIVAL_MODE).set(o.get("survival").getAsBoolean(), null);
                boolean hard = mode.equals("hardcore");
                Difficulty d = hard ? Difficulty.HARD : Difficulty.byName(o.get("difficulty").getAsString());
                LevelInfo info = new LevelInfo(name, mode.equals("creative") ? GameMode.CREATIVE : GameMode.SURVIVAL, hard, d == null ? Difficulty.NORMAL : d, !hard, g, DataConfiguration.SAFE_MODE);
                String dir = PathUtil.getNextUniqueName(c.getLevelStorage().getSavesDirectory(), name, "");
                c.createIntegratedServerLoader().createAndStart(dir, info, new GeneratorOptions(GeneratorOptions.parseSeed(seed).orElse(GeneratorOptions.getRandomSeed()), true, false), WorldPresets::createDemoOptions, c.currentScreen);
            }
        } catch (Exception e) {
            Apocalypse.LOG.warn("Could not do what the launcher asked", e);
        }
    }
}
