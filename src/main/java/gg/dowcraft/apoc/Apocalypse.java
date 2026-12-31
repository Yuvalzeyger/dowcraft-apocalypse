package gg.dowcraft.apoc;

import gg.dowcraft.apoc.files.ApocConfig;
import gg.dowcraft.apoc.net.ApocNet;
import gg.dowcraft.apoc.world.ApocCommands;
import gg.dowcraft.apoc.world.Match;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Apocalypse implements ModInitializer {
    public static final String ID = "dowcraft_apocalypse";
    public static final Logger LOG = LoggerFactory.getLogger("DowCraft Apocalypse");

    @Override
    public void onInitialize() {
        // Ultimate Apocalypse is required (a condition of the permissions, Yuval 31 Dec): nobody plays without it
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((h, sender, srv) -> { if (!gg.dowcraft.apoc.files.UaFiles.ready()) srv.execute(() -> h.disconnect(net.minecraft.text.Text.literal("DowCraft Apocalypse needs the Ultimate Apocalypse mod for Dawn of War.\n\nInstall Ultimate Apocalypse into your Dawn of War folder, or write the path of its folder as \"ua_dir\" in config/dowcraft-apocalypse.json, then start the game again."))); });
        // -Dapoc.audit: load every class a mixin touches right after the server starts, so a broken one shows at once (checked on the packed jar before every install)
        if (System.getProperty("apoc.audit") != null) net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(s -> { try { org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit(); LOG.info("AUDIT ok"); } catch (Throwable t) { LOG.error("AUDIT FAILED", t); } });
        // self tests on a real PC: one -D setting a line, without touching the launcher
        try { var f = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("apoc-test.txt"); if (java.nio.file.Files.exists(f)) for (String l : java.nio.file.Files.readAllLines(f)) if (l.startsWith("apoc.") && l.contains("=")) System.setProperty(l.substring(0, l.indexOf('=')), l.substring(l.indexOf('=') + 1).trim()); } catch (java.io.IOException e) { LOG.warn("apoc-test.txt: {}", e.toString()); }
        ApocConfig.load();
        ApocNet.register();
        ApocCommands.register();
        Match.register();
        gg.dowcraft.apoc.kit.Become.register();
        gg.dowcraft.apoc.kit.Squads.register();
        gg.dowcraft.apoc.world.Remote.register();
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((e, d) -> gg.dowcraft.apoc.world.Workers.fell(e));
        gg.dowcraft.apoc.world.Food.register();
        gg.dowcraft.apoc.world.Siege.register();
        gg.dowcraft.apoc.plan.Plans.register();
        if (Boolean.getBoolean("apoc.test")) gg.dowcraft.apoc.test.SelfTest.register();
        LOG.info("DowCraft Apocalypse ready");
    }
}
