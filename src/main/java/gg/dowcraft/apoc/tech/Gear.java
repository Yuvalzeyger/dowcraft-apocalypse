package gg.dowcraft.apoc.tech;

import gg.dowcraft.DowData;
import gg.dowcraft.Sheets;
import gg.dowcraft.apoc.files.Blueprints;
import gg.dowcraft.apoc.files.UaFiles;
import gg.dowcraft.apoc.mixin.DowWorldCalls;
import gg.dowcraft.apoc.plan.PlanNet;
import gg.dowcraft.apoc.world.Census;
import gg.dowcraft.dow.Rgd;
import gg.dowcraft.entity.WarriorEntity;
import gg.dowcraft.world.DowState;
import gg.dowcraft.world.DowWorld;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Vec3d;

/** Hero levels and wargear. Bought at UA's price, or taken with an Honour, which champions leave behind. */
public final class Gear {
    /** What some of it costs in relics on top. */
    public static final Map<String, Integer> RELICS = new HashMap<>();
    private static final Map<UUID, Integer> honours = new HashMap<>();

    /** What a boss leaves: one level for a commander of your choice, or for yourself. */
    public static final net.minecraft.item.Item HONOUR = net.minecraft.registry.Registry.register(net.minecraft.registry.Registries.ITEM, net.minecraft.util.Identifier.of("dowcraft_apocalypse", "honour"),
        new net.minecraft.item.Item(new net.minecraft.item.Item.Settings().maxCount(16).fireproof().rarity(net.minecraft.util.Rarity.EPIC).component(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)));
    /** Wargear left on the field when its owner fell: he takes it up again at a Headquarters, for a price. */
    private static final Map<UUID, Map<String, java.util.LinkedHashSet<String>>> lost = new HashMap<>();
    private static final java.util.regex.Pattern LEVEL = java.util.regex.Pattern.compile("commander_level(\\d)");

    private Gear() {}

    static NbtCompound writeLost() { NbtCompound n = new NbtCompound(); lost.forEach((u, m) -> { NbtCompound o = new NbtCompound(); m.forEach((k, l) -> { NbtList a = new NbtList(); l.forEach(x -> a.add(NbtString.of(x))); o.put(k, a); }); n.put(u.toString(), o); }); return n; }
    static void readLost(NbtCompound n) { lost.clear(); for (String u : n.getKeys()) { NbtCompound o = n.getCompound(u); for (String k : o.getKeys()) for (var e : o.getList(k, 8)) lost.computeIfAbsent(UUID.fromString(u), x -> new HashMap<>()).computeIfAbsent(k, x -> new java.util.LinkedHashSet<>()).add(e.asString()); } }

    private static int level(String id) { var m = LEVEL.matcher(id); return m.find() ? Integer.parseInt(m.group(1)) : 0; }
    /** How far this commander has come. */
    static int level(UUID player, String unit) { int n = 0; for (Tech.Item i : Tech.gear(unit)) if (Tech.of(player).contains(i.id())) n = Math.max(n, level(i.id())); return n; }

