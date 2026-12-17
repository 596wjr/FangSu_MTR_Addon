package com.fangsu.client;

import com.fangsu.Main;
import com.fangsu.blockEntities.BaseObjBlockEntity;
import com.fangsu.blockEntities.BlockEntityScreendoorCentralControl;
import com.fangsu.blockEntities.FunctionalObjBlockEntity;
import com.fangsu.drawing.sign.SignFaceData;
import com.fangsu.drawing.sign.SignItem;
import com.fangsu.ui.RouteSelectInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ClientHooks {
    public static java.util.function.Consumer<String> REMOVE_TICKET_TEXTURE = id -> {};
    public static java.util.function.Consumer<BlockPos> OPEN_TICKETING = pos -> {};
    public static Consumer<net.minecraft.world.item.ItemStack> OPEN_TICKET_PREVIEW = stack -> {};
    public static java.util.function.BiConsumer<net.minecraft.world.InteractionHand, ItemStack> OPEN_SERVICE_RAIL_TOOL
            = (hand, stack) -> {};

    public static Consumer<FunctionalObjBlockEntity> OPEN_OBJ_BLOCK_CONFIG_SCREEN
            = blockEntity -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    public static Consumer<BlockEntityScreendoorCentralControl> OPEN_SCREENDOOR_CENTRAL_CONTROL_SCREEN
            = ctrl -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    public static SignScreenConsumer OPEN_OBJ_SIGN_SCREEN
            = ((faces, onSave) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    });
    public static TicketMachineConsumer OPEN_TICKET_MACHINE_SCREEN
            = ((title, pos) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    });
    public static PlatformSelectConsumer OPEN_PLATFORM_SELECT_SCREEN
            = (component, defaultValue, setter, pos, maxSelect) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    public static RouteSelectConsumer OPEN_ROUTE_SELECT_SCREEN
            = (component, defaultValue, setter, pos, maxSelect) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    public static StationSelectConsumer OPEN_STATION_SELECT_SCREEN
            = (component, defaultValue, setter, pos, maxSelect) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };

    public static Consumer<BaseObjBlockEntity> OPEN_ROTATING_RAIL_CONFIG_SCREEN
            = be -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    /** 当前客户端所在维度（仅客户端注入；服务端返回 null，避免启动期加载 ClientLevel）。 */
    public static Supplier<net.minecraft.world.level.Level> GET_CLIENT_LEVEL = () -> null;

    /** 打开混合构建器编辑器（仅客户端注入）。 */
    public static Runnable OPEN_HYBRID_CREATOR_SCREEN = () -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };

    /** 道岔配置界面（客户端注入；服务端不引入任何 Screen 类型）。 */
    public static Consumer<com.fangsu.blockEntities.BlockEntityTurnout> OPEN_TURNOUT_CONFIG_SCREEN
            = be -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };
    public static Consumer<com.fangsu.blockEntities.BlockEntityRotatingRail> OPEN_ROTATING_RAIL_MODEL_SELECT_SCREEN
            = be -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };

    /** 万向节点角度配置界面（客户端注入；服务器端或未注入时报错提示）。 */
    public static Consumer<com.fangsu.blockEntities.BlockEntityMultiDirectionNode> OPEN_MULTI_DIRECTION_NODE_SCREEN
            = be -> {
        Main.LOGGER.error("打开方法没有被替换!");
    };

    /** 打开图形化积木编辑器（客户端注入；服务器端或未注入时报错提示）。 */
    public static ModularEditorConsumer OPEN_MODULAR_EDITOR
            = ((getter, setter) -> {
        Main.LOGGER.error("打开方法没有被替换!");
    });

    public static Consumer<com.fangsu.blockEntities.BlockEntityEscalatorPart> ESCALATOR_CELL_CHANGED = part -> {};
    public static Consumer<net.minecraft.nbt.CompoundTag> ESCALATOR_PACKET = packet -> {};

    private ClientHooks() {
    }

    public static void openObjBlockConfigScreen(FunctionalObjBlockEntity blockEntity) {
        OPEN_OBJ_BLOCK_CONFIG_SCREEN.accept(blockEntity);
    }

    public static void openSignConfigScreen(
            List<SignFaceData> faces, Consumer<List<SignFaceData>> setter
    ) {
        OPEN_OBJ_SIGN_SCREEN.accept(faces, setter);
    }

    public static void openTicketMachineScreen(Component title, BlockPos pos) {
        OPEN_TICKET_MACHINE_SCREEN.accept(title, pos);
    }

    public static void openPlatformSelectScreen(Component component, List<Long> defaultValue, Consumer<List<Long>> setter, BlockPos pos, int maxSelect) {
        OPEN_PLATFORM_SELECT_SCREEN.accept(component, defaultValue, setter, pos, maxSelect);
    }

    public static void openRouteSelectionScreen(Component title, List<Long> defaultValue, Consumer<List<RouteSelectInfo>> setter, BlockPos pos, int maxSelect) {
        OPEN_ROUTE_SELECT_SCREEN.accept(title, defaultValue, setter, pos, maxSelect);
    }

    public static void openStationSelectionScreen(Component component, List<Long> defaultValue, Consumer<List<Long>> setter, BlockPos pos, int maxSelect) {
        OPEN_STATION_SELECT_SCREEN.accept(component, defaultValue, setter, pos, maxSelect);
    }

    public static void openRotatingRailConfigScreen(BaseObjBlockEntity be) {
        OPEN_ROTATING_RAIL_CONFIG_SCREEN.accept(be);
    }

    /** 当前客户端所在维度（服务端返回 null）。 */
    public static net.minecraft.world.level.Level getClientLevel() {
        return GET_CLIENT_LEVEL.get();
    }

    /** 打开混合构建器编辑器（客户端有效）。 */
    public static void openHybridCreatorScreen() {
        OPEN_HYBRID_CREATOR_SCREEN.run();
    }

    /** 打开道岔配置界面（客户端有效）。 */
    public static void openTurnoutConfigScreen(com.fangsu.blockEntities.BlockEntityTurnout be) {
        OPEN_TURNOUT_CONFIG_SCREEN.accept(be);
    }

    public static void openRotatingRailModelSelectScreen(com.fangsu.blockEntities.BlockEntityRotatingRail be) {
        OPEN_ROTATING_RAIL_MODEL_SELECT_SCREEN.accept(be);
    }

    /** 打开万向节点角度配置界面。 */
    public static void openMultiDirectionNodeScreen(com.fangsu.blockEntities.BlockEntityMultiDirectionNode be) {
        OPEN_MULTI_DIRECTION_NODE_SCREEN.accept(be);
    }

    /** 打开图形化积木编辑器。 */
    public static void openModularEditor(Supplier<String> getter, Consumer<String> setter) {
        OPEN_MODULAR_EDITOR.accept(getter, setter);
    }

    @FunctionalInterface
    public interface SignScreenConsumer {

        void accept(List<SignFaceData> faces, Consumer<List<SignFaceData>> setter);
    }

    @FunctionalInterface
    public interface TicketMachineConsumer {

        void accept(Component title, BlockPos pos);
    }

    @FunctionalInterface
    public interface PlatformSelectConsumer {

        void accept(Component component, List<Long> defaultValue, Consumer<List<Long>> setter, BlockPos pos, int maxSelect);
    }

    @FunctionalInterface
    public interface RouteSelectConsumer {

        void accept(Component component, List<Long> defaultValue, Consumer<List<RouteSelectInfo>> setter, BlockPos pos, int maxSelect);
    }

    @FunctionalInterface
    public interface StationSelectConsumer {

        void accept(Component component, List<Long> defaultValue, Consumer<List<Long>> setter, BlockPos pos, int maxSelect);
    }

    @FunctionalInterface
    public interface ModularEditorConsumer {

        void accept(Supplier<String> getter, Consumer<String> setter);
    }
}
