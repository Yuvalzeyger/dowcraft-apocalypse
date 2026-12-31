package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/** The player's own morale (not in UA, where you are nobody on the field): the unit you play loses heart under fire like its squad would, and you see it as a bar. */
public final class Nerve {
    private static final class State { double left = 1; long hit; boolean broken; float told = -1; }
    private static final Map<UUID, State> all = new HashMap<>();

    private Nerve() {}

    public static void clear() { all.clear(); }

    public static boolean on() { return Morale.on && Match.settings().on(WorldOption.PLAYER_MORALE); }

    /** UA's morale of the squad he plays; 0: this unit never breaks. */
    private static double most(ServerPlayerEntity p) {
        DowData.Role r = DowWorld.playerFaction(p) < 0 ? null : DowWorld.playerRole(p);
        if (r == null) return 0;
        Blueprints.Squad s = Blueprints.squad(Blueprints.squadOf(r.row().ebps()));
        return s == null ? 300 : s.morale();
    }

    public static void hit(ServerPlayerEntity p, float damage, boolean flame) {
        if (!on() || damage <= 0 || p.isCreative() || p.isSpectator() || gg.dowcraft.apoc.ai.Avatar.is(p) || gg.dowcraft.apoc.kit.Buffs.fearless(p.getUuid())) return;
        double max = most(p);
        if (max <= 0) return;
        State s = all.computeIfAbsent(p.getUuid(), k -> new State());
        s.hit = p.getServerWorld().getTime();
        s.left = Math.max(0, s.left - damage / Math.max(1, p.getMaxHealth()) * 0.6 * (300 / max) * (flame ? 2.5 : 1));
        if (s.left <= 0) s.broken = true;
    }

    public static boolean broken(UUID who) { State s = all.get(who); return s != null && s.broken; }
    public static double left(UUID who) { State s = all.get(who); return s == null ? 1 : s.left; }

    /** Once a second. */
    public static void tick(MinecraftServer server) {
        boolean on = on();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            State s = all.get(p.getUuid());
            if (!on || most(p) <= 0 || !p.isAlive()) { if (s != null) { all.remove(p.getUuid()); tell(p, -1, false); } continue; }
            if (s == null) s = all.computeIfAbsent(p.getUuid(), k -> new State());
            long now = p.getServerWorld().getTime();
            s.left = Math.min(1, s.left + (now - s.hit > 60 ? 0.08 : 0.02));
            if (s.broken && s.left >= 0.35) s.broken = false;
            // broken: he runs faster, as broken squads do
            if (s.broken) p.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 40, 0, true, false, false));
            float show = (float) (Math.round(s.left * 50) / 50.0) + (s.broken ? 2 : 0);
            if (show != s.told) { s.told = show; tell(p, (float) s.left, s.broken); }
        }
    }

    private static void tell(ServerPlayerEntity p, float left, boolean broken) {
        NbtCompound n = new NbtCompound();
        n.putString("t", "nerve");
        n.putFloat("v", left);
        n.putBoolean("b", broken);
        gg.dowcraft.apoc.plan.PlanNet.send(p, n);
    }
}
