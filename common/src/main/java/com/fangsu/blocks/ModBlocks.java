package com.fangsu.blocks;

import com.fangsu.blockEntities.*;
import com.fangsu.blocks.client.ModBlockClient;
import com.fangsu.items.ItemTurnout;
import com.fangsu.items.ModItems;
import com.fangsu.utils.RegisterUtil;
import dev.architectury.registry.registries.RegistrySupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.List;

public class ModBlocks {
    public static final RegistrySupplier<Block> BLOCK_AUTO_PLATFORM_COMPONENT = RegisterUtil.addBlock("auto_platform_component", BlockAutoPlatformComponent::new);
    public static final RegistrySupplier<BlockEntityType<BlockEntityAutoPlatformComponent>> BLOCK_ENTITY_AUTO_PLATFORM_COMPONENT = RegisterUtil.addBlockEntity("auto_platform_component", BLOCK_AUTO_PLATFORM_COMPONENT, BlockEntityAutoPlatformComponent::new);
    public static final RegistrySupplier<Item> ITEM_AUTO_PLATFORM_COMPONENT = RegisterUtil.addBlockItem("auto_platform_component", BLOCK_AUTO_PLATFORM_COMPONENT);
    public static final RegistrySupplier<Block> BLOCK_ESCALATOR_NODE = RegisterUtil.addBlock("escalator_node", BlockEscalatorNode::new);
    public static final RegistrySupplier<Item> ITEM_ESCALATOR_NODE = RegisterUtil.addBlockItem("escalator_node", BLOCK_ESCALATOR_NODE);
    public static final RegistrySupplier<Block> BLOCK_ESCALATOR_LANDING_PLATE =
            RegisterUtil.addBlock("escalator_landing_plate", BlockEscalatorLandingPlate::new);
    public static final RegistrySupplier<Item> ITEM_ESCALATOR_LANDING_PLATE =
            RegisterUtil.addBlockItem("escalator_landing_plate", BLOCK_ESCALATOR_LANDING_PLATE);
    public static final RegistrySupplier<Block> BLOCK_ESCALATOR_PART = RegisterUtil.addBlock("escalator_part", BlockEscalatorPart::new);
    public static final RegistrySupplier<BlockEntityType<com.fangsu.blockEntities.BlockEntityEscalatorPart>> BLOCK_ENTITY_ESCALATOR_PART =
            RegisterUtil.addBlockEntity("escalator_part", BLOCK_ESCALATOR_PART, com.fangsu.blockEntities.BlockEntityEscalatorPart::new);
    public static final RegistrySupplier<Block> BLOCK_CURVED_PLATFORM = RegisterUtil.addBlock("curved_platform", BlockCurvedPlatform::new);
    public static final RegistrySupplier<BlockEntityType<BlockEntityCurvedPlatform>> BLOCK_ENTITY_CURVED_PLATFORM = RegisterUtil.addBlockEntity("curved_platform", BLOCK_CURVED_PLATFORM, BlockEntityCurvedPlatform::new);
    public static final RegistrySupplier<Block> BLOCK_ANNOUNCEMENT_SPEAKER = RegisterUtil.addBlock("announcement_speaker", BlockAnnouncementSpeaker::new);
    public static final RegistrySupplier<BlockEntityType<BlockEntityAnnouncementSpeaker>> BLOCK_ENTITY_ANNOUNCEMENT_SPEAKER =
            RegisterUtil.addBlockEntity("announcement_speaker", BLOCK_ANNOUNCEMENT_SPEAKER, BlockEntityAnnouncementSpeaker::new);
    public static final RegistrySupplier<Item> ITEM_ANNOUNCEMENT_SPEAKER = RegisterUtil.addBlockItem("announcement_speaker", BLOCK_ANNOUNCEMENT_SPEAKER);
    public static final RegistrySupplier<Block> BLOCK_TICKET_BARRIER = RegisterUtil.addBlock("ticket_barrier", BlockTicketBarrier::new);
    public static final RegistrySupplier<Block> BLOCK_SCREENDOOR = RegisterUtil.addBlock("screendoor_door", BlockScreendoor::new);
    public static final RegistrySupplier<Block> BLOCK_SCREENDOOR_GLASS = RegisterUtil.addBlock("screendoor_glass", BlockScreendoorGlass::new);
    public static final RegistrySupplier<Block> BLOCK_DUANMEN = RegisterUtil.addBlock("duanmen", BlockDuanmen::new);
    public static final RegistrySupplier<Block> BLOCK_SIGN = RegisterUtil.addBlock("sign", BlockSign::new);
    public static final RegistrySupplier<Block> BLOCK_SIGN_ON_WALL = RegisterUtil.addBlock("sign_on_wall", BlockSignOnWall::new);
    public static final RegistrySupplier<Block> BLOCK_PIDS = RegisterUtil.addBlock("pids", BlockPids::new);
    public static final RegistrySupplier<Block> BLOCK_DIAOBAN = RegisterUtil.addBlock("diaoban", BlockDiaoban::new);
    public static final RegistrySupplier<Block> BLOCK_RIS = RegisterUtil.addBlock("route_info_sign", BlockRis::new);
    public static final RegistrySupplier<Block> BLOCK_ADV_BOARD = RegisterUtil.addBlock("adv_board", BlockAdvBoard::new);
    public static final RegistrySupplier<Block> BLOCK_TRAIN_DATA_SENDER =
            RegisterUtil.addBlock("train_data_sender", BlockTrainDataSender::new);
    public static final RegistrySupplier<BlockEntityType<com.fangsu.blockEntities.BlockEntityTrainDataSender>> BLOCK_ENTITY_TRAIN_DATA_SENDER =
            RegisterUtil.addBlockEntity("train_data_sender", BLOCK_TRAIN_DATA_SENDER, com.fangsu.blockEntities.BlockEntityTrainDataSender::new);
    public static final RegistrySupplier<Item> ITEM_TRAIN_DATA_SENDER =
            RegisterUtil.addBlockItem("train_data_sender", BLOCK_TRAIN_DATA_SENDER);

