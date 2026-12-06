package com.easyplace;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

/**
 * Moi truy cap vao API cua Litematica nam o day.
 * Neu Litematica doi API o ban moi, chi can sua file nay.
 */
public final class LitematicaBridge {
    private LitematicaBridge() {}

    public record Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String name) {}

    /** Placement dang duoc chon trong Litematica (hoac null). */
    public static Region getSelectedRegion() {
        SchematicPlacement placement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();
        if (placement == null) {
            return null;
        }
        Box box = placement.getEclosingBox();
        if (box == null) {
            return null;
        }
        // Box cua Litematica: hai goc pos1 / pos2 (toa do block, gom ca hai dau).
        BlockPos p1 = box.getPos1();
        BlockPos p2 = box.getPos2();
        if (p1 == null || p2 == null) {
            return null;
        }
        return new Region(
                Math.min(p1.getX(), p2.getX()), Math.min(p1.getY(), p2.getY()), Math.min(p1.getZ(), p2.getZ()),
                Math.max(p1.getX(), p2.getX()), Math.max(p1.getY(), p2.getY()), Math.max(p1.getZ(), p2.getZ()),
                placement.getName());
    }

    /** World schematic (toa do da ap dung placement). */
    public static WorldSchematic getSchematicWorld() {
        return SchematicWorldHandler.getSchematicWorld();
    }

    public static BlockState getSchematicState(WorldSchematic world, BlockPos pos) {
        return world.getBlockState(pos);
    }
}
