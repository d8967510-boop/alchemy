package alchemy;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public class AlchemyMod implements ModInitializer {
    public static final Block TABLE = new Station.Table(false);
    public static final Item THING = new Things.Gadget();
    public static final Block ENGINEER = new Station.Table(true);
    public static MenuType<EngineerMenu> ENGINEER_MENU;
    public static MenuType<AlchemyMenu> MENU;
    static BlockEntityType<Station.Entity> STATION_ENTITY;

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("alchemy", path);
    }

    @Override
    public void onInitialize() {
        Ai.load();
        Registry.register(BuiltInRegistries.BLOCK, id("table"), TABLE);
        Registry.register(BuiltInRegistries.ITEM, id("table"), new BlockItem(TABLE, new Item.Properties()));
        Registry.register(BuiltInRegistries.ITEM, id("thing"), THING);
        MENU = Registry.register(BuiltInRegistries.MENU, id("table"),
                new MenuType<>(AlchemyMenu::new, FeatureFlags.VANILLA_SET));
        Things.register();
        Registry.register(BuiltInRegistries.BLOCK, id("engineer"), ENGINEER);
        Registry.register(BuiltInRegistries.ITEM, id("engineer"), new BlockItem(ENGINEER, new Item.Properties()));
        ENGINEER_MENU = Registry.register(BuiltInRegistries.MENU, id("engineer"),
                new MenuType<>(EngineerMenu::new, FeatureFlags.VANILLA_SET));
        STATION_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("station"),
                BlockEntityType.Builder.of(Station.Entity::new, TABLE, ENGINEER).build(null));
        EngineerMenu.registerNetwork();
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(e -> e.accept(ENGINEER));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(e -> e.accept(TABLE));
    }
}