    public static final RegistrySupplier<Block> BLOCK_TICKET_MACHINE = RegisterUtil.addBlock("ticket_machine", BlockTicketMachine::new);
    public static final RegistrySupplier<Block> BLOCK_SIS = RegisterUtil.addBlock("station_info_sign", BlockSis::new);
    public static final RegistrySupplier<Block> BLOCK_SCREENDOOR_CENTRAL_CONTROL =
            RegisterUtil.addBlock("screendoor_central_control", BlockScreendoorCentralControl::new);

    public static final RegistrySupplier<BlockEntityType<BlockEntityScreendoorCentralControl>> BLOCK_ENTITY_SCREENDOOR_CENTRAL_CONTROL =
            RegisterUtil.addBlockEntity("block_entity_screendoor_central_control", BLOCK_SCREENDOOR_CENTRAL_CONTROL, BlockEntityScreendoorCentralControl::new);

    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_TICKET_BARRIER =
            RegisterUtil.addBlockEntity("block_entity_ticket_barrier", BLOCK_TICKET_BARRIER, BlockEntityTicketBarrier::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_SCREENDOOR =
            RegisterUtil.addBlockEntity("block_entity_screendoor_door", BLOCK_SCREENDOOR, BlockEntityScreendoor::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_SCREENDOOR_GLASS =
            RegisterUtil.addBlockEntity("block_entity_screendoor_glass", BLOCK_SCREENDOOR_GLASS, BlockEntityScreendoorGlass::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_DUANMEN =
            RegisterUtil.addBlockEntity("block_entity_duanmen", BLOCK_DUANMEN, BlockEntityDuanmen::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_SIGN =
            RegisterUtil.addBlockEntity("block_entity_sign", BLOCK_SIGN, BlockEntitySign::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_SIGN_ON_WALL =
            RegisterUtil.addBlockEntity("block_entity_sign_on_wall", BLOCK_SIGN_ON_WALL, BlockEntitySignOnWall::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_PIDS =
            RegisterUtil.addBlockEntity("block_entity_pids", BLOCK_PIDS, BlockEntityPids::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_DIAOBAN =
            RegisterUtil.addBlockEntity("block_entity_diaoban", BLOCK_DIAOBAN, BlockEntityDiaoban::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_ADV_BOARD =
            RegisterUtil.addBlockEntity("block_entity_adv_board", BLOCK_ADV_BOARD, BlockEntityAdvBoard::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_RIS =
            RegisterUtil.addBlockEntity("block_entity_route_info_sign", BLOCK_RIS, BlockEntityRis::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_SIS =
            RegisterUtil.addBlockEntity("block_entity_station_info_sign", BLOCK_SIS, BlockEntitySis::new);

    public static final RegistrySupplier<Item> ITEM_TICKET_BARRIER = RegisterUtil.addBlockItem("ticket_barrier", BLOCK_TICKET_BARRIER);
    public static final RegistrySupplier<Item> ITEM_SCREENDOOR = RegisterUtil.addBlockItem("screendoor_door", BLOCK_SCREENDOOR);
    public static final RegistrySupplier<Item> ITEM_SCREENDOOR_GLASS = RegisterUtil.addBlockItem("screendoor_glass", BLOCK_SCREENDOOR_GLASS);
    public static final RegistrySupplier<Item> ITEM_DUANMEN = RegisterUtil.addBlockItem("duanmen", BLOCK_DUANMEN);
    public static final RegistrySupplier<Item> ITEM_SIGN = RegisterUtil.addBlockItem("sign", BLOCK_SIGN);
    public static final RegistrySupplier<Item> ITEM_SIGN_ON_WALL = RegisterUtil.addBlockItem("sign_on_wall", BLOCK_SIGN_ON_WALL);
    public static final RegistrySupplier<Item> ITEM_TICKET_MACHINE = RegisterUtil.addBlockItem("ticket_machine", BLOCK_TICKET_MACHINE);
    public static final RegistrySupplier<Item> ITEM_PIDS = RegisterUtil.addBlockItem("pids", BLOCK_PIDS);
    public static final RegistrySupplier<Item> ITEM_DIAOBAN = RegisterUtil.addBlockItem("diaoban", BLOCK_DIAOBAN);
    public static final RegistrySupplier<Item> ITEM_RIS = RegisterUtil.addBlockItem("route_info_sign", BLOCK_RIS);
    public static final RegistrySupplier<Item> ITEM_ADV_BOARD = RegisterUtil.addBlockItem("adv_board", BLOCK_ADV_BOARD);
    public static final RegistrySupplier<Item> ITEM_SIS = RegisterUtil.addBlockItem("station_info_sign", BLOCK_SIS);
    public static final RegistrySupplier<Item> ITEM_SCREENDOOR_CENTRAL_CONTROL =
            RegisterUtil.addBlockItem("screendoor_central_control", BLOCK_SCREENDOOR_CENTRAL_CONTROL);

    public static final RegistrySupplier<Block> BLOCK_ROTATING_RAIL = RegisterUtil.addBlock("rotating_rail", BlockRotatingRail::new);

    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_ROTATING_RAIL =
            RegisterUtil.addBlockEntity("block_entity_rotating_rail", BLOCK_ROTATING_RAIL, BlockEntityRotatingRail::new);

    public static final RegistrySupplier<Item> ITEM_ROTATING_RAIL = RegisterUtil.addItem("rotating_rail", () -> new ItemTurnout(BLOCK_ROTATING_RAIL.get(), RegisterUtil.tabProps(new Item.Properties())));

    // 平交路口：轨道+铺面一体的方块，几何按相邻方块缓存的快照生成
    public static final RegistrySupplier<Block> BLOCK_LEVEL_CROSSING =
            RegisterUtil.addBlock("level_crossing", BlockLevelCrossing::new);

    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_LEVEL_CROSSING =
            RegisterUtil.addBlockEntity("block_entity_level_crossing", BLOCK_LEVEL_CROSSING, BlockEntityLevelCrossing::new);

    public static final RegistrySupplier<Item> ITEM_LEVEL_CROSSING =
            RegisterUtil.addBlockItem("level_crossing", BLOCK_LEVEL_CROSSING);

    // 万向节点：轨道方向可为任意角度（不受 MTR 16×22.5° 限制）且可由玩家绑定/改绑
    public static final RegistrySupplier<Block> BLOCK_MULTI_DIRECTION_NODE =
            RegisterUtil.addBlock("multi_direction_node", BlockMultiDirectionNode::new);
    public static final RegistrySupplier<Item> ITEM_MULTI_DIRECTION_NODE =
            RegisterUtil.addBlockItem("multi_direction_node", BLOCK_MULTI_DIRECTION_NODE);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_MULTI_DIRECTION_NODE =
            RegisterUtil.addBlockEntity("block_entity_multi_direction_node",
                    BLOCK_MULTI_DIRECTION_NODE, BlockEntityMultiDirectionNode::new);

    public static final RegistrySupplier<Block> BLOCK_TRAFFIC_LIGHT = RegisterUtil.addBlock("traffic_light", BlockTrafficLight::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_TRAFFIC_LIGHT =
            RegisterUtil.addBlockEntity("block_entity_traffic_light", BLOCK_TRAFFIC_LIGHT, BlockEntityTrafficLight::new);
    public static final RegistrySupplier<Item> ITEM_TRAFFIC_LIGHT = RegisterUtil.addBlockItem("traffic_light", BLOCK_TRAFFIC_LIGHT);

    public static final RegistrySupplier<Block> BLOCK_COLLISION_COMPENSATOR =
            RegisterUtil.addBlock("collision_compensation_block", BlockCollisionCompensator::new);
    public static final RegistrySupplier<Item> ITEM_COLLISION_COMPENSATOR =
            RegisterUtil.addBlockItem("collision_compensation_block", BLOCK_COLLISION_COMPENSATOR);

    // 道岔：三个节点标记（1 蓝 + 2 红）绑成一组单开道岔几何，无碰撞、无本体渲染
    public static final RegistrySupplier<Block> BLOCK_TURNOUT = RegisterUtil.addBlock("turnout", BlockTurnout::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_TURNOUT =
            RegisterUtil.addBlockEntity("block_entity_turnout", BLOCK_TURNOUT, BlockEntityTurnout::new);
    // 放置门禁：ItemTurnout 在客户端按同一套规则预检（1 蓝 2 红 / 轨道 / 夹角），不满足就不放置、不消耗物品
    public static final RegistrySupplier<Item> ITEM_TURNOUT = RegisterUtil.addItem("turnout",
            () -> new ItemTurnout(BLOCK_TURNOUT.get(), RegisterUtil.tabProps(new Item.Properties())));


    public static final RegistrySupplier<Block> BLOCK_CARD_MACHINE = RegisterUtil.addBlock("card_machine", () -> new BlockTicketMachine(1));
    public static final RegistrySupplier<Block> BLOCK_FARE_ADJUSTMENT_MACHINE = RegisterUtil.addBlock("fare_adjustment_machine", () -> new BlockTicketMachine(2));
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_TICKET_MACHINE = RegisterUtil.addBlockEntity("block_entity_ticket_machine", BLOCK_TICKET_MACHINE, BlockEntityTicketMachine::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_CARD_MACHINE = RegisterUtil.addBlockEntity("block_entity_card_machine", BLOCK_CARD_MACHINE, BlockEntityTicketMachine::new);
    public static final RegistrySupplier<BlockEntityType<BaseObjBlockEntity>> BLOCK_ENTITY_FARE_ADJUSTMENT_MACHINE = RegisterUtil.addBlockEntity("block_entity_fare_adjustment_machine", BLOCK_FARE_ADJUSTMENT_MACHINE, BlockEntityTicketMachine::new);
    public static final RegistrySupplier<Item> ITEM_CARD_MACHINE = RegisterUtil.addBlockItem("card_machine", BLOCK_CARD_MACHINE);
    public static final RegistrySupplier<Item> ITEM_FARE_ADJUSTMENT_MACHINE = RegisterUtil.addBlockItem("fare_adjustment_machine", BLOCK_FARE_ADJUSTMENT_MACHINE);

    public static void init() {
    }

    public static void initClient() {
        ModBlockClient.initClient();
    }
}
