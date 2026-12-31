package gg.dowcraft.apoc.mixin;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.UaUnits;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mod's tables, with UA's units, buildings and tiers put in. */
@Mixin(value = Sheets.class, remap = false)
public abstract class SheetsMixin {
    @Shadow @Final @Mutable public static List<Sheets.RoleRow> ROLES;
    @Shadow @Final @Mutable public static List<Sheets.VehicleRow> VEHICLES;
    @Shadow @Final @Mutable public static List<Sheets.PartRow> PARTS;
    @Shadow @Final @Mutable public static List<Sheets.TierRow> TIERS;

    @Shadow @Final @Mutable public static List<Sheets.FactionRow> FACTIONS;
    @Shadow @Final @Mutable public static List<Sheets.WorkerRow> WORKERS;
    @Shadow @Final @Mutable public static List<Sheets.MusicRow> MUSIC;
    @Shadow @Final @Mutable public static List<Sheets.MissionRow> MISSIONS;
    @Shadow @Final @Mutable public static List<Sheets.PointRow> POINTS;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void apoc$ua(CallbackInfo ci) {
        List<Sheets.RoleRow> r = new ArrayList<>(ROLES);
        List<Sheets.VehicleRow> v = new ArrayList<>(VEHICLES);
        List<Sheets.PartRow> p = new ArrayList<>(PARTS);
        List<Sheets.TierRow> t = new ArrayList<>(TIERS);
        List<Sheets.FactionRow> f = new ArrayList<>(FACTIONS);
        List<Sheets.WorkerRow> w = new ArrayList<>(WORKERS);
        List<Sheets.MusicRow> m = new ArrayList<>(MUSIC);
        UaUnits.newcomers(f, w, p, m);
        FACTIONS = f;
        WORKERS = w;
        MUSIC = m;
        UaUnits.fill(r, v, p, t);
        UaUnits.money(p, w);
        UaUnits.bones(r, v, p, t);
        ROLES = r;
        VEHICLES = v;
        PARTS = p;
        TIERS = t;
        POINTS = gg.dowcraft.apoc.world.Villages.rows(gg.dowcraft.apoc.files.Newcomers.flags(POINTS));
        gg.dowcraft.apoc.files.Twins.add(f);
        FACTIONS = f;
        gg.dowcraft.apoc.tech.Extra.add(f, PARTS, TIERS);
        MISSIONS = gg.dowcraft.apoc.world.Quests.rows(MISSIONS);
    }
}