    /** One level up, for good, with all the wargear that level opens. Where two pieces rule each other out, you choose yourself. */
    private static boolean raise(ServerPlayerEntity p, String unit, String who) {
        List<Tech.Item> l = Tech.gear(unit);
        Set<String> have = Tech.of(p.getUuid());
        Tech.Item next = l.stream().filter(i -> level(i.id()) > 0 && !have.contains(i.id())).min(java.util.Comparator.comparingInt(i -> level(i.id()))).orElse(null);
        int now = next == null ? 9 : level(next.id());
        java.util.List<String> got = new java.util.ArrayList<>();
        if (next != null) { Tech.gain(p, next); got.add(next.name()); }
        // pieces that name no level are spread over the ladder in UA's own order
        List<Tech.Item> gear = l.stream().filter(i -> level(i.id()) == 0).toList(), free = gear.stream().filter(i -> i.needs().stream().noneMatch(n -> level(n) > 0)).toList();
        int choices = 0;
        for (int round = 0; round < 3; round++) for (Tech.Item i : gear) {
            if (have.contains(i.id()) || Tech.blocked(i, have) != null || !i.needs().stream().filter(n -> n.startsWith("tech:")).allMatch(n -> have.contains(n.substring(5)))) continue;
            int at = free.indexOf(i);
            if (at >= 0 && l.stream().anyMatch(x -> level(x.id()) > 0) && 1 + at * 7 / Math.max(1, free.size()) > now) continue;
            boolean rival = gear.stream().anyMatch(o -> o != i && !have.contains(o.id()) && (o.not().contains(i.id()) || i.not().contains(o.id())));
            if (rival) { if (round == 0) choices++; continue; }
            Tech.gain(p, i);
            got.add(i.name());
        }
        if (got.isEmpty()) return false;
        if (choices > 0) { honours.merge(p.getUuid(), 1, Integer::sum); got.add("one piece of your choice (army panel, Commanders)"); }
        p.sendMessage(Text.literal(who + (who.equals("You") ? " rise" : " rises") + (next == null ? "" : " to level " + now) + ": ").formatted(Formatting.GOLD).append(Text.literal(String.join(", ", got)).formatted(Formatting.YELLOW)), false);
        p.getServerWorld().playSound(null, p.getBlockPos(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.PLAYERS, 1, 1);
        Tech.tell(p);
        // a commander who has to choose between pieces: the window opens at once
        if (choices > 0) tell(p, who + " may choose one piece of wargear.");
        return true;
    }

    /** In this war levels and wargear come from Honours (bosses roam and leave them). Otherwise they are bought, as in UA. */
    public static boolean honourWar() {
        var set = gg.dowcraft.apoc.world.Match.settings();
        return set.get(gg.dowcraft.apoc.rules.WorldOption.BOSS_COUNT) > 0 && set.get(gg.dowcraft.apoc.rules.WorldOption.BOSS_PRIZE) <= 1;
    }

    /** A commander falls: his levels stay, his wargear lies on the field. */
    public static void fell(net.minecraft.entity.LivingEntity e) {
        if (e.getWorld().isClient) return;
        UUID owner;
        String unit;
        if (e instanceof ServerPlayerEntity p) {
            DowData.Role r = DowWorld.playerRole(p);
            if (r == null) return;
            owner = p.getUuid();
            unit = Blueprints.base(r.row().ebps());
        } else if (e instanceof WarriorEntity w && w.owner() != null && w.baseRole() != null) {
            owner = w.owner();
            unit = Blueprints.base(w.baseRole().row().ebps());
            // another of his kind still stands, so the wargear is still in the field
            for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && !r.id.equals(w.getUuid()) && owner.equals(r.owner) && r.ebp.equals(unit)) return;
        } else return;
        java.util.LinkedHashSet<String> l = new java.util.LinkedHashSet<>();
        for (Tech.Item i : Tech.gear(unit)) if (level(i.id()) == 0 && Tech.of(owner).contains(i.id())) l.add(i.id());
        if (l.isEmpty()) return;
        Tech.lose(owner, l);
        lost.computeIfAbsent(owner, k -> new HashMap<>()).computeIfAbsent(unit, k -> new java.util.LinkedHashSet<>()).addAll(l);
        ServerPlayerEntity p = e.getServer().getPlayerManager().getPlayer(owner);
        if (p == null) return;
        bare(p, unit);
        p.sendMessage(Text.literal("The levels stay, the wargear is lost for now. Take it up again at a Headquarters: army panel, Commanders, " + price(p, unit) + " Requisition.").formatted(Formatting.YELLOW), false);
    }

    private static int price(ServerPlayerEntity p, String unit) { return 20 * (int) Math.max(3, Math.round((3 + 4 * level(p.getUuid(), unit)) * DowWorld.costMult(p.getServer()))); }

