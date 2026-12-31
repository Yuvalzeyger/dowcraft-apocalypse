package gg.dowcraft.apoc.world;

import gg.dowcraft.DowCraft;
import gg.dowcraft.apoc.rules.WorldOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.world.GameRules;

/** What you still have after you died. By default your weapons and the codex; everything else lies where you fell. */
public final class Kept {
    private static final Map<UUID, List<ItemStack>> held = new HashMap<>();

    private Kept() {}

    public static void clear() { held.clear(); }

    private static int choice() { return (int) Match.settings().get(WorldOption.KEEP_ITEMS); }

    /** Weapons and uniform stay with the soldier: dowcraft's own rule for Survival, now for every kind of match. */
    public static boolean kit() { return choice() == 0; }

    /** dowcraft switches Minecraft's rule on whenever somebody gets his gear. */
    public static void rule(MinecraftServer s) {
        var r = s.getGameRules().get(GameRules.KEEP_INVENTORY);
        boolean on = choice() == 1;
        if (r.get() != on) r.set(on, s);
    }

    private static boolean ours(ItemStack s) {
        Identifier id = Registries.ITEM.getId(s.getItem());
        return s.isOf(DowCraft.CODEX) || id.getNamespace().equals("dowcraft_apocalypse") && (id.getPath().startsWith("arms_") || id.getPath().equals("worker_remote"));
    }

    /** Just before everything drops. */
    public static void fall(ServerPlayerEntity p) {
        if (Match.server() == null || gg.dowcraft.apoc.ai.Avatar.is(p) || choice() != 0) return;
        rule(p.getServer());
        List<ItemStack> l = new ArrayList<>();
        for (int i = 0; i < p.getInventory().size(); i++) if (ours(p.getInventory().getStack(i))) { l.add(p.getInventory().getStack(i).copy()); p.getInventory().setStack(i, ItemStack.EMPTY); }
        if (!l.isEmpty()) held.put(p.getUuid(), l);
    }

    public static void back(ServerPlayerEntity p) {
        List<ItemStack> l = held.remove(p.getUuid());
        if (l != null) for (ItemStack s : l) if (!s.isOf(DowCraft.CODEX) || !p.getInventory().contains(new ItemStack(DowCraft.CODEX))) p.getInventory().offerOrDrop(s);
    }
}
