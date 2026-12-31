package gg.dowcraft.apoc.world;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.rules.WorldOption;
import gg.dowcraft.entity.StructureEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Tiers and weapon upgrades take time. The price is taken when the work is done, by the mod's own code. */
public final class Research {
    private static final class Job { UUID player, building; int action, arg, left; String name; }

    private static final List<Job> jobs = new ArrayList<>();
    private static boolean finishing;

    private Research() {}

    public static void clear() { jobs.clear(); }

    /** True when the click started a job instead of happening at once. Action 6 is the next tier, 3 a batch of weapon upgrades. */
    public static boolean later(ServerPlayerEntity p, StructureEntity s, int action, int arg) {
        double slow = Match.settings().eff(WorldOption.SLOW_RESEARCH);
        if (finishing || slow <= 0 || action != 6 && action != 3) return false;
        for (Job j : jobs) if (j.building.equals(s.getUuid())) {
            p.sendMessage(Text.literal("Busy with " + j.name + ", " + time(j.left) + " left.").formatted(Formatting.YELLOW), true);
            return true;
        }
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null) return false;
        // when something is missing the mod says so itself, right away
        String race = Sheets.FACTIONS.get(c.faction).id();
        List<String> needs;
        int req, power;
        if (action == 6) {
            Sheets.TierRow r = DowData.tierRow(race, c.tier + 1);
            if (r == null) return false;
            needs = r.needs();
            var cost = DowData.price(r.cost(), DowWorld.costMult(p.getServer()));
            req = cost.getOrDefault("dowcraft:requisition", 0);
            power = cost.getOrDefault("dowcraft:power", 0);
        } else {
            int n = Math.max(1, Math.min(99, arg % 100)), what = arg / 100, role = what / 32, up = what % 32;
            if (role < 0 || role >= Sheets.ROLES.size() || up >= Sheets.ROLES.get(role).upgrades().size()) return false;
            Sheets.Upgrade u = Sheets.ROLES.get(role).upgrades().get(up);
            needs = u.needs();
            req = u.req() * n;
            power = u.power() * n;
        }
        if (!DowWorld.missingText(p, race, needs).isEmpty() || !p.isCreative() && (c.bankReq < req || c.bankPow < power)) return false;
        if (action == 6) {
            // blocks are handed over when the work begins, Requisition and Power when it is done
            var blocks = gg.dowcraft.apoc.net.Costs.tier(race, c.tier + 1);
            if (!Materials.has(p, blocks)) return true;
            if (!blocks.isEmpty()) Materials.pay(p, blocks);
        }
        Job j = new Job();
        j.player = p.getUuid();
        j.building = s.getUuid();
        j.action = action;
        j.arg = arg;
        j.name = action == 6 ? "tier " + c.tier : "weapon upgrades";
        j.left = (int) Math.max(1, Math.round((action == 6 ? gg.dowcraft.apoc.files.UaUnits.tierSeconds.getOrDefault(race + (c.tier + 1), 60f * c.tier + 30) : 15) * slow));
        jobs.add(j);
        p.sendMessage(Text.literal("Working on " + j.name + ": " + time(j.left) + ". You pay when it's done.").formatted(Formatting.GREEN), false);
        return true;
    }

    private static String time(int s) { return s >= 90 ? (s + 30) / 60 + " min" : s + " s"; }

    public static void tick(MinecraftServer server) {
        for (Job j : new ArrayList<>(jobs)) {
            if (j.left > 0 && Biomass.stall(j.player, server)) continue;
            if (j.left > 0) j.left -= gg.dowcraft.apoc.kit.Bless.ahead(j, gg.dowcraft.apoc.kit.Bless.work(j.building));
            if (j.left > 0 && --j.left > 0) continue;
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(j.player);
            if (p == null) continue;
            // the building has to be loaded, so this waits until you are back
            if (!(server.getOverworld().getEntity(j.building) instanceof StructureEntity s) || !s.isAlive()) { if (Census.get(j.building) == null) jobs.remove(j); continue; }
            jobs.remove(j);
            p.sendMessage(Text.literal("Finished: " + j.name).formatted(Formatting.GREEN), false);
            finishing = true;
            try { DowWorld.hqAction(p, s.getId(), j.action, j.arg); } finally { finishing = false; }
        }
    }

    public static NbtList write() {
        NbtList l = new NbtList();
        for (Job j : jobs) {
            NbtCompound n = new NbtCompound();
            n.putUuid("p", j.player);
            n.putUuid("b", j.building);
            n.putInt("a", j.action);
            n.putInt("r", j.arg);
            n.putInt("l", j.left);
            n.putString("n", j.name);
            l.add(n);
        }
        return l;
    }

    public static void read(NbtList l) {
        jobs.clear();
        for (int i = 0; i < l.size(); i++) {
            NbtCompound n = l.getCompound(i);
            Job j = new Job();
            j.player = n.getUuid("p");
            j.building = n.getUuid("b");
            j.action = n.getInt("a");
            j.arg = n.getInt("r");
            j.left = n.getInt("l");
            j.name = n.getString("n");
            jobs.add(j);
        }
    }
}
