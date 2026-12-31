package gg.dowcraft.apoc.plan;

import gg.dowcraft.Sheets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.util.math.Direction;

/** A small house in each army's building material, for housing zones. The door is on the south side. */
public final class Houses {
    private Houses() {}

    /** wall, trim, floor, glass, door */
    private static Block[] look(String race) {
        return switch (race) {
            case "chaos" -> new Block[] {Blocks.COBBLED_DEEPSLATE, Blocks.POLISHED_BLACKSTONE, Blocks.DARK_OAK_PLANKS, Blocks.RED_STAINED_GLASS_PANE, Blocks.DARK_OAK_DOOR};
            case "orks" -> new Block[] {Blocks.COBBLESTONE, Blocks.OAK_LOG, Blocks.SPRUCE_PLANKS, Blocks.GLASS_PANE, Blocks.SPRUCE_DOOR};
            case "eldar" -> new Block[] {Blocks.SMOOTH_QUARTZ, Blocks.BONE_BLOCK, Blocks.BIRCH_PLANKS, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, Blocks.BIRCH_DOOR};
            case "guard" -> new Block[] {Blocks.STONE, Blocks.STONE_BRICKS, Blocks.OAK_PLANKS, Blocks.GLASS_PANE, Blocks.OAK_DOOR};
            case "necrons" -> new Block[] {Blocks.POLISHED_DEEPSLATE, Blocks.CUT_COPPER, Blocks.DEEPSLATE_TILES, Blocks.GREEN_STAINED_GLASS_PANE, Blocks.WARPED_DOOR};
            case "tau" -> new Block[] {Blocks.SMOOTH_STONE, Blocks.SMOOTH_SANDSTONE, Blocks.BIRCH_PLANKS, Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, Blocks.BIRCH_DOOR};
            case "sisters" -> new Block[] {Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS, Blocks.DARK_OAK_PLANKS, Blocks.RED_STAINED_GLASS_PANE, Blocks.DARK_OAK_DOOR};
            case "dark_eldar" -> new Block[] {Blocks.DEEPSLATE_BRICKS, Blocks.POLISHED_BLACKSTONE, Blocks.DARK_OAK_PLANKS, Blocks.PURPLE_STAINED_GLASS_PANE, Blocks.CRIMSON_DOOR};
            default -> new Block[] {Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS, Blocks.OAK_PLANKS, Blocks.BLUE_STAINED_GLASS_PANE, Blocks.SPRUCE_DOOR};
        };
    }

    public static String race(int faction) { return Sheets.FACTIONS.get(Math.floorMod(faction, Sheets.FACTIONS.size())).id(); }

    public static BlockState stone(int faction) { return look(race(faction))[0].getDefaultState(); }

    public static Design of(int faction) {
        Block[] b = look(race(faction));
        List<Design.Cell> l = new ArrayList<>();
        int r = 3;
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            boolean edge = Math.abs(x) == r || Math.abs(z) == r, corner = Math.abs(x) == r && Math.abs(z) == r;
            l.add(new Design.Cell(x, 0, z, (edge ? b[0] : b[2]).getDefaultState()));
            if (edge) for (int y = 1; y <= 3; y++) {
                if (x == 0 && z == r && y < 3) continue;
                boolean window = y == 2 && !corner && (x == 0 || z == 0 || z == r && Math.abs(x) == 2);
                l.add(new Design.Cell(x, y, z, (corner ? b[1] : window ? b[3] : b[0]).getDefaultState()));
            }
            l.add(new Design.Cell(x, 4, z, (edge ? b[1] : b[2]).getDefaultState()));
            if (Math.abs(x) < r && Math.abs(z) < r) l.add(new Design.Cell(x, 5, z, (Math.abs(x) == r - 1 || Math.abs(z) == r - 1 ? b[0] : b[2]).getDefaultState()));
        }
        BlockState door = b[4].getDefaultState().with(DoorBlock.FACING, Direction.NORTH);
        l.add(new Design.Cell(0, 1, r, door));
        l.add(new Design.Cell(0, 2, r, door.with(DoorBlock.HALF, DoubleBlockHalf.UPPER)));
        l.add(new Design.Cell(0, 3, 0, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true)));
        l.add(new Design.Cell(-2, 1, -2, Blocks.CRAFTING_TABLE.getDefaultState()));
        l.add(new Design.Cell(2, 1, -2, Blocks.CHEST.getDefaultState()));
        BlockState bed = Blocks.WHITE_BED.getDefaultState().with(BedBlock.FACING, Direction.NORTH);
        l.add(new Design.Cell(-2, 1, 1, bed));
        l.add(new Design.Cell(-2, 1, 0, bed.with(BedBlock.PART, BedPart.HEAD)));
        return new Design("House", l);
    }
}
