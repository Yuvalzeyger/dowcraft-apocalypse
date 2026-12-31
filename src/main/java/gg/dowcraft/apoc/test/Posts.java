package gg.dowcraft.apoc.test;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.kit.Garrison;
import gg.dowcraft.apoc.kit.Leaders;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.apoc.world.Villages;
import gg.dowcraft.apoc.world.Zone;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Listening posts on points and in villages, and whatever sits in buildings. */
final class Posts {
    private static DowState.Point point, town;
    private static int number = -1;
    private static StructureEntity bunker;

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        String race = Sheets.FACTIONS.get(c.faction).id();
        if (t == 0) {
            c.bankReq = 30000; c.bankPow = 30000;
            java.util.Map<String, Integer> n = new java.util.TreeMap<>();
            for (Sheets.PartRow r : Sheets.PARTS) if (r.kind().equals("listening_post")) n.merge(r.faction() + "=" + r.id(), 1, Integer::sum);
            Play.log("POST kinds {}", n);
            Play.log("POST villages {}", Villages.places(c.hq).stream().limit(6).toList());
            java.util.Map<Integer, Integer> m = new java.util.TreeMap<>();
            for (DowState.Point q : st.points) m.merge(q.type, 1, Integer::sum);
            Play.log("POST points by type {} of {}", m, Sheets.POINTS.stream().map(r -> r.index() + r.id()).toList());
            point = st.points.stream().filter(q -> q.type == 0 && Math.hypot(q.pos.getX() - c.hq.getX(), q.pos.getZ() - c.hq.getZ()) > 60).min(java.util.Comparator.comparingDouble(q -> q.pos.getSquaredDistance(c.hq))).orElse(null);
            if (!Villages.places(c.hq).isEmpty()) {
                String[] v = Villages.places(c.hq).get(0).split(" ");
                number = Integer.parseInt(v[0]);
                town = st.points.stream().filter(q -> q.type > 0 && Math.hypot(q.pos.getX() - Integer.parseInt(v[1]), q.pos.getZ() - Integer.parseInt(v[3])) < 80).findFirst().orElse(null);
            }
            Play.log("POST point {} town {}", point == null ? null : point.pos, town == null ? null : town.pos);
        }
        if (t == 5 || t == 160) {
            DowState.Point q = t == 5 ? point : town;
            if (q == null) return;
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) w.setChunkForced((q.pos.getX() >> 4) + x, (q.pos.getZ() >> 4) + z, true);
        }
        if (t == 180 && town != null) p.teleport(w, town.pos.getX() + 6, 120, town.pos.getZ() + 6, 0, 0);
        if (t == 40 || t == 290) {
            DowState.Point q = t == 40 ? point : town;
            if (q == null) return;
            p.teleport(w, q.pos.getX() + 6, DowWorld.surface(w, q.pos.getX() + 6, q.pos.getZ() + 6).getY(), q.pos.getZ() + 6, 0, 0);
            Sheets.PartRow l = Sheets.PARTS.stream().filter(r -> r.faction().equals(race) && r.kind().equals("listening_post")).findFirst().orElseThrow();
            BlockPos at = DowWorld.surface(w, q.pos.getX() + 2, q.pos.getZ());
            gg.dowcraft.apoc.test.Play.log("POST problem {} crowded {} hq {} listed {}", gg.dowcraft.entity.Placement.problem(w, l.size(), q.pos), gg.dowcraft.apoc.world.Match.crowded(w, q.pos, l.size()), c.hq, w.getEntitiesByClass(StructureEntity.class, new net.minecraft.util.math.Box(q.pos).expand(40), x -> true).stream().map(x -> x.part() + x.getBlockPos().toShortString() + " " + x.footprint()).limit(8).toList());
            Play.log("POST zone before {} place on nobody's point {}", Zone.has(s, p.getUuid(), q.pos), DowWorld.placeSite(p, l, at, 0));
            q.owner = c.faction;
            Play.log("POST place on own point {} pos {} at {}", DowWorld.placeSite(p, l, at, 0), q.pos, at);
        }
        if (t == 60 || t == 310) for (var e : w.iterateEntities()) if (e instanceof StructureEntity x && x.part() != null && x.row() != null && x.row().kind().equals("listening_post") && !x.built()) x.build(1);
        if (t == 140 || t == 420) {
            DowState.Point q = t == 140 ? point : town;
            if (q == null) return;
            for (var e : w.iterateEntities()) if (e instanceof StructureEntity x && x.row() != null && x.row().kind().equals("listening_post") && x.squaredDistanceTo(q.pos.toCenterPos()) < 900) {
                Play.log("POST stands: built {} hp {}/{} owner {} zone {}", x.built(), x.getHealth(), x.getMaxHealth(), x.owner() != null, Zone.has(s, p.getUuid(), q.pos.add(30, 0, 0)));
                Census.Rec rr = Census.get(x.getUuid());
                Play.log("POST rec {} built {} ebp {} owner {} bubbles {}", rr != null, rr == null ? null : rr.built, rr == null ? null : rr.ebp, rr == null ? null : rr.owner, Zone.of(s, p.getUuid()));
                if (t == 140) Play.log("POST upgrades {}", Tech.of(race).stream().filter(i -> i.at().stream().anyMatch(a -> a.contains("listening"))).map(i -> i.id() + " " + i.req() + "/" + i.power()).toList());
            }
            if (t == 420) {
                Play.log("POST village: {}", Villages.state(number));
                p.getInventory().offerOrDrop(new net.minecraft.item.ItemStack(net.minecraft.item.Items.IRON_INGOT, 64));
                for (String a : new String[] {"supply", "golem", "hands", "cradle", Villages.ways(c.faction).isEmpty() ? "x" : Villages.ways(c.faction).get(0), "level", "level"}) { int r = c.bankReq, e = c.bankPow; Villages.act(p, number, a); Play.log("VILLAGE {} cost {}|{} now {}", a, r - c.bankReq, e - c.bankPow, Villages.state(number)); }
            }
        }
        if (t == 460) {
            Sheets.PartRow b = Sheets.PARTS.stream().filter(r -> r.ebps().endsWith("guard_infantry.rgd") || r.ebps().endsWith("guard_infantry")).findFirst().orElse(null);
            Play.log("BUNKER {}", b != null);
            BlockPos h = c.hq;
            p.teleport(w, h.getX() + 10, h.getY() + 1, h.getZ() + 44, 0, 0);
            if (b != null) bunker = DowWorld.spawnStructure(w, c.faction, c.army, b.id(), DowWorld.surface(w, h.getX() + 10, h.getZ() + 60), 0, 1, p.getUuid(), -1);
            for (String r : race.equals("guard") ? List.of("guard_infantry_guardsmen", "guard_leaders_commissar", "guard_leaders_priest", "guard_leaders_psyker") : List.of("space_marine_tactical_bolter", "force_commander", "chaplain")) DowWorld.spawnSquad(p, c, c.faction, Sheets.ROLES.stream().filter(x -> x.id().equals(race + "." + r)).findFirst().get(), DowWorld.surface(w, h.getX() + 10, h.getZ() + 48));
        }
        if (t == 500) {
            List<Census.Rec> l = Census.all().stream().filter(r -> p.getUuid().equals(r.owner) && r.kind == Census.Kind.WARRIOR).toList();
            Census.Rec men = l.stream().filter(r -> Leaders.takes(r.sbp)).findFirst().orElse(null);
            for (Census.Rec r : l) if (Leaders.leads(r.sbp)) Play.log("LEAD {} joins {}: {}", r.sbp, men == null ? null : men.sbp, men != null && Leaders.join(r, men));
        }
        if (t == 560) for (Census.Rec r : Census.all()) if (r.live instanceof WarriorEntity m && p.getUuid().equals(r.owner)) Play.log("MAN {} joined {} at {} heart {}", r.sbp, Leaders.joined(r), m.getBlockPos(), gg.dowcraft.apoc.world.Morale.broken(m));
        if (t == 570) {
            java.util.Map<String, List<Census.Rec>> q = new java.util.LinkedHashMap<>();
            for (Census.Rec r : Census.all()) if (r.live instanceof WarriorEntity && p.getUuid().equals(r.owner)) q.computeIfAbsent(Leaders.key(r), k -> new java.util.ArrayList<>()).add(r);
            Play.log("BUNKER built {} row {} ", bunker.built(), bunker.row());
            Play.log("BUNKER opens {}: {}", bunker != null && Garrison.opens(bunker), gg.dowcraft.apoc.kit.Hold.board(p, new java.util.ArrayList<>(q.values())));
        }
        if (t == 800) {
            Play.log("BUNKER inside {}", Garrison.write().getKeys().stream().map(k -> k + "=" + Garrison.write().getList(k, 10).size()).toList());
            for (int i = 0; i < 4; i++) { var e = gg.dowcraft.DowCraft.WARRIOR.create(w); var z = net.minecraft.entity.EntityType.HUSK.create(w); z.setPersistent(); z.refreshPositionAndAngles(bunker.getX() + 14 + i, bunker.getY() + 1, bunker.getZ() + 12, 0, 0); z.setTarget(p); w.spawnEntity(z); }
        }
        if (t == 960) { Play.log("BUNKER husks left {}", w.getEntitiesByClass(net.minecraft.entity.mob.HuskEntity.class, bunker.getBoundingBox().expand(40), x -> x.isAlive()).size()); Play.log("BUNKER out {}", Garrison.use(p, bunker)); }
        if (t == 1060) {
            Play.log("BUNKER outside again {}", Census.all().stream().filter(r -> p.getUuid().equals(r.owner) && r.live instanceof WarriorEntity).count());
            s.stop(false);
        }
    }
}
