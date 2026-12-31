package gg.dowcraft.apoc.world;

import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.Apocalypse;
import gg.dowcraft.apoc.plan.Plan;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.apoc.tech.Extra;
import gg.dowcraft.apoc.tech.Tech;
import gg.dowcraft.entity.WorkerEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** The worker remote: what your workers do now, what they could do, and buttons to change it. */
public final class Crew {
    /** What a worker is busy with; the mixin on him answers. */
    public interface Busy { String apoc$busy(); }

    public static final Item REMOTE = Registry.register(Registries.ITEM, Identifier.of(Apocalypse.ID, "worker_remote"), new Item(new Item.Settings().maxCount(1)) {
        @Override
        public TypedActionResult<ItemStack> use(World w, net.minecraft.entity.player.PlayerEntity p, Hand h) {
            if (p instanceof ServerPlayerEntity s) open(s, "");
            return TypedActionResult.success(p.getStackInHand(h));
        }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<net.minecraft.text.Text> l, net.minecraft.item.tooltip.TooltipType t) { l.add(net.minecraft.text.Text.literal("Right-click: see and change what your workers do.").formatted(net.minecraft.util.Formatting.GRAY)); }
    });

    /** dowcraft's numbers for the four jobs. */
    public static final String[] JOBS = {"", "Wood", "Coal", "Iron", "Stone"};

    private Crew() {}

    public static void register() { ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(e -> e.add(REMOTE)); }

    /** One for free, with the first Headquarters. */
    public static void gift(ServerPlayerEntity p) {
        NbtCompound had = ApocState.get(p.getServer()).tech.getCompound("remotes");
        if (had.getBoolean(p.getUuidAsString())) return;
        had.putBoolean(p.getUuidAsString(), true);
        ApocState.get(p.getServer()).tech.put("remotes", had);
        ApocState.get(p.getServer()).markDirty();
        if (!p.getInventory().contains(s -> s.isOf(REMOTE))) p.getInventory().offerOrDrop(new ItemStack(REMOTE));
    }

    private static List<WorkerEntity> mine(ServerPlayerEntity p) {
        List<WorkerEntity> l = new ArrayList<>();
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WORKER && p.getUuid().equals(r.owner) && r.live instanceof WorkerEntity k && k.isAlive()) l.add(k);
        return l;
    }

    private static String busy(WorkerEntity k) { if (k.gather() > 0) return ""; String s = ((Busy) k).apoc$busy(); return s.isEmpty() ? Jobs.doing(k) : s; }

    /** May this job be given now? */
    public static boolean can(UUID who, int faction, int job) {
        if (Workers.level(who, faction) < Workers.need(job)) return false;
        return Provisions.allowed(who, faction, job);
    }

    public static void open(ServerPlayerEntity p, String said) {
        int f = DowWorld.playerFaction(p);
        if (f < 0) return;
        String race = Sheets.FACTIONS.get(f).id();
        List<WorkerEntity> crew = mine(p);
        int step = Workers.on() ? Workers.level(p.getUuid(), f) : Extra.STEPS;
        NbtCompound n = new NbtCompound();
        n.putString("t", "workers");
        n.putString("said", said);
        n.putInt("step", step);
        n.putBoolean("steps", Workers.on());
        n.putInt("n", crew.size());
        n.putBoolean("unfinished", Trees.unfinished(race, Trees.WORKER));
        n.put("work", Jobs.list(p));
        n.putInt("deeds", Deeds.count(p));
        int[] jobs = new int[5];
        Map<String, Integer> other = new TreeMap<>();
        for (WorkerEntity k : crew) if (k.gather() > 0 && k.gather() < 5) jobs[k.gather()]++; else other.merge(busy(k), 1, Integer::sum);
        n.putIntArray("jobs", jobs);
        n.putInt("idle", other.getOrDefault("", 0));
        other.remove("");
        NbtList l = new NbtList();
        other.forEach((s, k) -> l.add(NbtString.of(k + " " + s)));
        n.put("busy", l);
        List<Integer> can = new ArrayList<>();
        for (int i = 1; i <= 4; i++) if (jobs[i] > 0 || can(p.getUuid(), f, i)) can.add(i);
        n.putIntArray("can", can);
        NbtList plans = new NbtList();
        for (Plan.Kind k : Plan.Kind.values()) if (k != Plan.Kind.BUILD && k != Plan.Kind.FILL && Workers.step(k.name(), race) <= step && Plan.Kind.suits(k.name(), race)) plans.add(NbtString.of(k.name()));
        n.put("plans", plans);
        NbtList brings = new NbtList();
        if (Workers.on()) for (int i = 1; i <= step; i++) { Tech.Item t = Tech.get(race + "/" + Extra.WORK + i); if (t != null) brings.add(NbtString.of(t.name() + ": " + String.join(" ", t.help()))); }
        n.put("brings", brings);
        Tech.Item next = Workers.on() && step < Extra.STEPS ? Tech.get(race + "/" + Extra.WORK + (step + 1)) : null;
        if (next != null) n.putString("next", next.name() + " for " + (next.req() > 0 ? next.req() + " Requisition" + (next.power() > 0 ? " and " : "") : "") + (next.power() > 0 ? next.power() + " Power" : ""));
        crew.stream().filter(k -> k.getWorld() == p.getWorld()).min(Comparator.comparingDouble(k -> k.squaredDistanceTo(p))).ifPresent(k -> n.putString("where", (int) Math.sqrt(k.squaredDistanceTo(p)) + " blocks " + way(p.getBlockPos(), k.getBlockPos())));
        PlanNet.send(p, n);
    }

    private static String way(BlockPos a, BlockPos b) {
        double t = Math.toDegrees(Math.atan2(b.getX() - a.getX(), a.getZ() - b.getZ()));
        return new String[] {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"}[Math.floorMod((int) Math.round(t / 45), 8)];
    }

    /** One worker more or fewer for a job. */
    public static void act(ServerPlayerEntity p, NbtCompound n) {
        int f = DowWorld.playerFaction(p), job = n.getInt("job");
        if (f < 0) return;
        if (n.contains("deed")) { Deeds.open(p, Deeds.act(p, n.getString("deed"))); return; }
        if (n.contains("work")) { open(p, Jobs.move(p, n.getString("work"), n.getBoolean("more"))); return; }
        open(p, job < 1 || job > 4 ? "" : move(p, f, job, n.getBoolean("more")));
    }

    public static String move(ServerPlayerEntity p, int f, int job, boolean more) {
        List<WorkerEntity> crew = mine(p);
        String name = JOBS[job].toLowerCase();
        if (!more) {
            WorkerEntity k = crew.stream().filter(x -> x.gather() == job).findFirst().orElse(null);
            if (k == null) return "Nobody gathers " + name + ".";
            k.setGather(0);
            return "One worker stops gathering " + name + ".";
        }
        if (!can(p.getUuid(), f, job)) return "Your workers can't gather " + name + " yet.";
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null || c.hq == null) return "You need a Headquarters first. That's where they bring it.";
        WorkerEntity k = crew.stream().filter(x -> x.gather() == 0 && busy(x).isEmpty()).findFirst().orElse(null);
        if (k == null) return crew.isEmpty() ? "You have no workers. Hire some at your Headquarters." : "Nobody is free. Take somebody off another job, or hire more at your Headquarters.";
        k.setGather(job);
        k.setHome(nearest(c, k.getBlockPos()));
        return "One worker goes for " + name + ".";
    }

    private static BlockPos nearest(DowState.Choice c, BlockPos at) { BlockPos b = c.hq; for (BlockPos q : c.bases) if (q.getSquaredDistance(at) < b.getSquaredDistance(at)) b = q; return b; }
}
