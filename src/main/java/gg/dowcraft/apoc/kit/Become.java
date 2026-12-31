package gg.dowcraft.apoc.kit;

import gg.dowcraft.DowCraft;
import gg.dowcraft.DowData;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.world.Match;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;

/** Playing as any soldier of yours: you step into his boots, and the one you were fights on as a soldier. */
public final class Become {
    /** Players who took over an ordinary soldier. They have his strength, not an honour guard's. */
    private static final String PLAIN = "apoc_plain";

    private Become() {}

    public static boolean plain(ServerPlayerEntity p) { return p.getCommandTags().contains(PLAIN); }

    public static void register() {
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((e, src, n) -> {
            if (!(e instanceof ServerPlayerEntity p) || gg.dowcraft.apoc.ai.Avatar.is(p) || Match.server() == null || !Match.settings().on(WorldOption.NEXT_MAN) || Match.settings().on(WorldOption.ONE_LIFE)) return true;
            WarriorEntity mate = null;
            for (WarriorEntity w : p.getServerWorld().getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(48), w -> mine(p, w))) if (mate == null || w.squaredDistanceTo(p) < mate.squaredDistanceTo(p)) mate = w;
            if (mate == null) return true;
            String was = name(p);
            into(p, mate, false);
            p.sendMessage(Text.literal(was + " has fallen. You fight on as " + name(p) + ".").formatted(Formatting.RED));
            p.extinguish();
            p.timeUntilRegen = 40;
            return false;
        });
    }

    private static boolean mine(ServerPlayerEntity p, WarriorEntity w) { return w.isAlive() && p.getUuid().equals(w.owner()) && w.role() != null && !w.hasVehicle() && !w.getCommandTags().contains("apoc_waiting"); }

    private static String name(ServerPlayerEntity p) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        return c == null ? "" : DowData.faction(c.faction).role(c.slot).name();
    }

    /** The key: the soldier of yours in front of you, close enough to touch. */
    public static void ask(ServerPlayerEntity p) {
        Vec3d eye = p.getEyePos(), way = p.getRotationVec(1);
        WarriorEntity best = null;
        double low = 0.5;
        for (WarriorEntity w : p.getServerWorld().getEntitiesByClass(WarriorEntity.class, p.getBoundingBox().expand(5), w -> mine(p, w))) {
            Vec3d to = w.getBoundingBox().getCenter().subtract(eye);
            double k = to.normalize().dotProduct(way);
            if (to.length() - w.getWidth() / 2 < 4.5 && k > low) { low = k; best = w; }
        }
        if (best == null) { p.sendMessage(Text.literal("Stand right in front of one of your soldiers to take over.").formatted(Formatting.YELLOW), true); return; }
        if (p.hasVehicle()) { p.sendMessage(Text.literal("Get out of the vehicle first.").formatted(Formatting.YELLOW), true); return; }
        into(p, best, true);
        p.sendMessage(Text.literal("You are now " + name(p) + ". The one you were fights on beside you.").formatted(Formatting.GREEN), true);
    }

    /** The soldier picked on the squad's screen. */
    public static void take(ServerPlayerEntity p, WarriorEntity w) {
        String no = !mine(p, w) ? "Not him." : p.hasVehicle() ? "Get out of the vehicle first." : p.squaredDistanceTo(w) > 24 * 24 ? "Come closer to him, within 24 blocks." : null;
        if (no != null) { p.sendMessage(Text.literal(no).formatted(Formatting.YELLOW), true); return; }
        into(p, w, true);
        p.sendMessage(Text.literal("You are now " + name(p) + ". The one you were fights on beside you.").formatted(Formatting.GREEN), true);
    }

    private static void into(ServerPlayerEntity p, WarriorEntity w, boolean leave) {
        ServerWorld world = p.getServerWorld();
        DowState st = DowWorld.state(p.getServer());
        DowState.Choice c = st.choices.get(p.getUuid());
        if (c == null) return;
        Vec3d here = p.getPos(), there = w.getPos();
        float yaw = p.getYaw(), mine = p.getHealth() / Math.max(1, p.getMaxHealth()), his = Math.max(0.1f, w.getHealth() / Math.max(1, w.getMaxHealth()));
        boolean whole = plain(p);
        int slot = c.slot, up = w.rangedUp(), cut = w.meleeUp(), row = w.baseRole().row().index();
        if (leave) {
            WarriorEntity me = DowCraft.WARRIOR.create(world);
            if (me != null) {
                me.refreshPositionAndAngles(here.x, here.y, here.z, yaw, 0);
                me.setup(c.faction, c.army, slot, p.getUuid());
                me.setSquad(w.squad());
                world.spawnEntity(me);
                me.setHealth(Math.max(1, me.getMaxHealth() * mine));
                if (!whole) me.addCommandTag("apoc_honour");
                Ascend.pass(p, me);
            }
        }
        if (!leave) Ascend.died(p);
        c = st.choices.get(p.getUuid());
        Ascend.pass(w, p);
        boolean guard = w.getCommandTags().contains("apoc_honour");
        w.discard();
        // the old weapons go with the old body, the new ones come with the new one
        for (int i = 0; i < p.getInventory().size(); i++) { ItemStack s = p.getInventory().getStack(i); if (s.isOf(DowCraft.DOW_RANGED) || s.isOf(DowCraft.DOW_MELEE)) p.getInventory().setStack(i, ItemStack.EMPTY); }
        c.slot = w.slot();
        if (up >= 0 || cut >= 0) c.ups.put(row, new int[] {up, cut}); else c.ups.remove(row);
        if (guard || !Traits.honour(DowData.faction(c.faction).role(c.slot))) p.removeCommandTag(PLAIN); else p.addCommandTag(PLAIN);
        st.markDirty();
        DowWorldCalls.applyLoadout(p, c, true);
        p.teleport(world, there.x, there.y, there.z, yaw, p.getPitch());
        p.setHealth(Math.max(1, p.getMaxHealth() * his));
        world.spawnParticles(ParticleTypes.ENCHANT, there.x, there.y + 1, there.z, 30, 0.4, 0.8, 0.4, 0.5);
        world.playSound(null, p.getBlockPos(), SoundEvents.ITEM_ARMOR_EQUIP_NETHERITE.value(), SoundCategory.PLAYERS, 1, 0.8f);
    }
}
