package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.entity.WarriorEntity;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;

/** A use for kroot hound meat: cook it, or feed it to your troops. Kroot love it. */
public final class Food {
    public static final Item COOKED = Registry.register(Registries.ITEM, Identifier.of(Apocalypse.ID, "cooked_hound_meat"),
            new Item(new Item.Settings().food(new FoodComponent.Builder().nutrition(7).saturationModifier(0.8f).build())));

    private Food() {}

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FOOD_AND_DRINK).register(e -> e.add(COOKED));
        Crew.register();
        Villages.register();
        gg.dowcraft.apoc.ai.Avatar.register();
        Governor.register();
        Keeps.register();
        gg.dowcraft.apoc.kit.Arms.register();
        gg.dowcraft.apoc.tech.Gear.register();
        BigVillages.register();
        gg.dowcraft.apoc.kit.Garage.register();
        UseEntityCallback.EVENT.register((p, w, hand, e, hit) -> {
            ItemStack s = p.getStackInHand(hand);
            boolean cooked = s.isOf(COOKED);
            if (!(e instanceof WarriorEntity u) || !cooked && !s.isOf(DowCraft.HOUND_MEAT) || u.owner() == null || !u.owner().equals(p.getUuid())) return ActionResult.PASS;
            if (w.isClient) return ActionResult.SUCCESS;
            boolean kroot = u.baseRole() != null && Blueprints.base(u.baseRole().row().ebps()).contains("kroot");
            if (!cooked && !kroot || u.getHealth() >= u.getMaxHealth() && !kroot) return ActionResult.PASS;
            u.heal(kroot ? 14 : 8);
            // eating prey makes Kroot stronger, as in Dawn of War
            if (kroot) u.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, 20 * 60, 0));
            if (!p.isCreative()) s.decrement(1);
            w.playSound(null, u.getBlockPos(), SoundEvents.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.8f, 0.9f);
            ((ServerWorld) w).spawnParticles(ParticleTypes.HEART, u.getX(), u.getY() + 2, u.getZ(), 4, 0.3, 0.2, 0.3, 0);
            return ActionResult.SUCCESS;
        });
    }
}
