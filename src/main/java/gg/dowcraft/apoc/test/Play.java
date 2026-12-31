package gg.dowcraft.apoc.test;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Hud;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Raids;
import gg.dowcraft.apoc.world.Training;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** A short scripted game: train, build, get raided, visit a far base, and check the numbers. */
final class Play {
    private static StructureEntity hq;
    private static final int LENGTH = Integer.getInteger("apoc.length", 2400);

    static void log(String s, Object... a) { Apocalypse.LOG.info("[test] " + s, a); }

    static String count() {
        Map<String, Integer> m = new TreeMap<>();
        for (Census.Rec r : Census.all()) m.merge((r.owner != null ? "mine " : Sheets.FACTIONS.get(r.faction).id() + " ") + r.kind.name().toLowerCase(), 1, Integer::sum);
        return m.toString();
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (t == 0) p.setInvulnerable(true);
        if (t == 5) {
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.owner != null && r.live instanceof StructureEntity e && e.part().equals("hq")) hq = e;
            log("hq {} frame {} health {}", hq != null, hq == null ? 0 : hq.frameRadius(), hq == null ? 0 : hq.getMaxHealth());
            if (hq == null) { s.stop(false); return; }
            // stand inside, as if the building went up around us
            p.refreshPositionAndAngles(hq.getX() + 1, hq.getY(), hq.getZ() + 1, 0, 0);
            gg.dowcraft.apoc.world.Unstick.free(p, true);
            log("unstick moved to {} blocks from the middle (walls reach {})", String.format("%.1f", Math.max(Math.abs(p.getX() - hq.getX()), Math.abs(p.getZ() - hq.getZ()))), hq.frameRadius());
            log("caps: squads {}/{} vehicles {}/{}", Match.squadsUsed(c.faction), Match.squadCap(c.faction, false), Match.vehiclesUsed(c.faction), Match.squadCap(c.faction, true));
        }
        if (t == 10) {
            p.refreshPositionAndAngles(hq.getX() + hq.frameRadius() + 3, hq.getY(), hq.getZ(), 0, 0);
            for (int i = 0; i < hq.row().trains().size(); i++) {
                String u = hq.row().trains().get(i);
                Sheets.RoleRow r = DowData.roleRow(u);
                int before = c.bankReq;
                DowWorld.hqAction(p, hq.getId(), 2, i);
                log("train {}: paid {} requisition (list price {}), UA seconds each {}, now training {}", u, before - c.bankReq, r == null ? "-" : r.cost(), r == null ? "-" : Training.seconds(r.ebps()), Training.list(c.faction));
            }
            for (int i = 0; i < 14; i++) DowWorld.hqAction(p, hq.getId(), 2, 1);
            log("after 14 more orders: squads {}/{} bank {}", Match.squadsUsed(c.faction), Match.squadCap(c.faction, false), c.bankReq);
        }
        if (t % 200 == 100) log("t={}s units {} panel {}", t / 20, count(), Hud.panel());
        if (t == 700) {
            Match.settings().set(WorldOption.RAID_TARGET, 1);
            log("raid power {}", String.format("%.2f", Raids.power(w, Match.settings(), 0)));
            Raids.raid(w, st, Match.settings());
            log("after raid: {}", count());
        }
        if (t == 1000) for (Census.Rec r : Census.all()) if (r.owner == null && r.live != null) { log("raider {} blocks from hq", (int) Math.hypot(r.x - hq.getX(), r.z - hq.getZ())); break; }
        if (t == 1200 && !st.bases.isEmpty()) {
            BlockPos b = st.bases.get(0).pos;
            log("walking to base 0 at {}", b);
            p.refreshPositionAndAngles(b.getX() - 40, 90, b.getZ(), 0, 0);
            w.getChunkManager().updatePosition(p);
        }
        if (t == LENGTH - 100) {
            DowState.Base b = st.bases.get(0);
            log("base 0 now at {} built {} pending {}", b.pos, b.built, b.pending);
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.BUILDING && r.owner == null) log("enemy building {} health {}", r.ebp, r.maxHp);
        }
        if (t >= LENGTH) { log("play done {}", count()); s.stop(false); }
    }
}
