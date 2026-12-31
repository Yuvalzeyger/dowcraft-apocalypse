package gg.dowcraft.apoc.world;

import gg.dowcraft.apoc.files.ApocConfig;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.util.WorldSavePath;

/** Larger villages, a little further apart. Decided when a world is made and kept for that world, or its new land wouldn't match the old. */
public final class BigVillages {
    public static volatile boolean on;

    private BigVillages() {}

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(s -> {
            Path root = s.getSavePath(WorldSavePath.ROOT), f = root.resolve("dowcraft_apoc_villages.txt");
            try {
                if (Files.exists(f)) { on = Files.readString(f).trim().equals("big"); return; }
                boolean old = Files.isDirectory(root.resolve("region"));
                on = !old && MatchSettings.read(ApocConfig.lastRules).on(WorldOption.BIG_VILLAGES);
                Files.writeString(f, on ? "big" : "normal");
            } catch (java.io.IOException e) { on = false; }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> on = false);
    }
}
