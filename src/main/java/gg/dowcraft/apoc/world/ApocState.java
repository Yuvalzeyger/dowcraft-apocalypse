package gg.dowcraft.apoc.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.dowcraft.apoc.rules.MatchSettings;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

/** Everything we save with a world, kept apart from the mod's own save. */
public final class ApocState extends PersistentState {
    public MatchSettings settings;
    /** Set once a world has gone through setup, so old worlds can be told apart. */
    public boolean known;
    public boolean bonusGiven;
    public String finished = "";
    public double matchTime;
    public JsonObject scriptData = new JsonObject();
    public JsonObject sides = new JsonObject();
    public long lastExpansion;
    public NbtList census = new NbtList();
    public NbtList training = new NbtList();
    public NbtList research = new NbtList();
    public NbtCompound tech = new NbtCompound();
    public NbtCompound mapped = new NbtCompound();
    public JsonObject commander = new JsonObject(), outer = new JsonObject();
    /** Holes players made in their own walls on purpose; builders leave them open. */
    public final java.util.Set<Long> doors = new java.util.HashSet<>();
    /** How far each enemy base's wall has got, and which side came first. */
    public final java.util.Map<Integer, Integer> walls = new java.util.HashMap<>(), wallSide = new java.util.HashMap<>();

    private static final Type<ApocState> TYPE = new Type<>(ApocState::new, ApocState::read, null);

    public static ApocState get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "dowcraft_apocalypse");
    }

    /** Buildings every army lost, for the Demolition rule. */
    public final java.util.Map<Integer, Integer> fallen = new java.util.HashMap<>();

    private static ApocState read(NbtCompound n, RegistryWrapper.WrapperLookup lookup) {
        ApocState s = new ApocState();
        if (n.contains("settings")) s.settings = MatchSettings.read(n.getString("settings"));
        s.known = n.getBoolean("known");
        s.bonusGiven = n.getBoolean("bonus");
        s.finished = n.getString("finished");
        s.matchTime = n.getDouble("time");
        s.scriptData = json(new String(n.getByteArray("script"), java.nio.charset.StandardCharsets.UTF_8));
        s.sides = json(n.getString("sides"));
        s.lastExpansion = n.getLong("expansion");
        s.census = n.getList("census", 10);
        s.training = n.getList("training", 10);
        s.research = n.getList("research", 10);
        s.tech = n.getCompound("tech");
        s.mapped = n.getCompound("mapped");
        Income.read(n.getCompound("income"));
        s.commander = json(new String(n.getByteArray("commander"), java.nio.charset.StandardCharsets.UTF_8));
        s.outer = json(new String(n.getByteArray("outer"), java.nio.charset.StandardCharsets.UTF_8));
        for (long l : n.getLongArray("doors")) s.doors.add(l);
        int[] lost = n.getIntArray("fallen");
        for (int i = 0; i + 1 < lost.length; i += 2) s.fallen.put(lost[i], lost[i + 1]);
        int[] f = n.getIntArray("walls");
        for (int i = 0; i + 2 < f.length; i += 3) { s.walls.put(f[i], f[i + 1]); s.wallSide.put(f[i], f[i + 2]); }
        return s;
    }

    private static JsonObject json(String s) {
        try {
            return s.isEmpty() ? new JsonObject() : JsonParser.parseString(s).getAsJsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    @Override
    public NbtCompound writeNbt(NbtCompound n, RegistryWrapper.WrapperLookup lookup) {
        Match.beforeSave(this);
        if (settings != null) n.putString("settings", settings.write().toString());
        n.putBoolean("known", known);
        n.putBoolean("bonus", bonusGiven);
        n.putString("finished", finished);
        n.putDouble("time", matchTime);
        n.putByteArray("script", scriptData.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        n.putString("sides", sides.toString());
        n.putLong("expansion", lastExpansion);
        n.put("census", census);
        n.put("training", training);
        n.put("research", research);
        n.put("tech", tech);
        n.put("mapped", mapped);
        n.put("income", Income.write());
        n.putByteArray("commander", commander.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        n.putByteArray("outer", outer.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        n.putIntArray("fallen", fallen.entrySet().stream().flatMap(k -> java.util.stream.Stream.of(k.getKey(), k.getValue())).mapToInt(Integer::intValue).toArray());
        n.putLongArray("doors", doors.stream().mapToLong(Long::longValue).toArray());
        n.putIntArray("walls", walls.keySet().stream().flatMap(k -> java.util.stream.Stream.of(k, walls.get(k), wallSide.getOrDefault(k, 0))).mapToInt(Integer::intValue).toArray());
        return n;
    }

    @Override
    public boolean isDirty() {
        return true;
    }
}
