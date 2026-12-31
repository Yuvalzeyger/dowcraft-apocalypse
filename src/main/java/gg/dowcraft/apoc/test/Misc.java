package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.ai.Commander;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Income;
import gg.dowcraft.apoc.world.Mapped;
import gg.dowcraft.apoc.world.Muster;
import gg.dowcraft.apoc.world.Remote;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Allies' favours, weather, patrols, rally points, power research and the command link. */
final class Misc {
    private static int sites(ServerWorld w) { int n = 0; for (var e : w.iterateEntities()) if (e instanceof StructureEntity s && s.owner() != null) n++; return n; }
    private static String men(ServerPlayerEntity p) { StringBuilder b = new StringBuilder(); for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.kind == Census.Kind.WARRIOR && r.live != null) b.append(gg.dowcraft.apoc.world.Mapped.marching(r.id) ? "march " : "").append(r.live instanceof net.minecraft.entity.mob.MobEntity m && m.getTarget() != null ? "foe " + m.getTarget().getName().getString() + " " + m.getTarget().getBlockPos().toShortString() + " " : "").append(r.live instanceof net.minecraft.entity.mob.MobEntity m && !m.getNavigation().isIdle() ? "walks " : "").append(r.live.getBlockX()).append(',').append(r.live.getBlockZ()).append(' '); return b.toString(); }
    private static void order(ServerPlayerEntity p, String what, boolean later) {
        NbtCompound n = new NbtCompound();
        NbtList l = new NbtList();
        for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.kind == Census.Kind.WARRIOR) { l.add(NbtString.of("s" + r.squad)); break; }
        n.put("k", l); n.putString("what", what); n.putBoolean("later", later);
        Muster.act(p, n);
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        String race = Sheets.FACTIONS.get(c.faction).id();
        int foe = st.bases.isEmpty() ? -1 : st.bases.get(0).faction;
        if (t == 0) {
            c.bankReq = 9000; c.bankPow = 9000; c.tier = 6;
            Sheets.PartRow g = Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("generator")).findFirst().orElseThrow();
            DowWorld.spawnStructure(w, c.faction, c.army, g.id(), DowWorld.surface(w, c.hq.getX() + 30, c.hq.getZ()), 0, 1, p.getUuid(), -1);
            DowWorld.spawnSquad(p, c, c.faction, Sheets.ROLES.stream().filter(r -> r.id().equals("space_marines.space_marine_tactical_bolter")).findFirst().get(), DowWorld.surface(w, c.hq.getX() + 10, c.hq.getZ() + 20));
            Commander.team(c.faction, 1); Commander.team(foe, 1);
            Tech.know(p.getUuid(), race + "/" + Extra.LINK + 1);
            Remote.won(p, race + "/" + Extra.LINK + 1);
        }
        if (t == 60) Play.log("MISC power before {}", Income.rate.get(p.getUuid())[1]);
        for (int k = 1; k <= 5; k++) { int k2 = k; if (t == 40 + 40 * k) for (Tech.Item i : Tech.of(race)) if (i.id().endsWith("power_research_" + k2)) Tech.know(p.getUuid(), i.id()); if (t == 79 + 40 * k) Play.log("MISC power research {}: {}", k, Income.rate.get(p.getUuid())[1]); }
        if (t == 70) { p.teleport(w, c.hq.getX() + 10, c.hq.getY() + 3, c.hq.getZ() + 24, 0, 25); }
        if (t == 80) { Play.log("MISC me {} hq {}", p.getBlockPos(), c.hq); Play.log("MISC men {}", men(p)); order(p, "look", false); p.setYaw(90); p.setHeadYaw(90); order(p, "look", true); }
        if (t == 200) Play.log("MISC after two orders in a row {}", men(p));
        if (t == 300) { p.setYaw(180); p.setHeadYaw(180); p.setPitch(20); order(p, "patrol", false); }
        if (t == 110 || t == 140 || t == 170 || t == 230 || t == 260 || t == 360 || t == 430 || t == 465 || t == 330 || t == 400) Play.log("MISC patrol {}", men(p));
        if (t == 300) for (boolean b : new boolean[] {true, false}) Play.log("MISC favour attack {}: {}", b, Commander.favour(p, foe, b));
        if (t == 410) { w.setWeather(0, 6000, true, true); }
        if (t == 480) for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.kind == Census.Kind.WARRIOR && r.live != null) { Play.log("MISC in the storm speed {} sight {}", r.live.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED), r.live.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_FOLLOW_RANGE)); break; }
        if (t == 400) for (Census.Rec r : Census.all()) if (p.getUuid().equals(r.owner) && r.kind == Census.Kind.WARRIOR && r.live != null) { Play.log("MISC in the sun speed {} sight {}", r.live.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MOVEMENT_SPEED), r.live.getAttributeValue(net.minecraft.entity.attribute.EntityAttributes.GENERIC_FOLLOW_RANGE)); break; }
        if (t == 490) {
            Sheets.PartRow g = Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("generator")).findFirst().orElseThrow();
            p.getInventory().setStack(20, gg.dowcraft.item.BasePartItem.of(g));
            p.teleport(w, c.hq.getX() + 3000, 80, c.hq.getZ(), 0, 0);
        }
        if (t == 520) {
            NbtCompound n = new NbtCompound(); n.putInt("slot", 20); n.putLong("at", c.hq.add(-45, 0, 0).asLong());
            int was = sites(w);
            Remote.act(p, "place", n);
            Play.log("MISC link place near: sites {} -> {}, item left {}", was, sites(w), !p.getInventory().getStack(20).isEmpty());
            p.getInventory().setStack(20, gg.dowcraft.item.BasePartItem.of(Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("generator")).findFirst().orElseThrow()));
            n.putLong("at", c.hq.add(300, 0, 0).asLong());
            Remote.act(p, "place", n);
            Play.log("MISC link place far: sites {}, item left {}", sites(w), !p.getInventory().getStack(20).isEmpty());
        }
        if (t == 540) { Census.Rec h = Census.all().stream().filter(r -> p.getUuid().equals(r.owner) && r.kind == Census.Kind.BUILDING && r.ebp.contains("hq")).findFirst().orElse(null); NbtCompound n = new NbtCompound(); if (h != null) n.putString("id", h.id.toString()); Play.log("MISC HQ live from afar {}", h != null && h.live != null); if (h != null) Remote.act(p, "house", n); }
        if (t == 560) s.stop(false);
    }
}
