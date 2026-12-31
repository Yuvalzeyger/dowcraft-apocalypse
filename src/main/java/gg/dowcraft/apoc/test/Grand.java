package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.net.Costs;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.apoc.world.Zone;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Health, damage, prices in blocks, control bubbles, monsters on points, research time. */
final class Grand {
    private static StructureEntity post;
    private static DowState.Point point;

    private static WarriorEntity man(ServerWorld w, String id, BlockPos at) {
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.id().equals(id)) {
            WarriorEntity e = DowCraft.WARRIOR.create(w);
            e.refreshPositionAndAngles(at, 0, 0);
            int f = 0;
            for (int i = 0; i < Sheets.FACTIONS.size(); i++) if (Sheets.FACTIONS.get(i).id().equals(r.faction())) f = i;
            e.setup(f, 0, DowData.localSlot(r), null);
            return e;
        }
        return null;
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        if (t == 5) {
            p.setInvulnerable(true);
            for (Sheets.RoleRow r : Sheets.ROLES) {
                WarriorEntity e = man(w, r.id(), c.hq);
                if (e == null || e.role() == null) continue;
                StringBuilder b = new StringBuilder();
                for (LivingEntity v : new LivingEntity[] {man(w, "space_marines.space_marine_tactical_bolter", c.hq), man(w, "guard.guard_infantry_guardsmen", c.hq), EntityType.ENDERMAN.create(w), EntityType.WARDEN.create(w), p}) {
                    if (v == null) { b.append(" -"); continue; }
                    b.append(String.format(" %s:%.1f", v instanceof WarriorEntity x ? x.role().name() : v.getType().getUntranslatedName(), Scale.damage(v, w.getDamageSources().mobAttack(e))));
                }
                Play.log("man {} hp {} melee{}", r.id(), Math.round(e.getMaxHealth()), b);
            }
            for (DowData.Faction f : java.util.stream.IntStream.range(0, 9).mapToObj(DowData::faction).toList()) for (DowData.Vehicle v : f.vehicles()) Play.log("vehicle {} hp {} range {}", v.row().id(), Math.round(v.mcHealth()), Math.round(v.shotRange()));
            for (int f = 0; f < 9; f++) { Costs.serve(f); for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals(Sheets.FACTIONS.get(f).id())) Play.log("cost {} {} {}", r.id(), r.kind(), r.cost()); Costs.done(); }
            Play.log("bubbles {}", Zone.of(s, p.getUuid()));
            BlockPos h = c.hq;
            for (int d : new int[] {50, 95, 105, 150}) Play.log("{} out {}, up {}", d, Zone.has(s, p.getUuid(), h.add(d, 0, 0)), Zone.has(s, p.getUuid(), h.add(0, d, 0)));
            Sheets.PartRow g = Sheets.PARTS.stream().filter(r -> r.faction().equals("space_marines") && r.kind().equals("generator")).findFirst().orElseThrow();
            Play.log("build far away: {}", DowWorld.placeSite(p, g, DowWorld.surface(w, h.getX() + 140, h.getZ()), 0));
            Play.log("build close: {}", DowWorld.placeSite(p, g, DowWorld.surface(w, h.getX() + 40, h.getZ()), 0));
            Sheets.PartRow l = Sheets.PARTS.stream().filter(r -> r.faction().equals("space_marines") && r.kind().equals("listening_post")).findFirst().orElseThrow();
            post = DowWorld.spawnStructure(w, c.faction, c.army, l.id(), DowWorld.surface(w, h.getX() + 90, h.getZ()), 0, 1, p.getUuid(), -1);
            point = new DowState.Point();
            point.pos = DowWorld.surface(w, h.getX() + 60, h.getZ() + 40);
            point.owner = c.faction;
            point.number = 99;
            point.attacker = -1;
            st.points.add(point);
            c.bankReq = 3000;
            c.bankPow = 3000;
            if (Boolean.getBoolean("apoc.night")) for (int i = 0; i < 6; i++) { var z = EntityType.HUSK.create(w); z.setPersistent(); z.refreshPositionAndAngles(DowWorld.surface(w, h.getX() + (i < 3 ? 76 : 44), h.getZ() + (i < 3 ? i * 2 : 40)), 0, 0); w.spawnEntity(z); }
            p.refreshPositionAndAngles(h.getX() + 60, h.getY() + 2, h.getZ() + 10, 0, 0);
            w.getChunkManager().updatePosition(p);
        }
        if (t == 6) for (Sheets.PartRow r : Sheets.PARTS) if (r.faction().equals("space_marines") && (r.kind().equals("research") || r.kind().equals("trainer"))) DowWorld.spawnStructure(w, c.faction, c.army, r.id(), DowWorld.surface(w, c.hq.getX() - 30 - r.index() % 4 * 22, c.hq.getZ() + 60), 0, 1, p.getUuid(), -1);
        if (t == 60) {
            Play.log("with a listening post: {} , 140 out now {}", Zone.of(s, p.getUuid()), Zone.has(s, p.getUuid(), c.hq.add(138, 0, 0)));
            for (var e : w.iterateEntities()) if (e instanceof StructureEntity x && x.part().equals("hq") && x.owner() != null) { DowWorld.hqAction(p, x.getId(), 6, 0); Play.log("tier now {}", c.tier); break; }
        }
        if (t == 100) {
            net.minecraft.nbt.NbtCompound n = new net.minecraft.nbt.NbtCompound();
            n.putString("do", "drop");
            n.putLong("at", c.hq.add(700, 0, 0).asLong());
            Play.log("drop on unmapped land: {}", gg.dowcraft.apoc.world.Mapped.act(p, n));
            n.putLong("at", c.hq.add(-70, 0, 30).asLong());
            Play.log("drop on mapped land: {}", gg.dowcraft.apoc.world.Mapped.act(p, n));
            gg.dowcraft.world.DowWorld.spawnSquad(p, c, c.faction, Sheets.ROLES.stream().filter(r -> r.id().equals("space_marines.space_marine_tactical_bolter")).findFirst().get(), c.hq.add(0, 0, 40));
        }
        if (t == 140) {
            net.minecraft.nbt.NbtCompound n = gg.dowcraft.apoc.world.Mapped.tell(p);
            Play.log("map: {} tiles, {} icons, {} powers", n.getLongArray("k").length, n.getList("icons", 10).size(), n.getList("powers", 10).size());
            gg.dowcraft.apoc.world.Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.GLOBAL_REACH, 0);
            for (var r : gg.dowcraft.apoc.world.Census.all()) if (r.live instanceof WarriorEntity m && m.owner() != null) { n = new net.minecraft.nbt.NbtCompound(); n.putString("do", "march"); n.putInt("n", r.squad); n.putLong("at", c.hq.add(0, 0, 420).asLong()); Play.log("march squad {}: {}", r.squad, gg.dowcraft.apoc.world.Mapped.act(p, n)); break; }
            gg.dowcraft.apoc.world.Match.settings().set(gg.dowcraft.apoc.rules.WorldOption.GLOBAL_REACH, 1);
        }
        if (t > 140 && t % 400 == 0) { StringBuilder b = new StringBuilder(); for (var r : gg.dowcraft.apoc.world.Census.all()) if (r.owner != null && r.kind == gg.dowcraft.apoc.world.Census.Kind.WARRIOR) b.append(" ").append((int) (r.x - c.hq.getX())).append(",").append((int) (r.z - c.hq.getZ())); Play.log("troops at{} tiles {}", b, gg.dowcraft.apoc.world.Mapped.tell(p).getLongArray("k").length); }
        if (t > 60 && t % 400 == 0) Play.log("t={} post health {} of {}, point owner {}, tier {}, bank {} {}", t / 20, post.getHealth(), post.getMaxHealth(), point.owner, c.tier, c.bankReq, c.bankPow);
        if (t == 2400) s.stop(false);
    }
}
