package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.item.BasePartItem;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;

/** The command link: hire, build and command from anywhere, around the place where the war began for you. */
public final class Remote {
    private Remote() {}

    private static int level(ServerPlayerEntity p) { return Extra.level(Tech.of(p.getUuid()), Extra.LINK); }
    private static boolean is(ItemStack s) { NbtComponent d = s.get(DataComponentTypes.CUSTOM_DATA); return d != null && d.copyNbt().getBoolean("apoc_link"); }
    /** Has the third step and carries the thing: posts can be upgraded from afar. */
    static boolean has(ServerPlayerEntity p) { return level(p) >= 3 && p.getInventory().contains(Remote::is); }

    /** Where he started: his first Headquarters, for good. */
    private static BlockPos start(ServerPlayerEntity p, DowState.Choice c) {
        ApocState a = ApocState.get(p.getServer());
        NbtCompound n = a.tech.getCompound("starts");
        String k = p.getUuidAsString();
        if (!n.contains(k)) { BlockPos b = c.bases.isEmpty() ? c.hq : c.bases.get(0); if (b == null) return null; n.putLong(k, b.asLong()); a.tech.put("starts", n); a.markDirty(); }
        return BlockPos.fromLong(n.getLong(k));
    }

    public static void register() {
        UseItemCallback.EVENT.register((p, w, hand) -> {
            ItemStack s = p.getStackInHand(hand);
            if (!is(s)) return TypedActionResult.pass(s);
            if (p instanceof ServerPlayerEntity q) open(q);
            return TypedActionResult.success(s);
        });
    }

    /** Research is done: the thing itself, or a word about its new reach. */
    public static void won(ServerPlayerEntity p, String id) {
        if (!id.contains(Extra.LINK)) return;
        if (!p.getInventory().contains(Remote::is)) give(p);
        p.sendMessage(Text.literal(level(p) >= Extra.LINKS ? "Your command link has no limit any more." : "Your command link reaches " + Extra.REACH[level(p)] + " blocks from where you started. Hold it and right-click.").formatted(Formatting.GOLD), false);
    }

    private static void give(ServerPlayerEntity p) {
        ItemStack s = new ItemStack(Items.RECOVERY_COMPASS);
        NbtCompound n = new NbtCompound();
        n.putBoolean("apoc_link", true);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        s.set(DataComponentTypes.ITEM_NAME, Text.literal("Command link").formatted(Formatting.GOLD));
        s.set(DataComponentTypes.MAX_STACK_SIZE, 1);
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        p.getInventory().offerOrDrop(s);
    }

    /** Lost it? Opening your Headquarters by hand gives you another. */
    public static void again(ServerPlayerEntity p) { if (level(p) > 0 && !p.getInventory().contains(Remote::is)) give(p); }

    private static final Set<Long> held = new HashSet<>();

    /** The heart of the base stays awake while its owner has the link, so orders are carried out at once. */
    static void tick(MinecraftServer s, ServerWorld w, DowState st) {
        if (s.getTicks() % 200 >= 20) return;
        for (ServerPlayerEntity p : s.getPlayerManager().getPlayerList()) {
            DowState.Choice c = st.choices.get(p.getUuid());
            if (c == null || c.hq == null || level(p) == 0) continue;
            Mapped.wake(w, c.hq, 4);
        }
    }

    private static boolean reaches(ServerPlayerEntity p, BlockPos start, double x, double z) { return start != null && Math.hypot(x - start.getX(), z - start.getZ()) <= Extra.REACH[level(p)]; }

    /** Orders for this building go through his link. */
    public static boolean covers(ServerPlayerEntity p, StructureEntity s) { DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid()); return c != null && level(p) > 0 && p.getInventory().contains(Remote::is) && reaches(p, start(p, c), s.getX(), s.getZ()); }

    private static void open(ServerPlayerEntity p) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || level(p) == 0) { say(p, "The link is dead. Research it at your Headquarters (K)."); return; }
        BlockPos start = start(p, c);
        NbtCompound n = new NbtCompound();
        n.putString("t", "link");
        n.putInt("reach", Extra.REACH[level(p)]);
        n.putInt("req", c.bankReq);
        n.putInt("pow", c.bankPow);
        n.putBoolean("away", p.getServerWorld() != p.getServer().getOverworld());
        NbtList b = new NbtList();
        for (Census.Rec r : Census.all()) {
            if (r.kind != Census.Kind.BUILDING || !p.getUuid().equals(r.owner) || !reaches(p, start, r.x, r.z)) continue;
            var row = gg.dowcraft.apoc.files.Blueprints.building(r.ebp, r.faction);
            if (row == null || !row.kind().equals("hq") && !row.kind().equals("listening_post")) continue;
            NbtCompound o = new NbtCompound();
            o.putString("id", r.id.toString());
            o.putString("name", (row.kind().equals("hq") ? "Headquarters" : "Listening post") + ", x " + (int) r.x + " z " + (int) r.z);
            o.putBoolean("hq", row.kind().equals("hq"));
            b.add(o);
        }
        n.put("houses", b);
        NbtList l = new NbtList();
        for (int i = 0; i < p.getInventory().size(); i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (!(s.getItem() instanceof BasePartItem k) || k.row(s) == null) continue;
            NbtCompound o = new NbtCompound();
            o.putInt("slot", i);
            o.putString("name", s.getName().getString());
            l.add(o);
        }
        n.put("parts", l);
        PlanNet.send(p, n);
    }

    public static void act(ServerPlayerEntity p, String what, NbtCompound n) {
        MinecraftServer s = p.getServer();
        DowState.Choice c = DowWorld.state(s).choices.get(p.getUuid());
        if (c == null || level(p) == 0 || !p.getInventory().contains(Remote::is)) return;
        ServerWorld w = s.getOverworld();
        BlockPos start = start(p, c);
        if (what.equals("open")) { open(p); return; }
        if (p.getServerWorld() != w) { say(p, "The link only works in the Overworld."); return; }
        if (what.equals("house")) {
            Census.Rec r = Census.get(java.util.UUID.fromString(n.getString("id")));
            if (r == null || !p.getUuid().equals(r.owner) || !reaches(p, start, r.x, r.z)) return;
            Mapped.wake(w, r.pos(), 3);
            w.getChunk(r.pos());
            if (!(r.live instanceof StructureEntity x) || !x.isAlive()) { say(p, "No answer yet. Try again in a moment."); return; }
            if (x.row() != null && x.row().kind().equals("listening_post")) Outposts.open(p, x); else DowWorld.openHq(p, x);
        }
        if (what.equals("place")) {
            BlockPos at = BlockPos.fromLong(n.getLong("at"));
            int i = n.getInt("slot");
            ItemStack k = i < 0 || i >= p.getInventory().size() ? ItemStack.EMPTY : p.getInventory().getStack(i);
            Sheets.PartRow row = k.getItem() instanceof BasePartItem b ? b.row(k) : null;
            if (row == null) { say(p, "You no longer carry that building."); return; }
            if (!reaches(p, start, at.getX(), at.getZ())) { say(p, "Out of the link's reach: " + Extra.REACH[level(p)] + " blocks from where you started."); return; }
            Mapped.wake(w, at, 3);
            w.getChunk(at);
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) w.getChunk((at.getX() >> 4) + x, (at.getZ() >> 4) + z);
            if (DowWorld.placeSite(p, row, DowWorld.surface(w, at.getX(), at.getZ()), 0) && !p.isCreative()) k.decrement(1);
        }
    }

    private static void say(ServerPlayerEntity p, String s) { p.sendMessage(Text.literal(s).formatted(Formatting.RED), true); }
}
