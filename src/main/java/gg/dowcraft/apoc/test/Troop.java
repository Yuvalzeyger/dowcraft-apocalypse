package gg.dowcraft.apoc.test;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Starters;
import gg.dowcraft.apoc.files.UaUnits;
import gg.dowcraft.apoc.kit.Cast;
import gg.dowcraft.apoc.kit.Guns;
import gg.dowcraft.apoc.kit.Squads;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Gear;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.Scale;
import gg.dowcraft.entity.BoltEntity;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.item.Ammo;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

/** Squads, leaders, heavy guns and heroes of 0.23. */
final class Troop {
    private static WarriorEntity man, foe, hero, dev;
    private static final List<WarriorEntity> red = new ArrayList<>(), blue = new ArrayList<>();
    private static long began;
    private static int fought;
    private static int casts;

    private static void log(String s, Object... a) { Play.log("TROOP " + s, a); }
    private static Sheets.RoleRow role(String id) { return Sheets.ROLES.stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow(); }
    private static int rounds;
    private static int bolts(ServerWorld w) { int n = 0; for (var e : w.iterateEntities()) if (e instanceof BoltEntity) n++; return n; }

    private static void fight(ServerWorld w, BlockPos at) {
        red.clear(); blue.clear();
        for (int i = 0; i < 8; i++) { red.add(Fix.put(w, 0, "space_marines.space_marine_tactical_bolter", at.add(0, 0, i * 2), null)); blue.add(Fix.put(w, 1, "chaos.chaos_marine_bolter", at.add(14, 0, i * 2), null)); }
        for (WarriorEntity r : red) { r.setTarget(blue.get(0)); } for (WarriorEntity r : blue) r.setTarget(red.get(0));
        began = w.getTime();
    }

