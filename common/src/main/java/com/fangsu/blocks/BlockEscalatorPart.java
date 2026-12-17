package com.fangsu.blocks;

import com.fangsu.blockEntities.BlockEntityEscalatorPart;
import com.fangsu.escalator.EscalatorManager;
import com.fangsu.escalator.EscalatorPackets;
import com.fangsu.items.ModItems;
import com.fangsu.platform.PlatformPlacementPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.UUID;

public final class BlockEscalatorPart extends Block implements EntityBlock {
    public BlockEscalatorPart() {
        super(BlockBehaviour.Properties.of(
                //#if MC_VERSION < 12000
                //$$ net.minecraft.world.level.material.Material.METAL
                //#endif
        ).strength(-1, 3_600_000)
                //#if MC_VERSION >= 11900
                .noLootTable()
                //#else
                //$$ .noDrops()
                //#endif
                .noOcclusion().dynamicShape()
                .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)
                //#if MC_VERSION >= 12000
                .pushReaction(PushReaction.BLOCK)
                //#endif
        );
    }

    //#if MC_VERSION < 12000
    //$$ @Override public PushReaction getPistonPushReaction(BlockState state) { return PushReaction.BLOCK; }
    //#endif

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlockEntityEscalatorPart(pos, state);
    }

    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part ? part.shape() : Shapes.empty();
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                            InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND || player.isSpectator()) return InteractionResult.PASS;
        ItemStack held = player.getItemInHand(hand);
        boolean wrench = held.is(ModItems.ITEM_WRENCH.get());
        if (!wrench && !isBrush(held)) return finish(level, pos, player, hit, held);
        if (player instanceof ServerPlayer actor && level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part) {
            var owner = part.hit(player.getEyePosition(), hit.getLocation().add(player.getLookAngle().scale(0.03125)));
            if (owner != null) {
                if (wrench) EscalatorPackets.openEdit(actor, pos, owner);
                else EscalatorManager.brush(actor, pos, owner);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static InteractionResult finish(Level level, BlockPos pos, Player player, BlockHitResult hit, ItemStack held) {
        if (!(level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part)) return InteractionResult.PASS;
        if (held.isEmpty() && part.hitsFinish(player.getEyePosition(), finishRayEnd(player, hit))) {
            if (player instanceof ServerPlayer actor) removeFinish(actor, part);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (part.finish() != null || hit.getDirection() != Direction.DOWN || !(held.getItem() instanceof BlockItem item)) {
            return InteractionResult.PASS;
        }
        BlockState material = item.getBlock().defaultBlockState();
        if (material.hasBlockEntity() || material.getRenderShape() != RenderShape.MODEL
                || !material.isSolidRender(level, pos) || !material.isCollisionShapeFullBlock(level, pos)) {
            return InteractionResult.PASS;
        }
        var owner = part.hit(player.getEyePosition(), hit.getLocation().add(player.getLookAngle().scale(0.03125)));
        if (owner == null) return InteractionResult.PASS;
        var fill = part.underside(owner);
        if (fill == null || fill.shape().isEmpty()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer actor && level instanceof ServerLevel server) {
            if (!PlatformPlacementPolicy.accessible(server, actor, pos)
                    || !EscalatorManager.isHousing(server, owner, hit.getLocation())
                    || !level.isUnobstructed(null, fill.shape().move(pos.getX(), pos.getY(), pos.getZ()))) {
                return InteractionResult.FAIL;
            }
            part.configure(part.members(), new BlockEntityEscalatorPart.Finish(owner, material, !player.isCreative()));
            if (!player.isCreative()) held.shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static boolean targetsFinish(Player player, BlockEntityEscalatorPart part) {
        if (part.finish() == null) return false;
        BlockHitResult hit = partHit(player, part);
        return hit != null && part.hitsFinish(player.getEyePosition(), finishRayEnd(player, hit));
    }

    public static UUID targetOwner(Player player, BlockEntityEscalatorPart part) {
        BlockHitResult hit = partHit(player, part);
        if (hit == null) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 end = finishRayEnd(player, hit);
        if (part.hitsFinish(eye, end)) return part.finish().owner();
        if (part.members().size() == 1) return part.members().keySet().iterator().next();
        return part.hit(eye, end);
    }

    private static BlockHitResult partHit(Player player, BlockEntityEscalatorPart part) {
        double reach = player.getAbilities().instabuild ? 5 : 4.5;
        return player.pick(reach, 1, false) instanceof BlockHitResult hit && hit.getBlockPos().equals(part.getBlockPos())
                ? hit : null;
    }

    public static void removeFinish(ServerPlayer actor, BlockEntityEscalatorPart part) {
        var previous = part.finish();
        if (previous == null || !(part.getLevel() instanceof ServerLevel server)
                || !PlatformPlacementPolicy.accessible(server, actor, part.getBlockPos())) return;
        part.configure(part.members(), null);
        if (previous.paid()) {
            ItemStack refund = new ItemStack(previous.material().getBlock());
            if (!actor.getInventory().add(refund)) actor.drop(refund, false);
        }
    }

    private static Vec3 finishRayEnd(Player player, BlockHitResult hit) {
        return hit.getLocation().add(player.getLookAngle().scale(0.03125));
    }

    private static boolean isBrush(ItemStack stack) {
        return stack.is(mtr.Items.BRUSH.get());
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (state.getBlock() != next.getBlock() && level instanceof ServerLevel server
                && level.getBlockEntity(pos) instanceof BlockEntityEscalatorPart part) {
            EscalatorManager.partRemoved(server, part);
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
