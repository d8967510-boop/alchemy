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
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public class AlchemyMod implements ModInitializer {
    public static final Block TABLE = new TableBlock();
    public static final Item THING = new Item(new Item.Properties());
    public static MenuType<AlchemyMenu> MENU;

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
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(e -> e.accept(TABLE));
    }

    static class TableBlock extends Block {
        TableBlock() {
            super(BlockBehaviour.Properties.of().strength(2.5f));
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                   Player player, BlockHitResult hit) {
            if (!level.isClientSide)
                player.openMenu(new SimpleMenuProvider(
                        (id, inv, p) -> new AlchemyMenu(id, inv, ContainerLevelAccess.create(level, pos)),
                        Component.literal("Алхимический стол")));
            return InteractionResult.SUCCESS;
        }
    }
}
