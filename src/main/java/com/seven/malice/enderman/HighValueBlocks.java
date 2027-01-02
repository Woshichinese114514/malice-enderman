package com.seven.malice.enderman;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.EnchantmentTableBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.TargetBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

public final class HighValueBlocks {
    private HighValueBlocks() {
    }

    public static boolean isHighValue(BlockState state) {
        if (state.getBlock() instanceof ChestBlock chest) {
            // Double chests are skipped by the caller; the block class check keeps that logic centralized.
            return true;
        }
        return state.getBlock() instanceof BarrelBlock
                || state.getBlock() instanceof ShulkerBoxBlock
                || state.getBlock() instanceof HopperBlock
                || state.getBlock() instanceof DispenserBlock
                || state.getBlock() instanceof DropperBlock
                || state.getBlock() instanceof AbstractFurnaceBlock
                || state.getBlock() instanceof CraftingTableBlock
                || state.getBlock() instanceof RedStoneWireBlock
                || state.getBlock() instanceof RedstoneTorchBlock
                || state.getBlock() instanceof RedstoneWallTorchBlock
                || state.getBlock() instanceof RepeaterBlock
                || state.getBlock() instanceof ComparatorBlock
                || state.getBlock() instanceof LeverBlock
                || state.getBlock() instanceof ButtonBlock
                || state.getBlock() instanceof BasePressurePlateBlock
                || state.getBlock() instanceof ObserverBlock
                || state.getBlock() instanceof PistonBaseBlock
                || state.getBlock() instanceof DaylightDetectorBlock
                || state.getBlock() instanceof TargetBlock
                || state.getBlock() instanceof AnvilBlock
                || state.getBlock() instanceof EnchantmentTableBlock;
    }

    public static boolean isSingleChest(BlockState state) {
        if (!(state.getBlock() instanceof ChestBlock)) {
            return true;
        }
        try {
            return state.getValue(ChestBlock.TYPE) == ChestType.SINGLE;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    public static boolean isCarryable(BlockState state, ServerLevel level, BlockPos pos) {
        float hardness = state.getDestroySpeed(level, pos);
        return hardness >= 0.0F && hardness < 50.0F;
    }

    /**
     * Finds a high-value block within a cube around the player, preferring the one closest to the enderman.
     */
    public static BlockPos find(ServerLevel level, BlockPos playerPos, int radius, EnderMan enderman) {
        BlockPos min = playerPos.offset(-radius, -8, -radius);
        BlockPos max = playerPos.offset(radius, 8, radius);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !isHighValue(state)) {
                continue;
            }
            if (!isSingleChest(state) || !isCarryable(state, level, pos)) {
                continue;
            }
            double dist = enderman.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    /**
     * Removes the block (and its block entity data, if any), teleports the enderman up to
     * the configured distance away, places the block there, and leaves a mocking sign with
     * the destination coordinates at the original position when possible.
     */
    public static boolean stealAndRelocate(ServerLevel level, EnderMan enderman, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!isHighValue(state) || !isSingleChest(state) || !isCarryable(state, level, pos)) {
            return false;
        }
        BlockPos destination = findDestination(level, enderman);
        if (destination == null) {
            return false;
        }

        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        CompoundTag nbt = blockEntity != null ? blockEntity.saveWithFullMetadata() : null;

        if (!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) {
            return false;
        }

        if (!level.setBlock(destination, state, 3)) {
            // Try to restore the original block if placement failed.
            level.setBlock(pos, state, 3);
            if (nbt != null) {
                BlockEntity restored = BlockEntity.loadStatic(pos, state, nbt);
                if (restored != null) {
                    level.setBlockEntity(restored);
                }
            }
            return false;
        }

        if (nbt != null) {
            nbt.putInt("x", destination.getX());
            nbt.putInt("y", destination.getY());
            nbt.putInt("z", destination.getZ());
            BlockEntity placed = BlockEntity.loadStatic(destination, state, nbt);
            if (placed != null) {
                level.setBlockEntity(placed);
            }
        }

        placeTheftSign(level, pos, destination);

        enderman.teleportTo(destination.getX() + 0.5D, destination.getY() + 1.0D, destination.getZ() + 0.5D);
        enderman.setDeltaMovement(0.0D, 0.0D, 0.0D);
        return true;
    }

    /**
     * Leaves a mocking sign at the original position. Standing signs are preferred; if the
     * block below cannot support one (e.g. a wall-mounted torch was taken), a wall sign is
     * attached to a solid horizontal neighbour when possible.
     */
    private static void placeTheftSign(ServerLevel level, BlockPos pos, BlockPos destination) {
        BlockState signState = Blocks.OAK_SIGN.defaultBlockState()
                .setValue(StandingSignBlock.ROTATION, level.random.nextInt(16));
        if (!signState.canSurvive(level, pos)) {
            signState = null;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockState wallSign = Blocks.OAK_WALL_SIGN.defaultBlockState()
                        .setValue(WallSignBlock.FACING, direction);
                if (wallSign.canSurvive(level, pos)) {
                    signState = wallSign;
                    break;
                }
            }
        }
        if (signState == null || !level.setBlock(pos, signState, 3)) {
            return;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof SignBlockEntity sign) {
            SignText text = sign.getFrontText()
                    .setMessage(0, Component.literal("杂鱼玩家的东西被偷走啦！～"))
                    .setMessage(1, Component.literal("猜猜在哪里呢"))
                    .setMessage(2, Component.literal(destination.getX() + ", " + destination.getY() + ", " + destination.getZ()));
            sign.setText(text, true);
            sign.setChanged();
            level.sendBlockUpdated(pos, signState, signState, 3);
        }
    }

    private static BlockPos findDestination(ServerLevel level, EnderMan enderman) {
        int maxDistance = Config.TELEPORT_DISTANCE.get();
        for (int attempt = 0; attempt < 32; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double distance = 8.0D + level.random.nextDouble() * Math.max(0, maxDistance - 8);
            int x = Mth.floor(enderman.getX() + Math.cos(angle) * distance);
            int z = Mth.floor(enderman.getZ() + Math.sin(angle) * distance);
            if (!level.hasChunkAt(new BlockPos(x, 0, z))) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y <= level.getMinBuildHeight() || y >= level.getMaxBuildHeight() - 1) {
                continue;
            }
            BlockPos landing = new BlockPos(x, y, z);
            BlockPos below = landing.below();
            if (!level.getBlockState(landing).canBeReplaced()) {
                continue;
            }
            if (!level.getBlockState(landing.above()).isAir()
                    || !level.getBlockState(landing.above(2)).isAir()
                    || !level.getBlockState(landing.above(3)).isAir()) {
                continue;
            }
            BlockState support = level.getBlockState(below);
            if (!support.isFaceSturdy(level, below, Direction.UP)) {
                continue;
            }
            return landing;
        }
        return null;
    }
}
