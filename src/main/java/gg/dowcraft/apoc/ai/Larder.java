package gg.dowcraft.apoc.ai;

import gg.dowcraft.DowCraft;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.kit.Hold;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.VehicleEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.Entity;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * The computer armies' food chain when squads need food (rule FOOD), so that it can be cut:
 * every base of an army that farms has a real field beside it; while the field is wrecked the base feeds far less.
 * An attack that marches far brings a real supply vehicle; when it is destroyed the attack has nothing to eat and turns back.
 */
public final class Larder {
    /** Base place to field place; and the fields that lie wrecked, with the time they are sown again. */
    private static final Map<BlockPos, BlockPos> fields = new HashMap<>();
    private static final Map<BlockPos, Long> wrecked = new HashMap<>();
    private static final Set<String> NO_FARMS = Set.of("necrons", "daemons", "tyranids", "orks", "dark_eldar");
    public static final String SUPPLY = "apoc_supply";

    private Larder() {}

    public static void clear() { fields.clear(); wrecked.clear(); }
    public static boolean on() { return Match.settings().get(WorldOption.FOOD) > 0; }
    private static String race(int f) { return Sheets.FACTIONS.get(f).id(); }
    public static int fieldsKnown() { return fields.size(); }
    public static BlockPos field(BlockPos base) { return fields.get(base); }

    /** What a base brings to eat in a minute: 14 with its field, 4 while the field lies wrecked. Races that do not farm always 14. */
    static double yield(DowState.Base b) { return wrecked.containsKey(b.pos) ? 4 : 14; }

    /** Every five seconds: lay the fields of bases that are loaded, and look whether they still stand. */
    static void tick(ServerWorld w, DowState st) {
        if (!on()) return;
        long now = w.getTime();
        for (DowState.Base b : st.bases) {
            if (b.defeated || b.settlement || NO_FARMS.contains(race(b.faction)) || !Commander.all().contains(b.faction)) continue;
            BlockPos at = fields.get(b.pos);
            if (at == null) {
                BlockPos spot = DowWorld.surface(w, b.pos.getX() + 22, b.pos.getZ() + 12);
                if (!w.isChunkLoaded(spot) || !w.isChunkLoaded(spot.add(8, 0, 8))) continue;
                sow(w, spot);
                fields.put(b.pos, spot);
                continue;
            }
            if (!w.isChunkLoaded(at)) continue;
            // somebody who is no friend stands at the field: the base sends two squads
            if (now % 200 < 100 && !wrecked.containsKey(b.pos)) for (var p : w.getPlayers()) { int pf = DowWorld.playerFaction(p); if (pf >= 0 && pf != b.faction && !p.isCreative() && !p.isSpectator() && p.squaredDistanceTo(at.toCenterPos()) < 30 * 30 && !Commander.allies(pf, b.faction)) { Commander.guard(w, st, b.faction, pf, at); break; } }
            Long since = wrecked.get(b.pos);
            if (since != null) { if (now - since > 6000) { sow(w, at); wrecked.remove(b.pos); } continue; }
            int crops = 0;
            for (BlockPos q : BlockPos.iterate(at.add(-3, -2, -3), at.add(3, 2, 3))) if (w.getBlockState(q).getBlock() instanceof CropBlock) crops++;
            if (crops < 12) {
                wrecked.put(b.pos, now);
                for (var p : w.getPlayers()) if (p.squaredDistanceTo(at.toCenterPos()) < 100 * 100) p.sendMessage(net.minecraft.text.Text.literal("The field of " + DowWorld.armyLabel(b.faction, b.army) + " is wrecked. Their troops will go hungry until it is sown again.").formatted(net.minecraft.util.Formatting.GOLD), false);
            }
        }
    }

    /** Tests: a field here for the first base, then trampled. */
    public static String fieldTest(ServerWorld w, DowState st, BlockPos at) {
        DowState.Base b = st.bases.get(0);
        BlockPos c = DowWorld.surface(w, at.getX(), at.getZ());
        sow(w, c); fields.put(b.pos, c);
        int crops = 0;
        for (BlockPos q : BlockPos.iterate(c.add(-3, -1, -3), c.add(3, 1, 3))) if (w.getBlockState(q).getBlock() instanceof CropBlock) crops++;
        double full = Larder.yield(b);
        for (BlockPos q : BlockPos.iterate(c.add(-3, -1, -3), c.add(3, 1, 3))) if (w.getBlockState(q).getBlock() instanceof CropBlock) w.setBlockState(q, Blocks.AIR.getDefaultState());
        tick(w, st);
        return "crops " + crops + " food " + full + " -> wrecked " + Larder.yield(b);
    }

    /** Seven by seven: wheat on farmland, water in the middle. */
    private static void sow(ServerWorld w, BlockPos c) {
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            BlockPos g = DowWorld.surface(w, c.getX() + x, c.getZ() + z).down();
            if (Math.abs(g.getY() + 1 - c.getY()) > 2 || w.getBlockEntity(g) != null) continue;
            if (x == 0 && z == 0) { w.setBlockState(g, Blocks.WATER.getDefaultState()); continue; }
            w.setBlockState(g, Blocks.FARMLAND.getDefaultState().with(net.minecraft.block.FarmlandBlock.MOISTURE, 7));
            w.setBlockState(g.up(), Blocks.WHEAT.getDefaultState().with(CropBlock.AGE, 3 + w.random.nextInt(5)));
        }
    }

    /** The vehicle that carries an attack's food: the race's roomiest ground vehicle. With potions aboard from the army's third tier. */
    static Entity wagon(ServerWorld w, Commander.Army a, BlockPos at) {
        Sheets.VehicleRow best = null;
        int room = -1;
        for (Sheets.VehicleRow v : Sheets.VEHICLES) {
            if (!v.faction().equals(race(a.f)) || Sheets.FLIGHT.stream().anyMatch(x -> x.kind().equals(v.kind())) || gg.dowcraft.apoc.world.Heavy.superheavy(v.ebps()) || !Match.allowedUnit(a.f, v.ebps())) continue;
            int n = Hold.room(v.ebps());
            if (v.ebps().matches(".*(rhino|chimera|trukk|devilfish|falcon|raider|immolator|transport|carrier|wave_serpent).*")) n += 20;
            if (n > room) { room = n; best = v; }
        }
        if (best == null) return null;
        VehicleEntity v = DowCraft.VEHICLE.create(w);
        if (v == null) return null;
        v.refreshPositionAndAngles(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        v.setup(best.index(), gg.dowcraft.apoc.files.Twins.paint(a.f, 0), VehicleEntity.AUTO, null);
        v.addCommandTag(SUPPLY);
        v.setCustomName(net.minecraft.text.Text.literal("Supplies (" + v.getName().getString() + ")"));
        if (a.tier >= 4 && Match.settings().on(WorldOption.POTION_DROPPER)) {
            Hold.Bay bay = (Hold.Bay) v;
            bay.apoc$cargo(1);
            if (bay.apoc$cargo().size() > 1) { bay.apoc$cargo().setStack(0, PotionContentsComponent.createStack(Items.SPLASH_POTION, Potions.STRONG_HEALING).copyWithCount(1)); for (int i = 1; i < 4; i++) bay.apoc$cargo().setStack(i, PotionContentsComponent.createStack(Items.SPLASH_POTION, i < 3 ? Potions.STRONG_HARMING : Potions.STRONG_HEALING)); }
        }
        return v;
    }
}
