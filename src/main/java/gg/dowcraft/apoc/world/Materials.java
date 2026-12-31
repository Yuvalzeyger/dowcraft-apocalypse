package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Which blocks can stand in for which. The groups are Minecraft tags in our mod's data, so they can be edited. */
public final class Materials {
    public static final List<String> GROUPS = List.of("stone", "planks", "logs", "metal_blocks", "bones", "fuel", "glass");

    private Materials() {}

    private static TagKey<Item> tag(String g) {
        return TagKey.of(RegistryKeys.ITEM, Identifier.of("dowcraft_apocalypse", "materials/" + g));
    }

    /** Items that also count as this one. */
    public static Predicate<ItemStack> match(Item item) {
        ItemStack want = new ItemStack(item);
        for (String g : GROUPS) {
            TagKey<Item> t = tag(g);
            if (want.isIn(t)) return s -> s.isOf(item) || s.isIn(t);
        }
        return s -> s.isOf(item);
    }

    public static String groupName(Item item) {
        ItemStack want = new ItemStack(item);
        for (String g : GROUPS) if (want.isIn(tag(g))) return switch (g) {
            case "stone" -> "any stone";
            case "planks" -> "any planks";
            case "logs" -> "any logs";
            case "metal_blocks" -> "any metal block";
            case "bones" -> "bone or quartz blocks";
            case "fuel" -> "coal or charcoal";
            default -> "any glass";
        };
        return null;
    }

    private static int carried(ServerPlayerEntity p, Predicate<ItemStack> m) {
        int n = 0;
        for (int i = 0; i < p.getInventory().size(); i++) if (m.test(p.getInventory().getStack(i))) n += p.getInventory().getStack(i).getCount();
        return n;
    }

    /** What the workers put in store, counting the whole group. */
    private static int stored(DowState.Choice c, Item item, Predicate<ItemStack> m) {
        if (c == null) return 0;
        if (item == DowCraft.REQUISITION) return c.bankReq;
        if (item == DowCraft.POWER) return c.bankPow;
        int n = 0;
        for (var e : c.store.entrySet()) if (m.test(new ItemStack(Registries.ITEM.get(Identifier.of(e.getKey()))))) n += e.getValue();
        return n;
    }

    /** Does he have all of it? Says what is missing when not. */
    public static boolean has(ServerPlayerEntity p, Map<String, Integer> cost) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        for (var e : cost.entrySet()) {
            Item item = Registries.ITEM.get(Identifier.of(e.getKey()));
            Predicate<ItemStack> m = match(item);
            if (p.isCreative() || carried(p, m) + stored(c, item, m) >= e.getValue()) continue;
            p.sendMessage(Text.literal("You need " + gg.dowcraft.apoc.net.Costs.words(cost) + ".").formatted(Formatting.RED), true);
            return false;
        }
        return true;
    }

    public static boolean pay(ServerPlayerEntity p, Map<String, Integer> cost) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        for (var e : cost.entrySet()) {
            Item item = Registries.ITEM.get(Identifier.of(e.getKey()));
            Predicate<ItemStack> m = match(item);
            boolean money = item == DowCraft.REQUISITION || item == DowCraft.POWER;
            if (carried(p, m) * (money ? COIN : 1) + stored(c, item, m) < e.getValue()) {
                String g = groupName(item);
                p.sendMessage(Text.literal("You need " + e.getValue() + " " + (g != null ? g : new ItemStack(item).getName().getString())).formatted(Formatting.RED), true);
                return false;
            }
        }
        if (p.isCreative()) return true;
        for (var e : cost.entrySet()) take(p, c, Registries.ITEM.get(Identifier.of(e.getKey())), e.getValue());
        return true;
    }

    public static final int COIN = gg.dowcraft.apoc.files.UaUnits.COIN;

    /** From the bank first, then coins from the pockets; what a coin is worth too much goes back into the bank. */
    public static void take(ServerPlayerEntity p, DowState.Choice c, Item item, int n) {
        Predicate<ItemStack> m = match(item);
        int left = n;
        if (item == DowCraft.REQUISITION || item == DowCraft.POWER) {
            int own = stored(c, item, m), k = Math.min(left, own);
            if (c != null) { if (item == DowCraft.REQUISITION) c.bankReq -= k; else c.bankPow -= k; }
            left -= k;
            if (left > 0) { int coins = (left + COIN - 1) / COIN, rest = coins * COIN - left; left = coins; if (c != null) { if (item == DowCraft.REQUISITION) c.bankReq += rest; else c.bankPow += rest; } }
        } else if (c != null) {
            // the exact item first, then others of the group
            for (int pass = 0; pass < 2 && left > 0; pass++) for (var it = c.store.entrySet().iterator(); it.hasNext() && left > 0; ) {
                var e = it.next();
                Item have = Registries.ITEM.get(Identifier.of(e.getKey()));
                if (pass == 0 ? have != item : !m.test(new ItemStack(have))) continue;
                int k = Math.min(left, e.getValue());
                left -= k;
                if (e.getValue() - k <= 0) it.remove(); else e.setValue(e.getValue() - k);
            }
        }
        for (int pass = 0; pass < 2 && left > 0; pass++) for (int i = 0; i < p.getInventory().size() && left > 0; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty() || (pass == 0 ? !s.isOf(item) : !m.test(s))) continue;
            int k = Math.min(left, s.getCount());
            s.decrement(k);
            left -= k;
        }
        DowWorld.state(p.getServer()).markDirty();
    }

    static { assert Items.STONE != null; }
}
