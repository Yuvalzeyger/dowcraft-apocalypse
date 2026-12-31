package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Heat;
import gg.dowcraft.apoc.world.Siege;
import gg.dowcraft.entity.GrenadeEntity;
import gg.dowcraft.item.Grenades;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Grenades crack walls; the ones against vehicles and buildings (krak, melta) blow blocks out. */
@Mixin(GrenadeEntity.class)
public abstract class GrenadeMixin {
    @Shadow(remap = false) private Grenades.Row row;
    @Shadow(remap = false) private int faction;

    @Inject(method = "onCollision", at = @At("RETURN"))
    private void apoc$blast(HitResult hit, CallbackInfo ci) {
        GrenadeEntity g = (GrenadeEntity) (Object) this;
        if (g.getWorld() instanceof ServerWorld w && row != null && (row.effect().equals("fire") || row.ability().contains("melta"))) Heat.blast(w, hit.getPos(), g.getOwner(), faction, row.radius(), row.ability().contains("melta"));
        if (g.getWorld() instanceof ServerWorld w && row != null && row.damage() > 0) Siege.impact(w, hit.getPos(), new Siege.Gun(row.kind() == 1 ? 200 : 50, Math.min(3, row.radius())), faction, gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.DESTROY_GRENADES));
    }
}
