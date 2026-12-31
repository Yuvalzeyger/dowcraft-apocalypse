package gg.dowcraft.apoc.mixin;

import gg.dowcraft.apoc.world.Quests;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.Events;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Events.class, remap = false)
public abstract class EventsMixin {
    @org.spongepowered.asm.mixin.Unique private static boolean apoc$more;

    /** The rule BOSS_COUNT: none, fewer, or more of them. */
    @Inject(method = "spawnBoss", at = @At("HEAD"), cancellable = true)
    private static void apoc$fewer(net.minecraft.server.world.ServerWorld w, net.minecraft.server.network.ServerPlayerEntity p, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        double k = gg.dowcraft.apoc.world.Match.server() == null ? 1 : gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BOSS_COUNT);
        if (!apoc$more && k < 1 && w.random.nextDouble() >= k) cir.setReturnValue(false);
    }

    @Inject(method = "spawnBoss", at = @At("RETURN"))
    private static void apoc$more(net.minecraft.server.world.ServerWorld w, net.minecraft.server.network.ServerPlayerEntity p, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        double k = gg.dowcraft.apoc.world.Match.server() == null ? 1 : gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BOSS_COUNT);
        if (apoc$more || k <= 1 || !cir.getReturnValue()) return;
        apoc$more = true;
        try { int n = (int) (k - 1) + (w.random.nextDouble() < k - 1 - (int) (k - 1) ? 1 : 0); for (int i = 0; i < n; i++) EventsCalls.spawnBoss(w, p); } finally { apoc$more = false; }
    }

    /** BOSS_PLACE: at the nearest point nobody holds, within 600 blocks. */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "boss", at = @At("HEAD"), argsOnly = true)
    private static net.minecraft.util.math.BlockPos apoc$where(net.minecraft.util.math.BlockPos at, net.minecraft.server.world.ServerWorld w) {
        if (gg.dowcraft.apoc.world.Match.server() == null || gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BOSS_PLACE) < 1) return at;
        gg.dowcraft.world.DowState.Point best = null;
        for (gg.dowcraft.world.DowState.Point q : gg.dowcraft.world.DowWorld.state(w.getServer()).points) if (q.owner < 0 && q.pos.isWithinDistance(at, 600) && w.isChunkLoaded(q.pos) && (best == null || q.pos.getSquaredDistance(at) < best.pos.getSquaredDistance(at))) best = q;
        return best == null ? at : best.pos.add(3, 0, 3);
    }

    /** BOSS_KIND "Monsters too": every second boss is a unit of UA's boss tier instead (greater daemons, C'tan...), made a boss the same way. */
    @Inject(method = "boss", at = @At("RETURN"), cancellable = true)
    private static void apoc$who(net.minecraft.server.world.ServerWorld w, @org.spongepowered.asm.mixin.injection.Coerce Object boss, net.minecraft.util.math.BlockPos at, String name, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<WarriorEntity> cir) {
        WarriorEntity was = cir.getReturnValue();
        if (was == null || gg.dowcraft.apoc.world.Match.server() == null || gg.dowcraft.apoc.world.Match.settings().get(gg.dowcraft.apoc.rules.WorldOption.BOSS_KIND) < 1 || w.random.nextBoolean()) return;
        java.util.List<gg.dowcraft.Sheets.RoleRow> l = gg.dowcraft.Sheets.ROLES.stream().filter(r -> r.tier().equals("boss")).toList();
        if (l.isEmpty()) return;
        gg.dowcraft.Sheets.RoleRow row = l.get(w.random.nextInt(l.size()));
        int f = -1;
        for (int i = 0; i < gg.dowcraft.Sheets.FACTIONS.size() && f < 0; i++) if (gg.dowcraft.Sheets.FACTIONS.get(i).id().equals(row.faction())) f = i;
        WarriorEntity e = gg.dowcraft.DowCraft.WARRIOR.create(w);
        if (f < 0 || e == null) return;
        e.refreshPositionAndAngles(was.getX(), was.getY(), was.getZ(), 0, 0);
        e.setup(f, 0, gg.dowcraft.DowData.localSlot(row), null);
        e.setHome(was.getBlockPos());
        e.makeBoss(was.bossName() == null || was.bossName().isEmpty() ? name : was.bossName(), 1.5f, 1.2f);
        was.discard();
        w.spawnEntity(e);
        cir.setReturnValue(e);
    }

    @Inject(method = "bossDied", at = @At("HEAD"))
    private static void apoc$prize(WarriorEntity e, DamageSource s, CallbackInfo ci) { Quests.champion(e, s); gg.dowcraft.apoc.world.Keeps.fell(e); }
}
