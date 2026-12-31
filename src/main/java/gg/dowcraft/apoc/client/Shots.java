package gg.dowcraft.apoc.client;

import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.client.ChooserScreen;
import gg.dowcraft.client.HqScreen;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;

/** Takes pictures of the real game by itself, to check how things look. Only with -Dapoc.shots=true. */
final class Shots {
    private static gg.dowcraft.entity.VehicleEntity giant;
    private static int t = -1, tab;
    private static StructureEntity hq;

    static void register() { if (Boolean.getBoolean("apoc.shots")) ClientTickEvents.END_CLIENT_TICK.register(Shots::tick); }

    private static void shot(MinecraftClient c, String n) {
        ScreenshotRecorder.saveScreenshot(c.runDirectory, n + ".png", c.getFramebuffer(), m -> {});
        Apocalypse.LOG.info("[shot] {} screen {}", n, c.currentScreen == null ? "none" : c.currentScreen.getClass().getSimpleName());
    }

    private static void tick(MinecraftClient c) {
        if (c.player == null || c.world == null || c.getServer() == null) return;
        t++;
        IntegratedServer s = c.getServer();
        ServerPlayerEntity p = s.getPlayerManager().getPlayer(c.player.getUuid());
        if (p == null) return;
        if (System.getProperty("apoc.lineup") != null) { lineup(c, s, p); return; }
        if (Boolean.getBoolean("apoc.seeshots")) { see(c, s, p); return; }
        if (Boolean.getBoolean("apoc.newshots")) { fresh(c, s, p); return; }
        if (Boolean.getBoolean("apoc.hudshots")) { hud(c, s, p); return; }
        if (Boolean.getBoolean("apoc.armyshots")) { army(c, s, p); return; }
        if (Boolean.getBoolean("apoc.tradeshots")) { trade(c, s, p); return; }
        if (Boolean.getBoolean("apoc.startshots")) { start(c); return; }
        if (Boolean.getBoolean("apoc.fxshots")) { fx(c, s, p); return; }
        if (Boolean.getBoolean("apoc.techshots")) { tech(c, s, p); return; }
        if (t == 60) shot(c, "01_chooser");
        if (t == 62) c.setScreen(new RulesScreen(c.currentScreen, ApocClient.next(), true));
        if (t >= 70 && t < 130 && c.currentScreen instanceof RulesScreen r) {
            if (t % 6 == 4) shot(c, "02_rules_" + tab);
            if (t % 6 == 5) r.tab(++tab);
        }
        if (t == 131) {
            var set = ApocClient.next();
            set.rules.add("victorypoints2000");
            set.rules.add("assassinate");
            set.rules.add("gametimer");
            set.set(WorldOption.DISTANCE, 200);
            ApocClient.settings = set;
            c.setScreen(null);
            s.execute(() -> {
                gg.dowcraft.apoc.world.Match.choose(set);
                DowWorld.choose(p, 0, 0, 0, 3, 0);
                DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid());
                BlockPos at = p.getBlockPos().add(14, 0, 0);
                hq = DowWorld.spawnStructure(s.getOverworld(), 0, 0, "space_marines.space_marine_hq", DowWorld.surface(s.getOverworld(), at.getX(), at.getZ()), 90, 1, p.getUuid(), -1);
                ch.hq = hq.getBlockPos();
                ch.bases.add(hq.getBlockPos());
                ch.bankReq = 500;
                ch.bankPow = 500;
                DowWorld.state(s).markDirty();
            });
        }
        if (t == 260) shot(c, "03_world");
        if (t == 262) s.execute(() -> DowWorld.openHq(p, hq));
        if (t == 280) shot(c, "04_hq");
        if (t == 282 && c.currentScreen != null) c.currentScreen.mouseScrolled(200, 150, 0, -6);
        if (t == 290) shot(c, "05_hq_scrolled");
        if (t == 292) s.execute(() -> DowWorld.hqAction(p, hq.getId(), 2, 1));
        if (t == 310) shot(c, "06_hq_after_train");
        if (t == 312) c.setScreen(null);
        if (t == 314) s.execute(() -> {
            p.setHeadYaw(-90);
            Apocalypse.LOG.info("[shot] {}", Siege.fortify(p, false));
            for (int i = 0; i < 8; i++) DowWorld.spawnWorker(s.getOverworld(), 0, 0, p.getUuid(), -1, hq.getBlockPos().add(16, 0, i), hq.getBlockPos());
            p.networkHandler.requestTeleport(hq.getX() + 40, hq.getY() + 7, hq.getZ() + 14, 135, 20);
            p.changeGameMode(net.minecraft.world.GameMode.SPECTATOR);
        });
        if (t == 520) shot(c, "07_wall_going_up");
        if (t == 1100) shot(c, "08_wall_done");
        if (t == 1102) s.execute(() -> { for (int i = 0; i < 4; i++) Siege.impact(s.getOverworld(), hq.getPos().add(27.4, 2 + i % 2, -8 + i * 5), new Siege.Gun(364, 5.6f), 1); });
        if (t == 1112) shot(c, "09_wall_hit");
        if (t == 1500) shot(c, "10_wall_mended");
        if (t == 1510) s.execute(() -> {
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            p.networkHandler.requestTeleport(hq.getX() + 60, hq.getY() + 12, hq.getZ() + 50, 180, 35);
            net.minecraft.nbt.NbtCompound n = PlanTool.order("zone");
            BlockPos o = hq.getBlockPos().add(44, -1, 18);
            n.putString("kind", "FARM");
            n.putLong("from", o.asLong());
            n.putLong("to", o.add(9, 0, 9).asLong());
            PlanTool.ask(n);
            n = PlanTool.order("place");
            n.putString("file", "");
            n.putLong("from", o.add(18, 1, 4).asLong());
            PlanTool.ask(n);
            hq.getWorld().getEntitiesByClass(gg.dowcraft.entity.WorkerEntity.class, new net.minecraft.util.math.Box(hq.getBlockPos()).expand(80), x -> true).forEach(x -> x.requestTeleport(o.getX() + 13, o.getY() + 1, o.getZ() + 5));
        });
        if (t == 1560) { c.player.getAbilities().flying = true; c.player.sendAbilitiesUpdate(); }
        if (t == 1600) shot(c, "11_plans");
        if (t == 1602) c.setScreen(new PlanScreen());
        if (t == 1625) shot(c, "12_plan_screen");
        if (t == 1627) { c.setScreen(null); net.minecraft.nbt.NbtCompound n = PlanTool.order("load"); n.putString("file", ""); PlanTool.ask(n); }
        if (t == 1650) shot(c, "13_place");
        if (t == 1652) { PlanTool.off(); PlanTool.area("QUARRY", "Quarry"); PlanTool.first = hq.getBlockPos().add(54, -1, 34); }
        if (t == 1665) shot(c, "14_area");
        if (t == 1667) { PlanTool.draw(); c.player.getInventory().setStack(c.player.getInventory().selectedSlot, new net.minecraft.item.ItemStack(net.minecraft.item.Items.BRICKS)); }
        if (t == 1670) { c.player.setPitch(60); }
        if (t > 1672 && t < 1700 && t % 4 == 0) { PlanTool.use(); c.player.setYaw(c.player.getYaw() + 4); }
        if (t == 1704) shot(c, "15_draw");
        if (t == 1706) PlanTool.finishDrawing();
        if (t == 1708) PlanTool.ask(PlanTool.order("stops"));
        if (t == 1725) shot(c, "16_travel");
        if (t == 1727) { c.setScreen(null); PlanTool.showArea = true; }
        if (t == 1730) s.execute(() -> p.networkHandler.requestTeleport(hq.getX() - 60, hq.getY() + 70, hq.getZ() - 150, -20, 28));
        if (t == 1800) shot(c, "18_bubble");
        if (t == 1805) PlanTool.showArea = false;
        if (t == 1810) s.execute(() -> p.networkHandler.requestTeleport(hq.getX() + 20, hq.getY() + 12, hq.getZ() + 50, 180, 35));
        if (t == 1900) WarMap.open(c);
        if (t == 1960) shot(c, "19_map");
        if (t == 1965) c.setScreen(null);
        if (t == 2000) shot(c, "17_plans_done");
        if (t == 2010) c.scheduleStop();
    }

    private static int group = -1;

    /** Puts units in a row and photographs them, eight at a time. */
    private static void lineup(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        String[] ids = System.getProperty("apoc.lineup").split(";");
        if (t == 30) { c.setScreen(null); s.execute(() -> { DowWorld.choose(p, 0, 0, 0, 3, 0); p.changeGameMode(net.minecraft.world.GameMode.SPECTATOR); s.getOverworld().setTimeOfDay(6000); }); }
        if (t < 60) return;
        int k = (t - 60) % 260;
        if (k == 0) {
            group++;
            if (group >= ids.length) { c.scheduleStop(); return; }
            c.options.hudHidden = true;
            s.execute(() -> {
                var w = s.getOverworld();
                for (var e : w.iterateEntities()) if (e instanceof net.minecraft.entity.LivingEntity && e != p) e.discard();
                String[] g = ids[group].split(",");
                double gap = Double.parseDouble(g[0]), back = Double.parseDouble(g[1]);
                BlockPos o = new BlockPos(3000, w.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, 3000, 3000), 3000);
                p.networkHandler.requestTeleport(o.getX() + 0.5, o.getY() + back * 0.25, o.getZ() + back, 180, 10);
                for (int i = 2; i < g.length; i++) {
                    double x = o.getX() + (i - 2 - (g.length - 3) / 2.0) * gap;
                    String[] n = g[i].split("@");
                    int up = n.length > 1 ? Integer.parseInt(n[1]) : -1;
                    net.minecraft.entity.LivingEntity e = Lineup.make(w, n[0], up);
                    if (e == null) { Apocalypse.LOG.info("[shot] no unit {}", n[0]); continue; }
                    e.refreshPositionAndAngles(x, w.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, (int) Math.floor(x), o.getZ()), o.getZ(), 20, 0);
                    e.bodyYaw = e.headYaw = 20;
                    if (e instanceof net.minecraft.entity.mob.MobEntity m) m.setAiDisabled(true);
                    w.spawnEntity(e);
                }
            });
        }
        if (k == 250) {
            for (var e : c.world.getEntities()) if (e instanceof gg.dowcraft.entity.WarriorEntity x) Apocalypse.LOG.info("[shot] {} model {} blocks tall, box {}", x.getName().getString(), gg.dowcraft.client.DowModels.height(gg.dowcraft.client.ModelRenderers.look(x.role(), null, -1, -1)) * 0.85f, x.getHeight());
            shot(c, "line_" + group);
        }
    }

    private static final int[] HUD = {5, 2, 8, 7, 1};

    /** The corner of the screen, the Headquarters, the training list and the bar over a soldier, race by race. */
    private static void hud(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        int one = Integer.getInteger("apoc.hudrace", -1), i = one >= 0 ? 0 : 0, f = one >= 0 ? one : HUD[i], k = t;
        String race = gg.dowcraft.Sheets.FACTIONS.get(f).id();
        if (k == 60) { c.setScreen(null); s.execute(() -> {
            gg.dowcraft.apoc.world.Match.choose(ApocClient.next());
            DowWorld.choose(p, f, 0, 0, 3, 0);
            DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid());
            BlockPos at = p.getBlockPos().add(14, 0, 0);
            var row = gg.dowcraft.Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("hq")).findFirst().get();
            hq = DowWorld.spawnStructure(s.getOverworld(), f, 0, row.id(), DowWorld.surface(s.getOverworld(), at.getX(), at.getZ()), 90, 1, p.getUuid(), -1);
            ch.hq = hq.getBlockPos(); ch.bases.add(hq.getBlockPos()); ch.bankReq = 5000; ch.bankPow = 5000;
            for (String b : gg.dowcraft.DowData.tierRow(race, 2) == null ? java.util.List.<String>of() : gg.dowcraft.DowData.tierRow(race, 2).needs()) if (b.contains(".")) DowWorld.spawnStructure(s.getOverworld(), f, 0, b.replaceFirst("any:", "").split("\\|")[0], DowWorld.surface(s.getOverworld(), at.getX() + 24, at.getZ()), 0, 1, p.getUuid(), -1);
            DowWorld.state(s).markDirty();
            var line = gg.dowcraft.Sheets.ROLES.stream().filter(r -> r.faction().equals(race) && r.tier().equals("line")).findFirst().get();
            DowWorld.spawnSquad(p, ch, f, line, DowWorld.surface(s.getOverworld(), p.getBlockX() - 7, p.getBlockZ()));
        }); }
        if (k == 240) shot(c, "hud_" + race);
        if (k == 242) s.execute(() -> DowWorld.openHq(p, hq));
        if (k == 265) shot(c, "hq_" + race);
        if (k == 267) s.execute(() -> { for (int n = 0; n < hq.row().trains().size() && n < 4; n++) DowWorld.hqAction(p, hq.getId(), 2, n); });
        if (k == 290) { c.setScreen(null); var o = PlanTool.order("queue"); o.putBoolean("open", true); PlanTool.ask(o); }
        if (k == 310) shot(c, "queue_" + race);
        if (k == 312) { c.setScreen(null); s.execute(() -> s.getOverworld().getEntitiesByClass(gg.dowcraft.entity.WarriorEntity.class, p.getBoundingBox().expand(40), m -> p.getUuid().equals(m.owner())).stream().findFirst().ifPresent(m -> { m.setAiDisabled(true); m.damage(p.getDamageSources().generic(), 3); gg.dowcraft.apoc.world.Morale.hit(m, 14, false); p.networkHandler.requestTeleport(m.getX() + 4, m.getY(), m.getZ(), 90, 8); })); }
        if (k == 355) shot(c, "aim_" + race);
        if (k == 357) { c.setScreen(new ArmyScreen()); PlanTool.ask(PlanTool.order("army")); }
        if (k == 385) shot(c, "army_" + race);
        if (k == 390) c.scheduleStop();
    }

    private static void army(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        if (t == 50) shot(c, "39_chooser");
        if (t == 60) { c.setScreen(null); s.execute(() -> {
            gg.dowcraft.apoc.world.Match.choose(ApocClient.next());
            DowWorld.choose(p, 0, 0, 0, 3, 0);
            DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid());
            int k = 0;
            for (var r : gg.dowcraft.Sheets.ROLES) if (r.faction().equals("space_marines") && r.squadStart() > 1 && k < 4) DowWorld.spawnSquad(p, ch, 0, r, DowWorld.surface(s.getOverworld(), p.getBlockX() + 8, p.getBlockZ() + 6 * k++));
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
        }); }
        if (t == 120) { c.setScreen(new ArmyScreen()); PlanTool.ask(PlanTool.order("army")); }
        if (t == 260) { c.currentScreen.mouseClicked(c.currentScreen.width / 2.0 - 100, 50, 0); c.currentScreen.mouseClicked(c.currentScreen.width / 2.0 - 100, 70, 0); }
        if (t == 270) shot(c, "40_army");
        if (t == 275) { c.setScreen(null); c.player.setPitch(4); c.player.setYaw(90); }
        if (t == 285) { list(c, "before"); ArmyScreen.send(c); }
        if (t == 599) for (var r : gg.dowcraft.Sheets.PARTS) if (r.id().endsWith("space_marine_barracks")) Apocalypse.LOG.info("[shot] price later {}", r.cost());
        if (t == 600) { list(c, "after"); shot(c, "41_army_there"); c.setScreen(new ArmyScreen()); }
        if (t == 640) shot(c, "42_army_after");
        if (t == 640) for (int i = 0; i < 9; i++) Apocalypse.LOG.info("[shot] slot {} {}", i, p.getInventory().getStack(i));
        if (t == 642) { c.setScreen(null); s.execute(() -> gg.dowcraft.apoc.kit.Cast.press(p, 1)); }
        if (t == 665) shot(c, "43_kit");
        if (t == 670) c.scheduleStop();
    }

    private static gg.dowcraft.entity.VehicleEntity car;

    private static final net.minecraft.nbt.NbtCompound[] village = new net.minecraft.nbt.NbtCompound[2];

    private static void trade(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        if (t == 60) { c.setScreen(null); s.execute(() -> {
            gg.dowcraft.apoc.world.Match.choose(ApocClient.next());
            DowWorld.choose(p, 0, 0, 0, 3, 0);
            DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid());
            ch.hq = p.getBlockPos(); ch.bases.add(ch.hq); ch.bankReq = 500; ch.bankPow = 300;
            p.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.DIAMOND, 9));
            p.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_INGOT, 64));
            p.getInventory().insertStack(new net.minecraft.item.ItemStack(net.minecraft.item.Items.CHEST, 5));
            var row = gg.dowcraft.Sheets.VEHICLES.stream().filter(v -> v.ebps().contains("taurox")).findFirst().orElseThrow();
            car = gg.dowcraft.DowCraft.VEHICLE.create(s.getOverworld());
            car.setPosition(p.getX() + 5, p.getY(), p.getZ());
            car.setup(row.index(), 0, 0, p.getUuid());
            s.getOverworld().spawnEntity(car);
        }); }
        if (t == 260) s.execute(() -> { for (int f : gg.dowcraft.apoc.ai.Commander.all()) if (gg.dowcraft.apoc.ai.Commander.all().indexOf(f) < 3) gg.dowcraft.apoc.ai.Commander.team(f, 1); gg.dowcraft.apoc.ai.Commander.team(0, 1); gg.dowcraft.apoc.ai.Commander.all().forEach(f -> gg.dowcraft.apoc.ai.Commander.purse(f, 300, 200)); });
        if (t == 270) TradeScreen.open();
        if (t == 300) { double x = c.currentScreen.width / 2.0 - 190 + 5, y = Math.max(24, c.currentScreen.height / 2 - 108) + 97; for (int i = 0; i < 3; i++) c.currentScreen.mouseClicked(x, y, 0); for (int i = 0; i < 12; i++) c.currentScreen.mouseClicked(x + 200, y, 0); }
        if (t == 310) shot(c, "50_trade");
        if (t == 312) c.currentScreen.mouseClicked(c.currentScreen.width / 2.0 - 60, Math.max(24, c.currentScreen.height / 2 - 108) + 224, 0);
        if (t == 340) { shot(c, "51_trade_done"); Apocalypse.LOG.info("[shot] iron {} diamonds {}", p.getInventory().count(net.minecraft.item.Items.IRON_INGOT), p.getInventory().count(net.minecraft.item.Items.DIAMOND)); }
        if (t == 345) { c.setScreen(null); s.execute(() -> gg.dowcraft.apoc.kit.Garage.tell(p, car)); }
        if (t == 365) shot(c, "52_garage");
        if (t == 366) s.execute(() -> { for (int i = 0; i < 2; i++) { var n = new net.minecraft.nbt.NbtCompound(); n.putUuid("id", car.getUuid()); n.putString("what", "chest"); gg.dowcraft.apoc.kit.Garage.act(p, n); } });
        if (t == 390) shot(c, "53_garage_chests");
        if (t == 391) s.execute(() -> { var n = new net.minecraft.nbt.NbtCompound(); n.putUuid("id", car.getUuid()); n.putString("what", "open"); gg.dowcraft.apoc.kit.Garage.act(p, n); });
        if (t == 410) { shot(c, "54_cargo"); c.setScreen(null); PlanTool.ask(PlanTool.order("sides")); }
        if (t == 440) {
            shot(c, "55_sides");
            c.setScreen(null);
            s.execute(() -> { for (int i = 0; i < 2; i++) { var g = net.minecraft.entity.EntityType.VILLAGER.create(s.getOverworld()); g.refreshPositionAndAngles(p.getX() - 2.5 + i * 1.6, p.getY(), p.getZ() + 3, i == 0 ? 180 : 0, 0); g.setHeadYaw(i == 0 ? 180 : 0); g.setBodyYaw(i == 0 ? 180 : 0); g.setAiDisabled(true); g.setCustomName(net.minecraft.text.Text.literal("Imperial Governor")); g.setVillagerData(g.getVillagerData().withProfession(gg.dowcraft.apoc.world.Governor.JOB).withLevel(5)); s.getOverworld().spawnEntity(g); } });
            c.player.setYaw(20); c.player.setPitch(8);
        }
        if (t == 470) {
            shot(c, "56_governor");
            for (int i = 0; i < 2; i++) {
                var n = new net.minecraft.nbt.NbtCompound();
                n.putInt("golems", 1); n.putInt("iron", 64); n.putInt("love", 64); n.putInt("state", 1); n.putBoolean("post", i == 1); n.putInt("req", 90); n.putInt("pow", 70); n.putInt("level", 2); n.putInt("hands", 1); n.putInt("cradle", 0); n.putInt("folk", 14); n.putInt("room", 18); n.putInt("wait", 83);
                n.putIntArray("price", new int[] {100, 30, 60, 25}); n.putString("path", i == 1 ? "hive" : "");
                var l = new net.minecraft.nbt.NbtList();
                String[] q = {"hive,Hive Colony,40", "penal,Penal Colony,30", "agri,Agri Colony,25", "forge,Forge Colony,40", "fortress,Fortress Colony,40"};
                for (String x : q) { var o = new net.minecraft.nbt.NbtCompound(); o.putString("id", x.split(",")[0]); o.putString("name", x.split(",")[1]); o.putString("tip", "tip"); o.putInt("price", Integer.parseInt(x.split(",")[2])); o.putBoolean("last", i == 1); l.add(o); }
                n.put("ways", l);
                village[i] = n;
            }
            c.setScreen(new VillageScreen(village[0]));
        }
        if (t == 480) { shot(c, "57_village"); c.setScreen(new VillageScreen(village[1])); }
        if (t == 490) { shot(c, "58_village_post"); s.execute(() -> { DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid()); int k = 0; for (var r : gg.dowcraft.Sheets.ROLES) if (r.ebps().endsWith("/force_commander.rgd")) DowWorld.assign(p, 0, gg.dowcraft.DowData.localSlot(r), 0); gg.dowcraft.apoc.tech.Gear.honour(p, 9); }); PlanTool.ask(PlanTool.order("gear")); }
        if (t == 520) { shot(c, "59_gear"); s.execute(() -> gg.dowcraft.apoc.tech.Gear.test(p)); }
        if (t == 545) { shot(c, "60_gear_after"); c.setScreen(null); }
        if (t == 560) {
            shot(c, "61_gear_hand");
            c.setScreen(new ArmyScreen()); PlanTool.ask(PlanTool.order("army"));
            s.execute(() -> { for (var r : gg.dowcraft.Sheets.VEHICLES) if (r.ebps().contains("imperator") && giant == null) { giant = gg.dowcraft.DowCraft.VEHICLE.create(s.getOverworld()); giant.refreshPositionAndAngles(p.getX() - 40, p.getY(), p.getZ() + 60, 0, 0); giant.setup(r.index(), 0, 0, p.getUuid()); s.getOverworld().spawnEntity(giant); } });
        }
        if (t == 590) { shot(c, "62_army"); c.setScreen(null); c.player.setYaw(0); c.player.setPitch(-12); s.execute(() -> { if (giant != null) giant.order(giant.getBlockPos().add(90, 0, 0), null); for (var g : s.getOverworld().getEntitiesByClass(net.minecraft.entity.passive.VillagerEntity.class, p.getBoundingBox().expand(20), x -> true)) g.discard(); }); }
        for (int k = 0; k < 8; k++) if (t == 620 + k * 12) { shot(c, "63_step_" + k); if (giant != null) Apocalypse.LOG.info("[shot] giant at {} after {} ticks", giant.getPos(), t - 590); }
        if (t == 730) c.scheduleStop();
    }

    private static void list(MinecraftClient c, String when) {
        var h = c.player.raycast(192, 1, false).getPos();
        Apocalypse.LOG.info("[shot] looking at {}", h);
        for (var e : c.world.getEntities()) if (e instanceof gg.dowcraft.entity.WarriorEntity x) Apocalypse.LOG.info("[shot] {} {} squad {} is {} from the spot", when, x.getName().getString(), x.squad(), Math.round(Math.hypot(x.getX() - h.x, x.getZ() - h.z)));
    }

    /** Walks through the start screen by pressing its buttons. */
    private static void start(MinecraftClient c) {
        if (t == 60) { ChooserScreen.joinOptions = java.util.List.of(); c.setScreen(new StartScreen(true)); }
        String[] press = {"", "Space Marines", "Space Marine Chapter", "Next", "", "Next", "Back", "Back", "Back", "Back", "Necrons", "Next", "", "Back", "Back", "Chaos", "Khorne", "Next", "", "Next", "To war!"};
        int k = (t - 70) / 12, r = (t - 70) % 12;
        if (t < 70) return;
        if (k >= press.length + 8) { Apocalypse.LOG.info("[shot] done"); c.scheduleStop(); return; }
        if (r == 0 && k < press.length && !press[k].isEmpty() && c.currentScreen != null) for (var e : c.currentScreen.children()) if (e instanceof net.minecraft.client.gui.widget.ButtonWidget b && b.getMessage().getString().equals(press[k])) { b.onPress(); break; }
        if (r == 9 && (k < press.length || k == press.length + 6)) shot(c, String.format("st_%02d", k));
    }

    private static final String[] EVENTS = System.getProperty("apoc.events", "ne_weapon_fx/orbital_bombardment_pre_explosion|unit_ability_fx/doombolt_impact|eldar/abilities/eldritch_storm_ordered|necron/abilities/chronometron_startup|order_confirm_events/deep_strike_chaos|unit_impact_events/impact_fire_medium|order_confirm_events/deep_strike|tyranids/tyranid_deepstrike").split("\\|");

    private static void fx(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        if (t == 60) { c.setScreen(null); s.execute(() -> { gg.dowcraft.apoc.world.Match.choose(ApocClient.next()); DowWorld.choose(p, 0, 0, 0, 3, 0); s.getOverworld().setTimeOfDay(14500); }); c.options.hudHidden = true; }
        if (t < 140) { c.setScreen(null); return; }
        int k = (t - 140) / 70, r = (t - 140) % 70;
        if (k >= EVENTS.length) { Apocalypse.LOG.info("[shot] fx shown {} heard {} drawn {}", UaFx.shown, UaFx.heard, UaFx.drawn); c.scheduleStop(); return; }
        c.player.setPitch(18); c.player.setYaw(90);
        net.minecraft.util.math.Vec3d at = c.player.getPos().add(-11, 0, 0);
        at = new net.minecraft.util.math.Vec3d(at.x, c.world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, (int) Math.floor(at.x), (int) Math.floor(at.z)), at.z);
        if (r == 0) { UaFx.clear(); UaFx.play(EVENTS[k], at, null, 1); }
        if (r == 12 || r == 30) { shot(c, String.format("fx_%02d_%s_%d", k, EVENTS[k].substring(EVENTS[k].lastIndexOf('/') + 1), r)); Apocalypse.LOG.info("[shot] alive {}", UaFx.alive()); }
    }

    private static void tech(MinecraftClient c, IntegratedServer s, ServerPlayerEntity p) {
        String bio = "research/races/space_marines/ua_marine_health_upgrade_research";
        if (t == 60) { c.setScreen(null); s.execute(() -> {
            gg.dowcraft.apoc.world.Match.choose(ApocClient.next());
            DowWorld.choose(p, 0, 0, 0, 3, 0);
            DowState.Choice ch = DowWorld.state(s).choices.get(p.getUuid());
            int k = 0;
            for (String b : new String[] {"space_marine_hq", "space_marine_armoury", "space_marine_barracks", "space_marine_vehicle_building"}) {
                BlockPos at = p.getBlockPos().add(20 + 26 * k++, 0, 24);
                StructureEntity e = DowWorld.spawnStructure(s.getOverworld(), 0, 0, "space_marines." + b, DowWorld.surface(s.getOverworld(), at.getX(), at.getZ()), 90, 1, p.getUuid(), -1);
                if (hq == null) { hq = e; ch.hq = e.getBlockPos(); ch.bases.add(e.getBlockPos()); }
            }
            ch.bankReq = 200; ch.bankPow = 200;
            Apocalypse.LOG.info("[shot] price factor {} mult {} tier 1 {}", gg.dowcraft.world.DowWorld.costMult(s), gg.dowcraft.world.Territories.priceFactor(DowWorld.state(s)), gg.dowcraft.DowData.tierRow("space_marines", 2).cost());
            for (int g = 0; g < 2; g++) DowWorld.spawnWorker(s.getOverworld(), 0, 0, p.getUuid(), -1, p.getBlockPos().add(8 + g, 0, 8), hq.getBlockPos());
            DowWorld.spawnStructure(s.getOverworld(), 0, 0, "space_marines.space_marine_titan_facility", DowWorld.surface(s.getOverworld(), p.getBlockX() - 60, p.getBlockZ() + 60), 90, 1, p.getUuid(), -1);
            var m = Lineup.make(s.getOverworld(), "space_marines.space_marine_tactical_bolter", -1);
            m.setPosition(p.getPos()); s.getOverworld().spawnEntity(m);
        }); }
        if (t == 160) TechScreen.open(c, null);
        if (t == 190) shot(c, "20_tech");
        if (t == 192) { net.minecraft.nbt.NbtCompound n = PlanTool.order("tech_start"); n.putString("item", bio); PlanTool.ask(n); }
        if (t == 194) c.currentScreen.mouseScrolled(200, 150, 0, -5);
        if (t == 230) shot(c, "21_tech_working");
        if (t == 232 || t == 1000) for (var e : c.world.getEntities()) if (e instanceof gg.dowcraft.entity.WarriorEntity x) Apocalypse.LOG.info("[shot] {} health {} of {}, done {}", x.getName().getString(), x.getHealth(), x.getMaxHealth(), gg.dowcraft.apoc.tech.Tech.mine);
        if (t == 240) { c.setScreen(null); s.execute(() -> DowWorld.openHq(p, hq)); }
        if (t == 256) c.currentScreen.children().stream().filter(b -> b instanceof net.minecraft.client.gui.widget.ButtonWidget w && w.getMessage().getString().equals("Missions")).findFirst().ifPresent(b -> ((net.minecraft.client.gui.widget.ButtonWidget) b).onPress());
        if (t == 260) shot(c, "22_hq");
        if (t == 262) { s.execute(() -> DowWorld.openHq(p, s.getOverworld().getEntitiesByClass(StructureEntity.class, new net.minecraft.util.math.Box(hq.getBlockPos()).expand(120), e -> e.row().id().endsWith("barracks")).get(0))); }
        if (t == 282) shot(c, "23_barracks");
        if (t == 284) c.currentScreen.mouseScrolled(200, 150, 0, -9);
        if (t == 290) shot(c, "24_barracks_more");
        if (t == 300) { c.setScreen(null); s.execute(() -> DowWorld.openHq(p, s.getOverworld().getEntitiesByClass(StructureEntity.class, new net.minecraft.util.math.Box(hq.getBlockPos()).expand(200), e -> e.row().id().endsWith("titan_facility")).get(0))); }
        if (t == 330) shot(c, "26_titans");
        if (t == 332) c.setScreen(null);
        if (t == 345) shot(c, "27_hud");
        if (t == 350) c.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT);
        if (t == 365) shot(c, "28_me");
        if (t == 370) { c.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON); s.execute(() -> DowWorld.openHq(p, hq)); }
        if (t == 385) for (var e : c.currentScreen.children()) if (e instanceof net.minecraft.client.gui.widget.ButtonWidget b && b.getMessage().getString().toLowerCase().contains("worker")) { b.onPress(); break; }
        if (t == 388) for (int g = 0; g < 9; g++) c.currentScreen.mouseScrolled(200, 150, 0, -1);
        if (t == 392) { for (var e : c.currentScreen.children()) if (e instanceof net.minecraft.client.gui.widget.ButtonWidget b) Apocalypse.LOG.info("[shot] hq button {}", b.getMessage().getString()); shot(c, "29_workers"); }
        if (t == 396) c.setScreen(new gg.dowcraft.client.CodexScreen());
        if (t == 410) shot(c, "30_codex");
        for (int g = 1; g < 5; g++) { int k = g; if (t == 412 + g * 12) for (var e : c.currentScreen.children()) if (e instanceof net.minecraft.client.gui.widget.ButtonWidget b && b.getMessage().getString().equals(new String[] {"", "Units", "Vehicles", "Buildings", "Research"}[k])) { b.onPress(); break; } if (t == 420 + g * 12) shot(c, "3" + g + "_codex"); }
        if (t == 480) c.setScreen(null);
        if (t >= 490 && t < 640 && t % 3 == 0) s.execute(() -> { var at = p.getEyePos().add(p.getRotationVec(1).multiply(4)).add(p.getRandom().nextDouble() * 2 - 1, p.getRandom().nextDouble() - 0.7, 0); gg.dowcraft.apoc.world.Siege.spark(s.getOverworld(), at, p, t % 2 == 0 ? p : null); });
        if (t == 632) Apocalypse.LOG.info("[shot] spark parts {} exists {}", gg.dowcraft.apoc.files.UaEvents.get(gg.dowcraft.apoc.files.UaUnits.strikes(gg.dowcraft.apoc.world.Siege.weaponOf(p), true)), gg.dowcraft.dow.DowFiles.list("art/events/unit_impact_events/").size());
        if (t == 632) Apocalypse.LOG.info("[shot] spark {} {} shown {} heard {}", gg.dowcraft.apoc.world.Siege.weaponOf(p), gg.dowcraft.apoc.files.UaUnits.strikes(gg.dowcraft.apoc.world.Siege.weaponOf(p), true), UaFx.shown, UaFx.heard);
        if (t == 633) shot(c, "35_spark");
        // to the nearest enemy base, to look its commander in the face
        if (t == 640) s.execute(() -> { var st = DowWorld.state(s); BlockPos b = null; for (var x : st.bases) if (!x.defeated && (b == null || x.pos.isWithinDistance(new BlockPos(p.getBlockX(), x.pos.getY(), p.getBlockZ()), Math.sqrt(b.getSquaredDistance(p.getBlockX(), b.getY(), p.getBlockZ()))))) b = x.pos; if (b != null) { p.setInvulnerable(true); BlockPos g = DowWorld.surface(s.getOverworld(), b.getX() + 40, b.getZ()); p.teleport(s.getOverworld(), g.getX(), g.getY() + 1, g.getZ(), 90, 0); } });
        if (t > 900 && t < 1000) s.execute(() -> { for (var q : s.getPlayerManager().getPlayerList()) if (gg.dowcraft.apoc.ai.Avatar.is(q) && q.getWorld() == p.getWorld()) { p.teleport(s.getOverworld(), q.getX() + 3.4, q.getY(), q.getZ(), 90, 12); return; } });
        if (t == 985) { for (var q : c.world.getPlayers()) Apocalypse.LOG.info("[shot] player {} cast {}", q.getName().getString(), java.util.Arrays.toString(ApocClient.cast.get(q.getUuid()))); shot(c, "36_commander"); }
        if (t == 1010) TechScreen.open(c, "space_marines.space_marine_armoury");
        if (t == 1040) shot(c, "25_tech_done");
        if (t == 1045) c.scheduleStop();
    }

    private static gg.dowcraft.entity.StructureEntity one;

    /** Worker upgrades, the post's card, the command link, garrison. */
    private static void fresh(MinecraftClient c, net.minecraft.server.MinecraftServer s, net.minecraft.server.network.ServerPlayerEntity p) {
        if (t == 60) { c.setScreen(null); s.execute(() -> {
            gg.dowcraft.world.DowWorld.choose(p, 4, 0, 0, 2, 0);
            var ch = gg.dowcraft.world.DowWorld.state(s).choices.get(p.getUuid());
            var w = s.getOverworld();
            ch.tier = 6; ch.bankReq = 9000; ch.bankPow = 9000;
            for (int i = 1; i <= 3; i++) gg.dowcraft.apoc.tech.Tech.know(p.getUuid(), "guard/" + gg.dowcraft.apoc.tech.Extra.WORK + i);
            gg.dowcraft.apoc.tech.Tech.know(p.getUuid(), "guard/" + gg.dowcraft.apoc.tech.Extra.LINK + 1);
            gg.dowcraft.apoc.world.Remote.won(p, "guard/" + gg.dowcraft.apoc.tech.Extra.LINK + 1);
            if (ch.hq == null) { gg.dowcraft.world.DowWorld.placeSite(p, gg.dowcraft.Sheets.PARTS.stream().filter(r -> r.id().equals("guard.guard_hq")).findFirst().get(), gg.dowcraft.world.DowWorld.surface(w, p.getBlockX() + 20, p.getBlockZ() + 20), 0); for (var e : w.iterateEntities()) if (e instanceof gg.dowcraft.entity.StructureEntity x && !x.built()) x.build(1); }
            var q = new gg.dowcraft.world.DowState.Point();
            q.pos = gg.dowcraft.world.DowWorld.surface(w, ch.hq.getX() + 30, ch.hq.getZ() + 30); q.owner = ch.faction; q.number = 99; q.attacker = -1; q.ownerArmy = ch.army;
            gg.dowcraft.world.DowWorld.state(s).points.add(q);
            one = gg.dowcraft.world.DowWorld.spawnStructure(w, ch.faction, ch.army, "guard.guard_listening_post", q.pos, 0, 1, p.getUuid(), -1);
            gg.dowcraft.world.DowWorld.spawnSquad(p, ch, ch.faction, gg.dowcraft.Sheets.ROLES.stream().filter(r -> r.id().equals("guard.guard_infantry_guardsmen")).findFirst().get(), q.pos.add(6, 0, 6));
            gg.dowcraft.world.DowWorld.spawnSquad(p, ch, ch.faction, gg.dowcraft.Sheets.ROLES.stream().filter(r -> r.id().equals("guard.guard_leaders_commissar")).findFirst().get(), q.pos.add(6, 0, 6));
            for (var r : gg.dowcraft.Sheets.PARTS) if (r.faction().equals("guard") && r.kind().equals("generator")) { p.getInventory().offerOrDrop(gg.dowcraft.item.BasePartItem.of(r)); break; }
            p.teleport(w, q.pos.getX() - 9, q.pos.getY() + 3, q.pos.getZ() - 9, -45, 10);
        }); }
        if (t == 200) { shot(c, "70_post_world"); Voice.audit(); }
        if (t == 202) s.execute(() -> gg.dowcraft.apoc.world.Outposts.open(p, one));
        if (t == 222) { shot(c, "71_post"); TechScreen.open(c, "guard.guard_hq"); }
        if (t == 260) { shot(c, "72_tech"); c.setScreen(new PlanScreen()); }
        if (t == 330) { shot(c, "73_plans"); c.setScreen(null); PlanTool.ask(PlanTool.order("link_open")); }
        if (t == 355) { shot(c, "74_link"); c.setScreen(new ArmyScreen()); PlanTool.ask(PlanTool.order("army")); }
        if (t == 400) { shot(c, "75_army"); c.setScreen(null); PlanTool.ask(PlanTool.order("sides")); }
        if (t == 420) { shot(c, "76_sides"); c.scheduleStop(); }
    }

    private static net.minecraft.util.math.BlockPos base;
    private static gg.dowcraft.entity.WarriorEntity gunner;
    /** Looks at what the cloud machine cannot show: models, weapons in the hand, flashes at the muzzle, a titan, a superweapon menu. -Dapoc.seeshots=true */
    private static void see(MinecraftClient c, net.minecraft.server.MinecraftServer s, net.minecraft.server.network.ServerPlayerEntity p) {
        var w = s.getOverworld();
        if (t == 60) { c.setScreen(null); s.execute(() -> {
            int slot = 0; { var rs = gg.dowcraft.DowData.faction("guard").roles(); for (int i = 0; i < rs.size(); i++) if (rs.get(i).row().id().equals(System.getProperty("apoc.seerole", "guard.guard_leaders_captain"))) slot = i; }
            gg.dowcraft.world.DowWorld.choose(p, 4, 0, slot, 2, 0);
            p.changeGameMode(net.minecraft.world.GameMode.CREATIVE);
            base = gg.dowcraft.world.DowWorld.surface(w, p.getBlockX() + 40, p.getBlockZ() + 40);
            for (int x = -30; x <= 60; x++) for (int z = -20; z <= 20; z++) { w.setBlockState(base.add(x, -1, z), net.minecraft.block.Blocks.SMOOTH_STONE.getDefaultState(), 2); for (int y = 0; y < 8; y++) w.setBlockState(base.add(x, y, z), net.minecraft.block.Blocks.AIR.getDefaultState(), 2); }
            w.setTimeOfDay(6000);
            // 1: the Sergeant, the General, a Guardsman, side by side
            int n = 0;
            for (String id : new String[] {"guard.guard_infantry_guardsmen", "sergeant", "guard.guard_leaders_command", "commissar"}) for (var r : gg.dowcraft.Sheets.ROLES) if (r.faction().equals("guard") && (r.id().equals(id) || r.id().contains(id))) { var e = gg.dowcraft.DowCraft.WARRIOR.create(w); e.refreshPositionAndAngles(base.getX() + 0.5 + n * 2, base.getY(), base.getZ() + 6.5, 180, 0); e.setup(4, 0, gg.dowcraft.DowData.localSlot(r), p.getUuid()); e.setAiDisabled(true); e.setBodyYaw(180); e.setHeadYaw(180); w.spawnEntity(e); Apocalypse.LOG.info("[see] figure {} = {}", n, r.id()); n++; break; }
            p.teleport(w, base.getX() + 3.5, base.getY(), base.getZ() + 1.5, 0, 5);
            Apocalypse.LOG.info("[see] role {} hand {}", gg.dowcraft.world.DowWorld.playerRole(p) == null ? null : gg.dowcraft.world.DowWorld.playerRole(p).row().id(), p.getMainHandStack());
        }); }
        if (t == 140) shot(c, "80_figures");
        // 2: what is in the General's hands, seen from the front
        if (t == 142) { c.options.setPerspective(net.minecraft.client.option.Perspective.THIRD_PERSON_FRONT); c.player.getInventory().selectedSlot = 0; }
        if (t == 170) { shot(c, "81_hand_slot0"); c.player.getInventory().selectedSlot = 1; }
        if (t == 199) { var r = gg.dowcraft.item.Items2.role(c.player.getMainHandStack()); Apocalypse.LOG.info("[see] held {} mesh {}", c.player.getMainHandStack().getItem(), r == null ? null : HeldLook.of(r, gg.dowcraft.item.Items2.upgrade(c.player.getMainHandStack()), true, null)); }
        if (t == 200) { shot(c, "82_hand_slot1"); c.options.setPerspective(net.minecraft.client.option.Perspective.FIRST_PERSON); }
        if (t == 225) shot(c, "83_first_person");
        // 3: guardsmen firing, seen from the side
        if (t == 227) s.execute(() -> {
            for (int i = 0; i < 3; i++) for (var r : gg.dowcraft.Sheets.ROLES) if (r.id().equals("guard.guard_infantry_guardsmen")) { var e = gg.dowcraft.DowCraft.WARRIOR.create(w); e.refreshPositionAndAngles(base.getX() + 20.5, base.getY(), base.getZ() - 2.5 + i * 2, -90, 0); e.setup(4, 0, gg.dowcraft.DowData.localSlot(r), null); e.setHome(base.add(20, 0, 0)); e.setAiDisabled(true); e.setYaw(-90); e.setBodyYaw(-90); e.setHeadYaw(-90); w.spawnEntity(e); if (i == 1) gunner = e; }
            for (var r : gg.dowcraft.Sheets.ROLES) if (r.id().equals("orks.ork_slugga_boy")) for (int i = 0; i < 2; i++) { var e = gg.dowcraft.DowCraft.WARRIOR.create(w); e.refreshPositionAndAngles(base.getX() + 30.5, base.getY(), base.getZ() - 1.5 + i * 3, 90, 0); e.setup(2, 0, gg.dowcraft.DowData.localSlot(r), null); e.setAiDisabled(true); e.setInvulnerable(true); w.spawnEntity(e); }
            p.teleport(w, base.getX() + 21.5, base.getY() + 0.2, base.getZ() - 4.5, 0, 5);
        });
        if (t >= 296 && t < 372 && t % 6 == 2 && gunner != null) s.execute(() -> gg.dowcraft.entity.BoltEntity.fire(w, gunner, 1f, 30f, 0xffaa33));
        if (t >= 300 && t < 372 && t % 3 == 0) shot(c, "84_fire_" + (t - 300) / 3);
        if (t == 371) {
            for (var r : gg.dowcraft.DowData.faction("guard").roles()) { String me = HeldLook.of(r, -1, true, null), gu = HeldLook.of(r, -1, false, null); var m = gg.dowcraft.client.DowModels.model(r.model()); Apocalypse.LOG.info("[see] hands {} | melee {} | gun {} | weapon {} | model {}{}", r.row().id(), me, gu, gg.dowcraft.apoc.files.UaUnits.firstWeapon(r.row().ebps(), true), r.model(), me == null && m != null ? " | pieces " + String.join(",", m.meshes.keySet()) : ""); }
        }
        if (t == 371) for (String id : new String[] {"guard.guard_leaders_captain", "guard.guard_infantry_guardsmen", "guard.guard_leaders_priest"}) for (var r : gg.dowcraft.DowData.faction("guard").roles()) if (r.row().id().equals(id)) { var m = gg.dowcraft.client.DowModels.model(r.model()); if (m == null) continue; var c2 = gg.dowcraft.apoc.files.UaUnits.look(r.row().ebps(), -1, -1, r.row().upgrades()); StringBuilder b = new StringBuilder(); for (var q : gg.dowcraft.apoc.files.Held.shown(m, c2.vis() == null ? "-" : c2.vis())) b.append(q.mesh()).append('@').append(q.bone()).append(' ').append(String.format("%.2f", q.size())).append("; "); Apocalypse.LOG.info("[see] shown {} vis {} : {}", id, c2.vis(), b); }
        if (t == 372) Apocalypse.LOG.info("[see] flashes sent {} last {} | fx shown {}", gg.dowcraft.apoc.files.Flash.sent, gg.dowcraft.apoc.files.Flash.lastWhat, UaFx.shown);
        // 4: a titan from afar
        if (t == 374) s.execute(() -> { Apocalypse.LOG.info("[see] {}", gg.dowcraft.apoc.world.Spawner.spawn(p, "imperator", 1, true)); });
        if (t == 376) s.execute(() -> { for (var e : w.iterateEntities()) if (e instanceof gg.dowcraft.entity.VehicleEntity v) { v.refreshPositionAndAngles(base.getX() + 50.5, base.getY(), base.getZ() + 0.5, 90, 0); Apocalypse.LOG.info("[see] titan {} box {} x {}", v.row().id(), v.getWidth(), v.getHeight()); } p.teleport(w, base.getX() - 20.5, base.getY() + 2, base.getZ() + 0.5, -90, -15); });
        if (t == 440) shot(c, "85_titan");
        // 5: the superweapon menu
        if (t == 442) s.execute(() -> { one = gg.dowcraft.world.DowWorld.spawnStructure(w, 4, 0, "guard.guard_nuclear_facility", base.add(-10, 0, 12), 0, 1, p.getUuid(), -1); p.teleport(w, base.getX() - 10.5, base.getY() + 1, base.getZ() + 2.5, 0, 0); });
        if (t == 500) { shot(c, "86_nuclear"); s.execute(() -> gg.dowcraft.world.DowWorld.openHq(p, one)); }
        if (t == 530) { shot(c, "87_nuclear_menu"); c.scheduleStop(); }
    }
}
