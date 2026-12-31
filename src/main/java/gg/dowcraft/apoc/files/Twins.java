package gg.dowcraft.apoc.files;

import gg.dowcraft.Sheets;
import java.util.List;

/**
 * Every race can take the field twice. The mod knows a side by the number of its race, so the list of races simply goes on:
 * after the last one comes the first again, with the same name and files and its own number. Vehicles carry only their race,
 * so those of a second army have it written into their army colours.
 */
public final class Twins {
    private static final int MARK = 1000;
    private static int races;

    private Twins() {}

    public static void add(List<Sheets.FactionRow> l) {
        races = l.size();
        for (Sheets.FactionRow r : List.copyOf(l)) l.add(new Sheets.FactionRow(l.size(), r.id(), r.race(), r.troopsFolder(), r.structuresFolder(), r.baseBlock(), r.trimBlock(), r.baseTexture()));
    }

    /** A vehicle nobody marked, standing in the base of a race's second army, is that army's. */
    public static void claim(gg.dowcraft.entity.VehicleEntity v, gg.dowcraft.world.DowState st) {
        if (((gg.dowcraft.apoc.kit.Hold.Bay) v).apoc$second()) return;
        gg.dowcraft.world.DowState.Base near = null;
        double d = 120 * 120;
        for (gg.dowcraft.world.DowState.Base b : st.bases) if (first(b.faction) == v.faction() && b.pos.getSquaredDistance(v.getPos()) < d) { d = b.pos.getSquaredDistance(v.getPos()); near = b; }
        if (near != null && second(near.faction)) ((gg.dowcraft.apoc.kit.Hold.Bay) v).apoc$second(true);
    }

    /** How many races there are, without the second armies. */
    public static int races() { return races; }
    public static boolean second(int side) { return side >= races; }
    public static int first(int side) { return side < 0 ? side : side % races; }
    /** Army colours for a vehicle of this side. */
    public static int paint(int side, int look) { return look % MARK + (second(side) ? MARK : 0); }
    public static int look(int paint) { return paint % MARK; }
    public static boolean marked(int paint) { return paint >= MARK; }
}