    static void tick(MinecraftServer s, ServerPlayerEntity p, int t) {
        ServerWorld w = s.getOverworld();
        DowState st = DowWorld.state(s);
        DowState.Choice c = st.choices.get(p.getUuid());
        BlockPos h = c.hq;
        if (t == 2) {
            c.bankReq = c.bankPow = 9000; c.tier = 4;
            Match.settings().set(WorldOption.SLOW_RESEARCH, 0.05);
            p.teleport(w, h.getX() + 20, h.getY() + 1, h.getZ() + 20, 0, 0); p.setInvulnerable(true);
            int n = 0;
            for (Sheets.RoleRow r : Sheets.ROLES) if (r.tier().equals("leader")) n++;
            log("leader rows {} of {}", n, Sheets.ROLES.size());
            for (String id : new String[] {"space_marines.space_marine_tactical_bolter", "guard.guard_infantry_guardsmen", "eldar.eldar_banshees", "orks.ork_slugga_boy"}) log("leads {}: {} max {} | starts as {}", id, UaUnits.leads(role(id).ebps()).stream().map(x -> UaUnits.nameOf("attrib/" + x.ebp() + ".rgd") + " " + x.req() + "/" + x.power()).toList(), UaUnits.squad(role(id).ebps()), DowData.faction(role(id).faction()).roles().get(Starters.sergeant(DowData.faction(role(id).faction()), DowData.localSlot(role(id)))).row().id());
            for (Sheets.RoleRow r : Sheets.ROLES) if (Guns.setup(r, -1) > 0) log("setup {} {} s, gun {}", r.id(), Guns.setup(r, -1), UaUnits.firstWeapon(r.ebps(), false));
            StringBuilder only = new StringBuilder();
            for (Sheets.RoleRow r : Sheets.ROLES) if (Guns.only(r)) only.append(r.id()).append(' ');
            log("gun only: {}", only);
            DowWorld.spawnSquad(p, c, c.faction, role("space_marines.space_marine_tactical_bolter"), DowWorld.surface(w, h.getX() + 26, h.getZ() + 20));
        }
        if (t == 10) {
            man = w.getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(20), m -> p.getUuid().equals(m.owner())).get(0);
            log("squad {} of {} hp {}", Squads.members(p.getUuid(), 0, man.squad()).size(), Squads.most(man), man.getMaxHealth());
            int b = c.bankReq, q = c.bankPow;
            log("lead: {} paid {}/{}", Squads.run(p, man, "lead", ""), b - c.bankReq, q - c.bankPow);
            log("again: {}", Squads.run(p, man, "lead", ""));
            log("apothecary: {}", Squads.run(p, man, "lead", "apothecary_leader"));
            log("third: {}", Squads.run(p, man, "lead", "banner_bearer_leader"));
            for (int i = 0; i < 9; i++) { b = c.bankReq; log("man: {} paid {}", Squads.run(p, man, "man", ""), b - c.bankReq); }
            for (int i = 0; i < 4; i++) { b = c.bankReq; log("arm: {} paid {}", Squads.run(p, man, "arm", "0"), b - c.bankReq); }
        }
        if (t == 110) {
            var l = Squads.members(p.getUuid(), 0, man.squad());
            log("now {}: {}", l.size(), l.stream().map(m -> m.baseRole().row().id().replaceAll(".*\\.", "") + (m.leader() ? "*" : "") + " " + (int) m.getMaxHealth() + " up" + m.rangedUp()).toList());
            hero = Fix.put(w, 0, "space_marines.force_commander", DowWorld.surface(w, h.getX() + 28, h.getZ() + 24), p.getUuid());
            Squads.open(p, man, "");
        }
        if (t == 120) {
            for (int i = 0; i < 7; i++) Gear.test1(p);
            log("attach: {}", Squads.run(p, man, "with", hero.getUuidAsString()));
            log("send away: {}", Squads.run(p, man, "away", hero.getUuidAsString()));
            var n = new net.minecraft.nbt.NbtCompound(); n.putString("unit", "force_commander"); n.putString("what", "hold"); Squads.hero(p, n);
            log("powers {}", Cast.powers(p, hero));
            foe = Fix.put(w, 1, "chaos.chaos_marine_bolter", DowWorld.surface(w, h.getX() + 20, h.getZ() + 34), null); foe.setAiDisabled(true);
        }
        if (t == 140) { casts = Cast.casts; p.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, foe.getEyePos()); hero.refreshPositionAndAngles(foe.getX() + 4, foe.getY(), foe.getZ(), 0, 0); for (var e : Cast.powers(p, hero)) { String id = ((net.minecraft.nbt.NbtCompound) e).getString("id"); log("bid {}: {}", id, Cast.bid(p, hero, id)); } log("casts +{}", Cast.casts - casts); hero.discard(); foe.discard(); }
        // your own heavy gun
        if (t == 150) { c.slot = DowData.localSlot(role("space_marines.space_marine_devastator")); p.getInventory().clear(); gg.dowcraft.apoc.mixin.DowWorldCalls.applyLoadout(p, c, true); for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isOf(DowCraft.DOW_RANGED)) p.getInventory().selectedSlot = i; ItemStack g = p.getMainHandStack(); log("me {} gun {} magazine {} loaded {}", DowWorld.playerRole(p).row().id(), g, Ammo.spec(g), Ammo.loaded(g)); p.setPitch(-30); }
        if (t >= 160 && t <= 300 && t % 20 == 0) log("t{} cooling {} deployed {} reloading {}", t, p.getItemCooldownManager().getCooldownProgress(DowCraft.DOW_RANGED, 0), Guns.deployed(p), Ammo.reloading(p));
        if (t >= 160 && t <= 300) p.getItemCooldownManager().update();
        if (t >= 160 && t <= 300 && !p.getItemCooldownManager().isCoolingDown(DowCraft.DOW_RANGED)) { boolean ok = p.getMainHandStack().use(w, p, Hand.MAIN_HAND).getResult().isAccepted(); if (ok) fought++; }
        if (t == 160 || t == 200 || t == 240 || t == 300 || t == 350) log("t{} shots {} speed {} loaded {}", t, fought, p.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED), Ammo.loaded(p.getMainHandStack()));
        // a computer's
        if (t == 360) { dev = Fix.put(w, 4, "guard.guard_heavy_weapons_team_support", DowWorld.surface(w, h.getX() - 40, h.getZ() - 40), null); foe = Fix.put(w, 1, "chaos.chaos_marine_bolter", DowWorld.surface(w, h.getX() - 26, h.getZ() - 40), null); foe.setAiDisabled(true); foe.setInvulnerable(true); dev.setTarget(foe); log("team setup {}", Guns.setup(dev.role().row(), -1)); }
        if (t > 360 && t < 560 && t % 20 == 0) log("t{} team at {} {} last shot {} ago", t, dev.getBlockX(), dev.getBlockZ(), w.getTime() - dev.lastShot());
        if (t == 560) { dev.discard(); foe.discard(); Match.settings().set(WorldOption.FIRE_RATE, 0); fight(w, DowWorld.surface(w, h.getX() - 60, h.getZ() + 60)); }
        if (t > 560 && t < 6000 && began > 0 && t % 5 == 0) {
            boolean r = red.stream().noneMatch(WarriorEntity::isAlive), b = blue.stream().noneMatch(WarriorEntity::isAlive);
            if (r || b) { log("fight with fire rate {}: {} s, left {} / {}, most bolts {}", Match.settings().get(WorldOption.FIRE_RATE), (w.getTime() - began) / 20.0, red.stream().filter(WarriorEntity::isAlive).count(), blue.stream().filter(WarriorEntity::isAlive).count(), Guns.most); red.forEach(WarriorEntity::discard); blue.forEach(WarriorEntity::discard); Guns.most = 0; began = 0; if (++rounds < 6) { Match.settings().set(WorldOption.FIRE_RATE, rounds % 2); fight(w, DowWorld.surface(w, h.getX() - 60, h.getZ() + 60)); } else s.stop(false); }
        }
        if (t == 6000) { log("no end: {} {}", red.stream().filter(WarriorEntity::isAlive).count(), blue.stream().filter(WarriorEntity::isAlive).count()); s.stop(false); }
    }
}