    /** Back to the plain weapon. */
    private static void bare(ServerPlayerEntity p, String unit) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c != null) for (Sheets.RoleRow r : Sheets.ROLES) if (Blueprints.base(r.ebps()).equals(unit) && c.ups.containsKey(r.index())) c.ups.put(r.index(), new int[] {0, 0});
    }

    private static String rearm(ServerPlayerEntity p, String unit) {
        Map<String, java.util.LinkedHashSet<String>> m = lost.getOrDefault(p.getUuid(), Map.of());
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (!m.containsKey(unit) || c == null) return "";
        int cost = price(p, unit);
        if (!p.isCreative()) {
            if (c.bases.stream().noneMatch(b -> b.isWithinDistance(p.getBlockPos(), 80))) return "Only at one of your Headquarters.";
            if (c.bankReq < cost) return "Costs " + cost + " Requisition.";
            c.bankReq -= cost;
        }
        java.util.LinkedHashSet<String> l = m.remove(unit);
        Tech.regain(p.getUuid(), l);
        for (String i : l) if (Tech.get(i) != null) done(p, Tech.get(i));
        return "All " + l.size() + (l.size() == 1 ? " piece" : " pieces") + " of wargear are back.";
    }

    static void clear() { honours.clear(); lost.clear(); }
    static NbtCompound write() { NbtCompound n = new NbtCompound(); honours.forEach((u, k) -> n.putInt(u.toString(), k)); return n; }
    static void read(NbtCompound n) { for (String k : n.getKeys()) honours.put(UUID.fromString(k), n.getInt(k)); }

    public static void honour(ServerPlayerEntity p, int n) {
        p.getInventory().offerOrDrop(new ItemStack(HONOUR, n));
        p.sendMessage(Text.literal(n == 1 ? "You earned an Honour" : "You earned " + n + " Honours").formatted(Formatting.GOLD).append(Text.literal(". Right-click one of your commanders with it, or use it on yourself: a level for good, with its wargear.").formatted(Formatting.YELLOW)), false);
    }

    /** Who can carry wargear: you, and every kind of commander you have in the field. Unit, and who stands for it. */
    private static Map<String, UUID> heroes(ServerPlayerEntity p) {
        Map<String, UUID> m = new LinkedHashMap<>();
        DowData.Role me = DowWorld.playerRole(p);
        if (me != null) m.put(Blueprints.base(me.row().ebps()), p.getUuid());
        for (Census.Rec r : Census.all()) if (r.kind == Census.Kind.WARRIOR && p.getUuid().equals(r.owner)) m.putIfAbsent(r.ebp, r.id);
        m.keySet().removeIf(k -> Tech.gear(k).isEmpty());
        return m;
    }

    public static void tell(ServerPlayerEntity p, String said) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        Set<String> have = Tech.of(p.getUuid());
        NbtCompound n = new NbtCompound();
        n.putString("t", "gear");
        n.putString("said", said);
        n.putInt("honours", honours.getOrDefault(p.getUuid(), 0));
        n.putInt("req", p.isCreative() ? 99999 : c == null ? 0 : c.bankReq);
        n.putInt("pow", p.isCreative() ? 99999 : c == null ? 0 : c.bankPow);
        n.putFloat("cost", DowWorld.costMult(p.getServer()));
        NbtList l = new NbtList();
        if (c != null) for (var e : heroes(p).entrySet()) {
            NbtCompound o = new NbtCompound();
            o.putString("unit", e.getKey());
            o.putBoolean("you", e.getValue().equals(p.getUuid()));
            o.putBoolean("busy", Tech.busy(e.getValue()));
            var gone = lost.getOrDefault(p.getUuid(), Map.of()).get(e.getKey());
            if (gone != null) { o.putInt("lost", gone.size()); o.putInt("rearm", price(p, e.getKey())); }
            NbtList items = new NbtList();
            Set<String> built = Tech.built(p);
            for (Tech.Item i : Tech.gear(e.getKey())) {
                NbtCompound q = new NbtCompound();
                q.putString("id", i.id());
                q.putBoolean("have", have.contains(i.id()));
                q.putLong("left", Tech.left(p.getUuid(), i.id()));
                Tech.Item no = Tech.blocked(i, have);
                NbtList stop = new NbtList();
                for (String s : Tech.stops(i, have, built, c.tier)) stop.add(NbtString.of(s));
                if (no != null) stop.add(NbtString.of("you chose " + no.name()));
                q.put("stop", stop);
                items.add(q);
            }
            o.put("items", items);
            l.add(o);
        }
        n.put("l", l);
        PlanNet.send(p, n);
    }

    public static void act(ServerPlayerEntity p, NbtCompound n) { if (n.getBoolean("rearm")) { tell(p, rearm(p, n.getString("unit"))); return; } tell(p, n.contains("item") ? buy(p, n.getString("unit"), n.getString("item"), n.getBoolean("honour")) : ""); }

    private static String buy(ServerPlayerEntity p, String unit, String id, boolean honour) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        Tech.Item i = Tech.get(id);
        UUID who = c == null ? null : heroes(p).get(unit);
        if (i == null || who == null || !i.at().contains("unit:" + unit)) return "He isn't in the field.";
        if (!gg.dowcraft.apoc.world.Match.allowed(c.faction, "research", i.id())) return "The match rules don't allow that.";
        Set<String> have = Tech.of(p.getUuid());
        if (have.contains(id) || Tech.busy(p.getUuid(), id)) return "";
        Tech.ask(p);
        List<String> stop = Tech.stops(i, have, Tech.built(p), c.tier);
        if (!stop.isEmpty()) return "Needs: " + String.join(", ", stop);
        if (Tech.blocked(i, have) != null) return "You chose " + Tech.blocked(i, have).name() + " instead.";
        if (honour) {
            if (honours.getOrDefault(p.getUuid(), 0) < 1) return "You have no free choice left.";
            honours.merge(p.getUuid(), -1, Integer::sum);
            Tech.gain(p, i);
            return i.name() + " is yours.";
        }
        if (honourWar() && !p.isCreative()) return "In this war levels and wargear come from Honours: kill a boss and give his Honour to a commander. (With bosses off, or another boss prize, they are bought as in UA.)";
        if (Tech.busy(who)) return "One thing at a time.";
        if (!p.isCreative()) {
            double k = DowWorld.costMult(p.getServer());
            int r = (int) Math.round(i.req() * k), w = (int) Math.round(i.power() * k);
            double[] relics = {RELICS.getOrDefault(id, 0), 0, 0};
            if (c.bankReq < r || c.bankPow < w) return "Costs " + r + " Requisition and " + w + " Power.";
            String no = Stock.refuse(p, relics);
            if (no != null) return no;
            Map<String, Integer> blocks = gg.dowcraft.apoc.net.Costs.extra(i);
            if (!blocks.isEmpty() && (!gg.dowcraft.apoc.world.Materials.has(p, blocks) || !gg.dowcraft.apoc.world.Materials.pay(p, blocks))) return "Also takes " + gg.dowcraft.apoc.net.Costs.words(blocks) + ".";
            c.bankReq -= r;
            c.bankPow -= w;
            Stock.take(p, relics);
            DowWorld.state(p.getServer()).markDirty();
        }
        Tech.start(p.getUuid(), who, i);
        return i.name() + " is being made ready.";
    }

    /** For the pictures: every free thing there is. */
    public static void test1(ServerPlayerEntity p) { DowData.Role r = DowWorld.playerRole(p); if (r != null) raise(p, Blueprints.base(r.row().ebps()), "You"); }
    public static void test(ServerPlayerEntity p) { for (var e : new java.util.ArrayList<>(heroes(p).keySet())) for (int k = 0; k < 7; k++) raise(p, e, "You"); tell(p, ""); }

    // ---- once he has it

    /** Which weapon of a hardpoint he holds: every piece of wargear for it moves him one on. */
    static void done(ServerPlayerEntity p, Tech.Item i) {
        DowState.Choice c = DowWorld.state(p.getServer()).choices.get(p.getUuid());
        if (c == null) return;
        for (int h = 1; h <= 2; h++) for (Sheets.RoleRow r : Sheets.ROLES) {
            String base = Blueprints.base(r.ebps()), type = "default_weapon_modifier_hardpoint" + h;
            if (!r.faction().equals(i.race()) || i.effects().stream().noneMatch(e -> e.type().equals(type) && e.target().equals(base))) continue;
            int n = 1;
            for (String t : Tech.of(p.getUuid())) { Tech.Item o = Tech.get(t); if (o != null) for (Tech.Effect e : o.effects()) if (e.type().equals(type) && e.target().equals(base)) { n += (int) Math.round(e.value()); break; } }
            Sheets.Upgrade u = weapon(r, h, n);
            if (u == null) continue;
            int[] have = DowWorld.upgradesOf(p, r.index()).clone();
            have[u.melee() ? 1 : 0] = u.index();
            c.ups.put(r.index(), have);
            DowData.Role me = DowWorld.playerRole(p);
            if (me != null && me.row() == r) DowWorldCalls.giveOwn(p, r, u);
            for (Census.Rec x : Census.all()) if (p.getUuid().equals(x.owner) && x.live instanceof WarriorEntity w && w.baseRole() != null && w.baseRole().row() == r) w.setUpgrades(u.melee() ? w.rangedUp() : u.index(), u.melee() ? u.index() : w.meleeUp());
        }
        String name = i.name().toLowerCase(java.util.Locale.ROOT);
        DowData.Role me = DowWorld.playerRole(p);
        if (me != null && i.at().contains("unit:" + Blueprints.base(me.row().ebps()))) {
            if (carries(p, name.contains("teleport") ? "teleport" : "jump")) {}
            else if (name.contains("teleport")) p.getInventory().offerOrDrop(tool("teleport", "Teleporter", Items.ECHO_SHARD));
            else if (name.contains("jump pack") || name.contains("wings") || name.contains("boosta")) p.getInventory().offerOrDrop(tool("jump", i.name(), Items.FIREWORK_ROCKET));
        }
        DowWorld.state(p.getServer()).markDirty();
    }

    private static Sheets.Upgrade weapon(Sheets.RoleRow r, int h, int n) {
        byte[] b = UaFiles.read(r.ebps());
        if (b == null) return null;
        String w = Rgd.parse(b).str("combat_ext", "hardpoints", "hardpoint_0" + h, "weapon_table", "weapon_0" + Math.min(9, n), "weapon");
        if (w == null || w.isBlank()) return null;
        String base = Blueprints.base(w);
        return r.upgrades().stream().filter(u -> Blueprints.base(u.weapon()).equals(base)).findFirst().orElse(null);
    }

    private static boolean carries(ServerPlayerEntity p, String what) { for (int k = 0; k < p.getInventory().size(); k++) { NbtComponent d = p.getInventory().getStack(k).get(DataComponentTypes.CUSTOM_DATA); if (d != null && d.copyNbt().getString("apoc_gear").equals(what)) return true; } return false; }

    private static ItemStack tool(String what, String name, net.minecraft.item.Item look) {
        ItemStack s = new ItemStack(look);
        NbtCompound n = new NbtCompound();
        n.putString("apoc_gear", what);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        s.set(DataComponentTypes.ITEM_NAME, Text.literal(name).formatted(Formatting.GOLD));
        s.set(DataComponentTypes.MAX_STACK_SIZE, 1);
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    public static void register() {
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register((p, w, hand, e, hit) -> {
            ItemStack s = p.getStackInHand(hand);
            if (!s.isOf(HONOUR) || !(e instanceof WarriorEntity u) || !p.getUuid().equals(u.owner())) return net.minecraft.util.ActionResult.PASS;
            if (w.isClient) return net.minecraft.util.ActionResult.SUCCESS;
            String unit = u.baseRole() == null ? "" : Blueprints.base(u.baseRole().row().ebps());
            if (Tech.gear(unit).isEmpty()) p.sendMessage(Text.literal("Only a commander can carry this.").formatted(Formatting.RED), true);
            else if (raise((ServerPlayerEntity) p, unit, u.role() == null ? "He" : u.role().name())) { if (!p.isCreative()) s.decrement(1); }
            else p.sendMessage(Text.literal("He has nothing left to learn.").formatted(Formatting.YELLOW), true);
            return net.minecraft.util.ActionResult.SUCCESS;
        });
        UseItemCallback.EVENT.register((p, w, hand) -> {
            ItemStack s = p.getStackInHand(hand);
            if (!s.isOf(HONOUR)) return TypedActionResult.pass(s);
            if (p instanceof ServerPlayerEntity q) {
                DowData.Role r = DowWorld.playerRole(q);
                String unit = r == null ? "" : Blueprints.base(r.row().ebps());
                if (Tech.gear(unit).isEmpty()) q.sendMessage(Text.literal("You don't play a commander. Right-click one of yours with it.").formatted(Formatting.RED), true);
                else if (raise(q, unit, "You")) { if (!q.isCreative()) s.decrement(1); }
                else q.sendMessage(Text.literal("You have nothing left to learn.").formatted(Formatting.YELLOW), true);
            }
            return TypedActionResult.success(s, w.isClient);
        });
        UseItemCallback.EVENT.register((p, w, hand) -> {
            ItemStack s = p.getStackInHand(hand);
            NbtComponent d = s.get(DataComponentTypes.CUSTOM_DATA);
            if (d == null || !d.contains("apoc_gear")) return TypedActionResult.pass(s);
            if (p.getItemCooldownManager().isCoolingDown(s.getItem())) return TypedActionResult.fail(s);
            if (p instanceof ServerPlayerEntity q) {
                if (d.copyNbt().getString("apoc_gear").equals("teleport")) {
                    var hit = q.raycast(32, 1, false);
                    Vec3d to = hit.getPos().subtract(q.getRotationVec(1).multiply(0.6));
                    q.getServerWorld().spawnParticles(ParticleTypes.REVERSE_PORTAL, q.getX(), q.getY() + 1, q.getZ(), 60, 0.4, 0.9, 0.4, 0.1);
                    q.requestTeleport(to.x, to.y + (hit instanceof net.minecraft.util.hit.BlockHitResult b && b.getSide() == net.minecraft.util.math.Direction.UP ? 0.2 : 0), to.z);
                    q.fallDistance = 0;
                    q.getServerWorld().spawnParticles(ParticleTypes.REVERSE_PORTAL, to.x, to.y + 1, to.z, 60, 0.4, 0.9, 0.4, 0.1);
                    q.getServerWorld().playSound(null, q.getBlockPos(), SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1, 0.7f);
                    q.getItemCooldownManager().set(s.getItem(), 400);
                } else {
                    Vec3d l = q.getRotationVec(1);
                    q.setVelocity(l.x * 1.7, Math.max(0.75, l.y * 1.2 + 0.6), l.z * 1.7);
                    q.velocityModified = true;
                    q.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.SLOW_FALLING, 50, 0, true, false));
                    q.getServerWorld().spawnParticles(ParticleTypes.FLAME, q.getX(), q.getY() + 0.6, q.getZ(), 40, 0.2, 0.3, 0.2, 0.08);
                    q.getServerWorld().playSound(null, q.getBlockPos(), SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 1.4f, 0.6f);
                    q.getItemCooldownManager().set(s.getItem(), 160);
                }
            }
            return TypedActionResult.success(s, w.isClient);
        });
    }

    /** Enemy commanders grow with their army: a level or two for every tier, and the wargear those levels open. */
    public static void army(int f, int tier, Set<String> tech) {
        String race = Stock.race(f);
        java.util.regex.Pattern level = java.util.regex.Pattern.compile("commander_level(\\d)");
        for (Sheets.RoleRow r : Sheets.ROLES) if (r.faction().equals(race) && r.tier().equals("commander")) {
            List<Tech.Item> l = Tech.gear(Blueprints.base(r.ebps()));
            for (Tech.Item i : l) { var m = level.matcher(i.id()); if (m.find() && Integer.parseInt(m.group(1)) <= tier * 3 / 2) tech.add(i.id()); }
            for (int k = 0; k < 2; k++) for (Tech.Item i : l) if (!level.matcher(i.id()).find() && !tech.contains(i.id()) && Tech.blocked(i, tech) == null && i.needs().stream().filter(x -> x.startsWith("tech:")).allMatch(x -> tech.contains(x.substring(5)))) { tech.add(i.id()); break; }
        }
    }
}
