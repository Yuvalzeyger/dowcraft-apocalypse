package gg.dowcraft.apoc.test;

import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.ai.Oracle;
import gg.dowcraft.apoc.ai.Talks;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** Talks to the commanders, with whatever model answers. */
final class Chat {
    private static final String[] LINES = System.getProperty("apoc.lines", "@ hello, who are you?|@ leave us alone and we will pay you|@ deal|@ surrender or we will destroy you").split("\\|");
    private static int at;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (t == 0) { p.setInvulnerable(true); Match.settings().set(WorldOption.WITS, 3); Match.settings().set(WorldOption.MODEL, 1); Match.settings().set(WorldOption.CHARACTER, 1); c.bankReq = 5000; }
        if (t < 300 && t > 0 && Boolean.getBoolean("apoc.warm")) { Commander.tick(w, st, Match.settings()); return; }
        if (t < 300) { for (int i = 0; i < 25; i++) Commander.tick(w, st, Match.settings()); return; }
        if (t == 330) Talks.list(p);
        int gap = Integer.getInteger("apoc.gap", 600);
        if ((t - 400) % gap == 0 && t >= 400) {
            if (at < LINES.length) { Play.log("CHAT player: {}", LINES[at]); String l = LINES[at++]; Talks.hear(p, l.replace('~', ' ')); }
            else { Commander.minds(st).forEach(l -> Play.log("CHAT {}", l)); Play.log("CHAT {} bank {}", Oracle.state(), c.bankReq); s.stop(false); }
        }
    }
}
