package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Stock;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Biomass;
import gg.dowcraft.apoc.world.Deeds;
import gg.dowcraft.apoc.world.Workers;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

/** The worker trees' special skills and Tyranid biomass: -Dapoc.mode=feat -Dapoc.race=N (1 chaos, 2 orks, 5 necrons, 6 tau, 7 sisters, 8 dark eldar, 9 tyranids). */
final class Feat {
    private static WorkerEntity man;
    private static WarriorEntity foe;
    private static BlockPos start;
    private static float was;
    private static void log(String s, Object... o) { Play.log("FEAT " + s, o); }
    private static String list(ServerPlayerEntity p) { StringBuilder b = new StringBuilder(); for (Deeds.Deed d : Deeds.list(p)) b.append(d.on() ? "+" : "-").append(d.id()).append(' '); return b.toString(); }
    private static int side(String race) { for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(race)) return i; return -1; }
    private static String role(String race, String piece) { return Sheets.ROLES.stream().filter(x -> x.faction().equals(race) && x.id().contains(piece)).findFirst().map(Sheets.RoleRow::id).orElse(null); }
    private static int air(ServerWorld w, BlockPos a, BlockPos b) { int n = 0; for (BlockPos q : gg.dowcraft.apoc.world.Tunnels.line(a, b)) if (w.getBlockState(q).isAir() && q.getY() < a.getY() - 1) n++; return n; }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq, g = DowWorld.surface(w, h.getX() + 30, h.getZ() + 30);
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 2) {
            p.setInvulnerable(true);
            p.teleport(w, g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, 0, 30);
            for (int i = 1; i <= 5; i++) Tech.know(p.getUuid(), race + "/" + Extra.WORK + i);
            c.tier = 6; c.bankReq = 500;
            man = DowCraft.WORKER.create(w); man.refreshPositionAndAngles(g.getX() + 3, g.getY() + 1, g.getZ(), 0, 0); man.setup(c.faction, c.army, p.getUuid(), 0, h); w.spawnEntity(man);
            start = p.getBlockPos();
            if (!race.equals("chaos") && !race.equals("tau")) man.setAiDisabled(true);
            log("race {} pace {} powers {}", race, String.format("%.2f", Workers.pace(p.getUuid(), c.faction)), list(p));
        }
        if (t == 40) {
            was = man.getHealth();
            switch (race) {
                case "chaos" -> man.setGather(1);
                case "necrons" -> { foe = Fix.put(w, side("guard"), role("guard", "guardsmen"), man.getBlockPos().add(2, 0, 0), null); man.setInvulnerable(false); man.damage(w.getDamageSources().mobAttack(foe), 1); }
                case "tau" -> { man.setAiDisabled(false); man.getNavigation().startMovingTo(man.getX() + 40, man.getY(), man.getZ(), 1); }
                case "orks" -> { log("mine: {} | plate {} tnt {}", Deeds.act(p, "feat_mine"), w.getBlockState(new BlockPos(g.getX() + 3, g.getY() + 1, g.getZ())).getBlock().getName().getString(), w.getBlockState(new BlockPos(g.getX() + 3, g.getY(), g.getZ())).getBlock().getName().getString()); log("kannon: {} | gretchin now {} blocks from me, health {} of {}", Deeds.act(p, "feat_kannon"), (int) man.distanceTo(p), man.getHealth(), man.getMaxHealth()); }
                case "sisters" -> { Stock.gift(p, 200); WarriorEntity a = Fix.put(w, c.faction, role("sisters", "almoness"), p.getBlockPos().add(1, 0, 2), p.getUuid()); gg.dowcraft.apoc.world.Census.refresh(); log("with an Almoness, faith {}: {}", (int) Stock.faith(p), list(p)); for (String id : new String[] {"alm_growth", "alm_labour", "alm_battle", "alm_spring", "alm_light"}) log("{}: {} | worker speed effect {} almoness effects {}", id, Deeds.act(p, id), man.hasStatusEffect(StatusEffects.SPEED), a == null ? null : a.getStatusEffects().size()); }
                case "tyranids" -> {
                    log("{} | upkeep {}", Biomass.line(s, p.getUuid()), Biomass.upkeep(p.getUuid()));
                    p.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 10)); log("digest: {} | {}", Deeds.act(p, "bio_digest"), (int) Biomass.get(s, p.getUuid()));
                    log("surge: {} | req {} biomass {}", Deeds.act(p, "bio_req"), c.bankReq, (int) Biomass.get(s, p.getUuid()));
                    p.teleport(w, g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5, -90, 2.5f);
                    log("tunnel: {} | biomass {}", Deeds.act(p, "bio_tunnel"), (int) Biomass.get(s, p.getUuid()));
                    foe = Fix.put(w, c.faction, role("tyranids", "ravener") != null ? role("tyranids", "ravener") : role("tyranids", "warrior"), p.getBlockPos().add(0, 0, 4), p.getUuid());
                    log("burrow list: {} (brood {})", list(p).contains("+bio_burrow"), foe == null ? null : foe.role().row().id());
                }
                case "dark_eldar" -> { double souls = Stock.souls(p); man.setInvulnerable(false); man.damage(w.getDamageSources().generic(), 9999); log("a slave died: souls {} -> {}", (int) souls, (int) Stock.souls(p)); }
                case "space_marines" -> {
                    gg.dowcraft.Sheets.VehicleRow big = Sheets.VEHICLES.stream().filter(v -> gg.dowcraft.apoc.world.Heavy.superheavy(v.ebps())).findFirst().orElse(null);
                    if (big == null) { log("no superheavy in the list"); break; }
                    gg.dowcraft.entity.VehicleEntity v = DowCraft.VEHICLE.create(w); v.setup(big.index(), 0, gg.dowcraft.entity.VehicleEntity.AUTO, p.getUuid()); BlockPos q = DowWorld.surface(w, g.getX() + 20, g.getZ()); v.refreshPositionAndAngles(q.getX(), q.getY(), q.getZ(), 0, 0); v.setAiDisabled(true); w.spawnEntity(v);
                    int e = side(big.faction().equals("guard") ? "orks" : "guard");
                    String their = Sheets.ROLES.stream().filter(x -> x.faction().equals(Sheets.FACTIONS.get(e).id()) && x.tier().equals("line")).findFirst().get().id();
                    for (int i = 0; i < 4; i++) { WarriorEntity x = Fix.put(w, e, their, q.add(18, 0, i * 5 - 8), null); x.setAiDisabled(true); x.addCommandTag("titanfoe"); }
                    log("titan {} of {} weapons {} | 4 foes 18 blocks away, its own gun silent (no AI)", big.id(), big.faction(), gg.dowcraft.apoc.world.Scale.all(big.ebps()).stream().map(a -> a.name() + (a.melee() ? " (melee)" : "") + " " + (int) a.range()).toList());
                }
                default -> {}
            }
        }
        if (t == 140 && race.equals("space_marines")) log("titan after 5 s: foes left {} of 4, their health {}", w.getEntitiesByClass(WarriorEntity.class, new net.minecraft.util.math.Box(g).expand(80), x -> x.getCommandTags().contains("titanfoe") && x.isAlive()).size(), w.getEntitiesByClass(WarriorEntity.class, new net.minecraft.util.math.Box(g).expand(80), x -> x.getCommandTags().contains("titanfoe") && x.isAlive()).stream().map(x -> (int) (100 * x.getHealth() / x.getMaxHealth()) + "%").toList());
        if (t == 140) switch (race) {
            case "chaos" -> { log("forced labor, alone: health {} -> {} of {}", was, man.getHealth(), man.getMaxHealth()); was = man.getHealth(); Fix.put(w, c.faction, role("chaos", "cultist") != null ? role("chaos", "cultist") : role("chaos", "marine"), man.getBlockPos().add(2, 0, 2), p.getUuid()).setAiDisabled(true); }
            case "necrons" -> log("guards: scarabs near the builder {}", w.getEntitiesByClass(WarriorEntity.class, man.getBoundingBox().expand(8), x -> x.faction() == c.faction).stream().map(x -> x.role().row().id()).toList());
            case "tau" -> log("drone: moved {} blocks in 5 seconds (flies {} at a hop)", (int) Math.sqrt(man.squaredDistanceTo(g.getX() + 3, man.getY(), g.getZ())), gg.dowcraft.apoc.world.Trees.worker(p.getUuid(), c.faction, gg.dowcraft.apoc.world.Trees.Effect.FLY));
            case "sisters" -> log("servitor hidden: {}", man.hasStatusEffect(StatusEffects.INVISIBILITY));
            default -> {}
        }
        if (t == 240 && race.equals("chaos")) { log("with a soldier watching (the Whip): health {} -> {}", was, man.getHealth()); man.requestTeleport(p.getX() + 2, p.getY(), p.getZ()); gg.dowcraft.apoc.world.Census.refresh(); log("sacrifice: {} | worker alive {}", Deeds.act(p, "feat_sacrifice"), man.isAlive()); }
        if (t == 900 && race.equals("tyranids")) {
            int n = 0, sculk = 0, lights = 0; for (BlockPos q : BlockPos.iterate(g.add(-2, -11, 0), g.add(2, -1, 70))) { if (w.getBlockState(q).isAir()) n++; if (w.getBlockState(q).isOf(Blocks.SCULK)) sculk++; if (w.getBlockState(q).isOf(Blocks.SHROOMLIGHT)) lights++; }
            log("tunnel after 43 s: air blocks under the ground {} sculk floor {} lights {}", n, sculk, lights);
            // starving
            Biomass.spend(s, p.getUuid(), Biomass.get(s, p.getUuid()));
            Biomass.meal(s);
            log("empty at meal time: {} | starves {} deals x{} takes x{} pace x{} | feed 10 counts {}", Biomass.line(s, p.getUuid()), Biomass.starves(p.getUuid()), Biomass.deals(p.getUuid()), Biomass.takes(p.getUuid()), Biomass.pace(p.getUuid()), fed(s, p));
            log("END"); s.stop(false);
        }
        if (t == 2200 && race.equals("tyranids")) { log("a minute later: starves {} deals x{} takes x{} pace x{} | feed 10 counts {}", Biomass.starves(p.getUuid()), Biomass.deals(p.getUuid()), Biomass.takes(p.getUuid()), Biomass.pace(p.getUuid()), fed(s, p)); }
        if (t == (race.equals("tyranids") ? 2210 : 300)) { log("END"); s.stop(false); }
    }

    private static int fed(MinecraftServer s, ServerPlayerEntity p) { double a = Biomass.get(s, p.getUuid()); Biomass.feed(s, p.getUuid(), 10); return (int) (Biomass.get(s, p.getUuid()) - a); }
}
