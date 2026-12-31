package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.MatchSettings;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.apoc.world.WorldMaker;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Settlement spacing, number and first invasion day in the mod's Survival mode. */
@Mixin(targets = "gg.dowcraft.world.Survival", remap = false)
public abstract class SurvivalMixin {
    @Inject(method = "cfg", at = @At("RETURN"), cancellable = true)
    private static void apoc$cfg(CallbackInfoReturnable<Sheets.SettlementRow> cir) {
        Sheets.SettlementRow r = cir.getReturnValue();
        MatchSettings s = Match.settings();
        double wide = s.get(WorldOption.DISTANCE) / 300;
        // the grid stays small enough for cells to fill in as you travel; the distance goes into spacing and start
        int cell = (int) Math.max(96, Math.min(4096, r.cellSize() * wide));
        cir.setReturnValue(new Sheets.SettlementRow(r.id(), cell, (float) Math.min(1, r.chance() * s.get(WorldOption.SETTLEMENTS)), r.allyChance(), (int) Math.max(48, r.minStartDistance() * Math.min(wide, 40)),
                r.plazaRadius(), r.startBuildings(), r.maxBuildings(), r.guards(), r.guardsPerBarracks(), r.workers(), r.pointChance(), r.pointsPerCell(), (int) s.get(WorldOption.INVASION_DAY)));
    }

    /** The mod makes five pieces of land for each spot it tries. Spots that can't work are ruled out first, without making any. */
    @Inject(method = "dryGround", at = @At("HEAD"), cancellable = true)
    private static void apoc$look(ServerWorld w, int x, int z, int r, CallbackInfoReturnable<BlockPos> cir) {
        if (!w.isChunkLoaded(x >> 4, z >> 4) && !WorldMaker.flat(w, x, z, r)) cir.setReturnValue(null);
    }
}
