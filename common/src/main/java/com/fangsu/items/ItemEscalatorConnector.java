package com.fangsu.items;

import com.fangsu.blocks.BlockEscalatorNode;
import com.fangsu.escalator.EscalatorPackets;
import com.fangsu.escalator.EscalatorDefinition.Settings;
import com.fangsu.mappings.ComponentHelper;
import com.fangsu.utils.RegisterUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

public final class ItemEscalatorConnector extends Item {
    private static final String KEY = "fangsuEscalatorNodes";
    private static final String PRESET = "fangsuEscalatorPreset";

    public ItemEscalatorConnector() { super(RegisterUtil.tabProps(new Properties().stacksTo(1))); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (context.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (context.getPlayer() instanceof ServerPlayer player && player.isShiftKeyDown()
                && selected(level, context.getItemInHand()).size() == 2) {
            EscalatorPackets.quickInstall(player);
            return InteractionResult.CONSUME;
        }
        // 方块点击在这里结束，避免原版把 PASS 再派发为对空气使用。
        if (!(level.getBlockState(pos).getBlock() instanceof BlockEscalatorNode)) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (context.getPlayer() instanceof ServerPlayer player && player.getAbilities().mayBuild) {
            ItemStack stack = context.getItemInHand();
            List<BlockPos> selected = selected(level, stack);
            CompoundTag nodes = new CompoundTag();
            nodes.putString("dimension", level.dimension().location().toString());
            if (selected.size() != 1) {
                nodes.putLongArray("positions", new long[]{pos.asLong()});
                player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.first_selected"), true);
            } else if (!selected.get(0).equals(pos)) {
                nodes.putLongArray("positions", new long[]{selected.get(0).asLong(), pos.asLong()});
                player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.second_selected"), true);
            } else return InteractionResult.CONSUME;
            stack.getOrCreateTag().put(KEY, nodes);
            if (player.isShiftKeyDown() && selected.size() == 1) EscalatorPackets.quickInstall(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer actor) {
            if (player.isShiftKeyDown()) {
                if (selected(level, stack).size() == 2) EscalatorPackets.quickInstall(actor);
                else {
                    clear(stack);
                    player.displayClientMessage(ComponentHelper.translatable("ui.fangsu.escalator.cleared"), true);
                }
            } else EscalatorPackets.openBuild(actor);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    public static List<BlockPos> selected(Level level, ItemStack stack) {
        CompoundTag root = stack.getTag();
        if (!stack.is(ModItems.ITEM_ESCALATOR_CONNECTOR.get()) || root == null) return List.of();
        CompoundTag nodes = root.getCompound(KEY);
        if (!level.dimension().location().toString().equals(nodes.getString("dimension"))) return List.of();
        long[] positions = nodes.getLongArray("positions");
        return switch (positions.length) {
            case 1 -> List.of(BlockPos.of(positions[0]));
            case 2 -> List.of(BlockPos.of(positions[0]), BlockPos.of(positions[1]));
            default -> List.of();
        };
    }

    public static Settings preset(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(PRESET, net.minecraft.nbt.Tag.TAG_COMPOUND)) return null;
        try {
            return Settings.read(tag.getCompound(PRESET));
        } catch (RuntimeException error) {
            return null;
        }
    }

    public static void remember(ItemStack stack, Settings settings) {
        stack.getOrCreateTag().put(PRESET, settings.write());
    }

    public static void clear(ItemStack stack) {
        if (stack.getTag() != null) stack.getTag().remove(KEY);
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        RegisterUtil.addDescTooltip(tooltip, "item.fangsu.escalator_connector.desc");
    }
}
