package com.fangsu.creativeTabs;

import com.fangsu.mappings.ComponentHelper;
import com.fangsu.blocks.ModBlocks;
import com.fangsu.items.ModItems;
import com.fangsu.utils.RegisterUtil;
import dev.architectury.registry.registries.RegistrySupplier;
import net.minecraft.world.item.CreativeModeTab;

public class ModCreativeTabs {
    //#if MC_VERSION >= 12000
    public static final RegistrySupplier<CreativeModeTab> FANGSU_MAIN = RegisterUtil.addCreativeTab(
            "main",
            ComponentHelper.translatable("tab.fangsu.main").getString(),
            ModBlocks.ITEM_TICKET_BARRIER,
            ModItems.ITEM_WRENCH,
            ModItems.ITEM_DISPLACEMENT_TOOL,
            ModItems.ITEM_HYBRID_CREATOR,
            ModItems.ITEM_CURVED_PLATFORM,
            ModBlocks.ITEM_ESCALATOR_NODE,
            ModBlocks.ITEM_ESCALATOR_LANDING_PLATE,
            ModItems.ITEM_ESCALATOR_CONNECTOR,
            ModItems.ITEM_PLATFORM_RAIL_SELECTOR,
            ModItems.ITEM_BYPASS_RAIL,
            ModItems.ITEM_PARKING_RAIL,
            ModItems.ITEM_PLATFORM_CONFIGURATOR,
            ModItems.ITEM_SCREENDOOR_CONFIGURATOR,
            ModBlocks.ITEM_TICKET_BARRIER,
            ModBlocks.ITEM_AUTO_PLATFORM_COMPONENT,
            ModBlocks.ITEM_SCREENDOOR,
            ModBlocks.ITEM_SCREENDOOR_GLASS,
            ModBlocks.ITEM_DUANMEN,
            ModBlocks.ITEM_SIGN,
            ModBlocks.ITEM_SIGN_ON_WALL,
            ModBlocks.ITEM_PIDS,
            ModBlocks.ITEM_DIAOBAN,
            ModBlocks.ITEM_TICKET_MACHINE,
            ModBlocks.ITEM_CARD_MACHINE,
            ModBlocks.ITEM_FARE_ADJUSTMENT_MACHINE,
            ModBlocks.ITEM_RIS,
            ModBlocks.ITEM_SIS,
            ModBlocks.ITEM_ANNOUNCEMENT_SPEAKER,
            ModBlocks.ITEM_ADV_BOARD,
            ModBlocks.ITEM_TRAIN_DATA_SENDER,
            ModBlocks.ITEM_SCREENDOOR_CENTRAL_CONTROL,
            ModBlocks.ITEM_TRAFFIC_LIGHT,
            ModBlocks.ITEM_MULTI_DIRECTION_NODE,
            ModBlocks.ITEM_COLLISION_COMPENSATOR,
            ModBlocks.ITEM_LEVEL_CROSSING,
            ModBlocks.ITEM_ROTATING_RAIL,
            ModItems.ITEM_NODE_MARKER_RED,
            ModItems.ITEM_NODE_MARKER_BLUE,
            ModItems.ITEM_MARKER_CLEARER,
            ModBlocks.ITEM_TURNOUT
    );
    //#elseif MC_VERSION >= 11903
    //$$ public static final CreativeModeTab FANGSU_MAIN = RegisterUtil.addCreativeTab(
    //$$         "main",
    //$$         ComponentHelper.translatable("tab.fangsu.main").getString(),
    //$$         ModBlocks.ITEM_TICKET_BARRIER,
    //$$         ModItems.ITEM_WRENCH,
    //$$         ModItems.ITEM_DISPLACEMENT_TOOL,
    //$$         ModItems.ITEM_HYBRID_CREATOR,
    //$$         ModItems.ITEM_CURVED_PLATFORM,
    //$$         ModBlocks.ITEM_ESCALATOR_NODE,
    //$$         ModBlocks.ITEM_ESCALATOR_LANDING_PLATE,
    //$$         ModItems.ITEM_ESCALATOR_CONNECTOR,
    //$$         ModItems.ITEM_PLATFORM_RAIL_SELECTOR,
    //$$         ModItems.ITEM_BYPASS_RAIL,
    //$$         ModItems.ITEM_PARKING_RAIL,
    //$$         ModItems.ITEM_PLATFORM_CONFIGURATOR,
    //$$         ModItems.ITEM_SCREENDOOR_CONFIGURATOR,
    //$$         ModBlocks.ITEM_TICKET_BARRIER,
    //$$         ModBlocks.ITEM_AUTO_PLATFORM_COMPONENT,
    //$$         ModBlocks.ITEM_SCREENDOOR,
    //$$         ModBlocks.ITEM_SCREENDOOR_GLASS,
    //$$         ModBlocks.ITEM_DUANMEN,
    //$$         ModBlocks.ITEM_SIGN,
    //$$         ModBlocks.ITEM_SIGN_ON_WALL,
    //$$         ModBlocks.ITEM_PIDS,
    //$$         ModBlocks.ITEM_DIAOBAN,
    //$$         ModBlocks.ITEM_TICKET_MACHINE,
    //$$         ModBlocks.ITEM_CARD_MACHINE,
    //$$         ModBlocks.ITEM_FARE_ADJUSTMENT_MACHINE,
    //$$         ModBlocks.ITEM_RIS,
    //$$         ModBlocks.ITEM_SIS,
    //$$         ModBlocks.ITEM_ANNOUNCEMENT_SPEAKER,
    //$$         ModBlocks.ITEM_ADV_BOARD,
    //$$         ModBlocks.ITEM_TRAIN_DATA_SENDER,
    //$$         ModBlocks.ITEM_SCREENDOOR_CENTRAL_CONTROL,
    //$$         ModBlocks.ITEM_ROTATING_RAIL,
    //$$         ModBlocks.ITEM_MULTI_DIRECTION_NODE,
    //$$         ModBlocks.ITEM_COLLISION_COMPENSATOR,
    //$$         ModBlocks.ITEM_LEVEL_CROSSING,
    //$$         ModItems.ITEM_NODE_MARKER_RED,
    //$$         ModItems.ITEM_NODE_MARKER_BLUE,
    //$$         ModItems.ITEM_MARKER_CLEARER,
    //$$         ModBlocks.ITEM_TURNOUT
    //$$ );
    //#else
    //$$public static final CreativeModeTab FANGSU_MAIN = dev.architectury.registry.CreativeTabRegistry.create(
    //$$        new net.minecraft.resources.ResourceLocation("fangsu", "main"),
    //$$        () -> new net.minecraft.world.item.ItemStack(ModBlocks.ITEM_TICKET_BARRIER.get())
    //$$);
    //#endif

    public static void init() {
    }
}
