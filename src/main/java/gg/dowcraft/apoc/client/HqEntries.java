package gg.dowcraft.apoc.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;

/** The mod's menu lines are a private record, so we read and copy them by their parts. */
public final class HqEntries {
    private static RecordComponent[] parts;
    private static Constructor<?> make;

    private HqEntries() {}

    private static Object part(Object e, String name) {
        try {
            if (parts == null) {
                parts = e.getClass().getRecordComponents();
                Class<?>[] t = new Class<?>[parts.length];
                for (int i = 0; i < t.length; i++) t[i] = parts[i].getType();
                make = e.getClass().getDeclaredConstructor(t);
                make.setAccessible(true);
            }
            for (RecordComponent c : parts) if (c.getName().equals(name)) {
                Method m = c.getAccessor();
                m.setAccessible(true);
                return m.invoke(e);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        return null;
    }

    public static String heading(Object e) { return part(e, "heading") instanceof String s ? s : null; }
    public static String name(Object e) { return part(e, "name") instanceof String s ? s : ""; }
    public static String sub(Object e) { return part(e, "sub") instanceof String s ? s : ""; }
    public static boolean enabled(Object e) { return part(e, "enabled") instanceof Boolean b && b; }
    public static int action(Object e) { return part(e, "action") instanceof Integer i ? i : -1; }
    public static int arg(Object e) { return part(e, "arg") instanceof Integer i ? i : -1; }

    public static Object forbid(Object e) {
        try {
            part(e, "name");
            Object[] v = new Object[parts.length];
            for (int i = 0; i < v.length; i++) {
                String n = parts[i].getName();
                v[i] = n.equals("sub") ? "Not allowed by the match rules" : n.equals("state") ? "Off" : n.equals("enabled") ? (Object) false : part(e, n);
            }
            return make.newInstance(v);
        } catch (ReflectiveOperationException | RuntimeException x) {
            return e;
        }
    }

    /** Adds a cost the original menu knows nothing of to the line under the name. */
    public static Object note(Object e, String text, boolean poor) {
        try {
            part(e, "name");
            Object[] v = new Object[parts.length];
            for (int i = 0; i < v.length; i++) {
                String n = parts[i].getName();
                Object o = part(e, n);
                v[i] = n.equals("sub") && o instanceof String s && !s.startsWith("Needs") ? text + s : n.equals("enabled") && poor && !MinecraftCreative.on() ? (Object) false : o;
            }
            return make.newInstance(v);
        } catch (ReflectiveOperationException | RuntimeException x) {
            return e;
        }
    }

    private static final class MinecraftCreative { static boolean on() { var p = net.minecraft.client.MinecraftClient.getInstance().player; return p != null && p.isCreative(); } }
}
