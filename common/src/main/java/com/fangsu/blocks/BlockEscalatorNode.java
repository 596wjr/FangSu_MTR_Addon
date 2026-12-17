package com.fangsu.blocks;

import com.fangsu.escalator.EscalatorDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BlockEscalatorNode extends Block {
    public static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;
    private static final VoxelShape SHAPE = box(2, 0, 2, 14, 3, 14);

    public BlockEscalatorNode() {
        super(BlockBehaviour.Properties.of(
                //#if MC_VERSION < 12000
                //$$ net.minecraft.world.level.material.Material.METAL
                //#endif
        ).strength(0.6F).noOcclusion().noCollission());
        registerDefaultState(stateDefinition.any().setValue(ROTATION, 0));
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        int yaw = Math.floorMod(Math.round(context.getRotation() * 16 / 360), 16);
        return defaultBlockState().setValue(ROTATION, yaw);
    }

    @Override public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(ROTATION, rotation.rotate(state.getValue(ROTATION), 16));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ROTATION);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    public static EscalatorDefinition.Endpoint endpoint(BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof BlockEscalatorNode)) throw new IllegalArgumentException("nodes");
        return new EscalatorDefinition.Endpoint(pos, state.getValue(ROTATION));
    }
}
