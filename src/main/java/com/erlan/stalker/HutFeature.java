package com.erlan.stalker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** A rotting 7x7 cabin with a chest that always holds a page. */
public class HutFeature extends Feature<NoneFeatureConfiguration> {
    public HutFeature() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        WorldGenLevel level = ctx.level();
        RandomSource random = ctx.random();
        BlockPos o = ctx.origin();

        // Only on fairly flat, dry ground.
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, o.getX() + x, o.getZ() + z);
                if (!level.getFluidState(new BlockPos(o.getX() + x, y - 1, o.getZ() + z)).isEmpty()) return false;
                min = Math.min(min, y);
                max = Math.max(max, y);
            }
        }
        if (max - min > 2) return false;
        BlockPos base = new BlockPos(o.getX(), max - 1, o.getZ()); // floor level

        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean edge = Math.abs(x) == 3 || Math.abs(z) == 3;
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                // Foundation down to the ground, so nothing floats.
                for (int y = -1; y >= min - max - 1; y--) put(level, base.offset(x, y, z), Blocks.COBBLESTONE.defaultBlockState());
                put(level, base.offset(x, 0, z), random.nextInt(3) == 0
                        ? Blocks.MOSSY_COBBLESTONE.defaultBlockState() : Blocks.SPRUCE_PLANKS.defaultBlockState());
                for (int y = 1; y <= 5; y++) {
                    BlockState state = Blocks.AIR.defaultBlockState();
                    if (corner && y <= 4) state = Blocks.SPRUCE_LOG.defaultBlockState();
                    else if (edge && y <= 3) state = Blocks.SPRUCE_PLANKS.defaultBlockState();
                    else if (y == 4 && random.nextInt(8) != 0) state = Blocks.DARK_OAK_PLANKS.defaultBlockState();
                    put(level, base.offset(x, y, z), state);
                }
            }
        }

        // Door in the south wall, windows on the other three sides.
        BlockState door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        put(level, base.offset(0, 1, 3), door);
        put(level, base.offset(0, 2, 3), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        BlockState alongX = Blocks.GLASS_PANE.defaultBlockState()
                .setValue(CrossCollisionBlock.EAST, true).setValue(CrossCollisionBlock.WEST, true);
        BlockState alongZ = Blocks.GLASS_PANE.defaultBlockState()
                .setValue(CrossCollisionBlock.NORTH, true).setValue(CrossCollisionBlock.SOUTH, true);
        put(level, base.offset(0, 2, -3), alongX);
        put(level, base.offset(-3, 2, 0), alongZ);
        put(level, base.offset(3, 2, 0), alongZ);

        put(level, base.offset(-2, 3, -2), Blocks.COBWEB.defaultBlockState());
        put(level, base.offset(2, 3, 2), Blocks.COBWEB.defaultBlockState());
        put(level, base.offset(2, 1, -2), Blocks.CRAFTING_TABLE.defaultBlockState());

        BlockPos chest = base.offset(-2, 1, -2);
        put(level, chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        RandomizableContainerBlockEntity.setLootTable(level, random, chest,
                new ResourceLocation(StalkerMod.ID, "chests/hut"));
        return true;
    }

    private static void put(WorldGenLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 2);
    }
}
