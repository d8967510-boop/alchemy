package alchemy;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.List;

/** Оба стола: предметы лежат в блоке, поэтому окно можно закрывать. */
final class Station {
    static class Table extends Block implements EntityBlock {
        private final boolean engineer;

        Table(boolean engineer) {
            super(BlockBehaviour.Properties.of().strength(2.5f));
            this.engineer = engineer;
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new Entity(pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                   Player player, BlockHitResult hit) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof Entity station) {
                var access = ContainerLevelAccess.create(level, pos);
                player.openMenu(new SimpleMenuProvider((id, inv, p) -> engineer
                        ? new EngineerMenu(id, inv, access, station)
                        : state.is(AlchemyMod.BIG) ? new AlchemyMenu(AlchemyMod.BIG_MENU, 9, id, inv, access, station)
                        : new AlchemyMenu(AlchemyMod.MENU, 3, id, inv, access, station),
                        Component.literal(engineer ? "Инженерный стол"
                        : state.is(AlchemyMod.BIG) ? "Большой алхимический стол"
                        : state.is(AlchemyMod.DECON) ? "Деконструктор" : "Алхимический стол")));
            }
            return InteractionResult.SUCCESS;
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
            if (!state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof Entity station)
                Containers.dropContents(level, pos, station.grid);
            super.onRemove(state, level, pos, next, moved);
        }
    }

    static class Entity extends BlockEntity {
        final SimpleContainer grid = new SimpleContainer(81);
        final SimpleContainer results = new SimpleContainer(3);
        final List<JsonObject> options = new ArrayList<>();
        String key = "";
        boolean busy;
        final ContainerData data = new ContainerData() {
            @Override public int get(int i) { return busy ? 1 : 0; }
            @Override public void set(int i, int value) { busy = value == 1; }
            @Override public int getCount() { return 1; }
        };

        Entity(BlockPos pos, BlockState state) {
            super(AlchemyMod.STATION_ENTITY, pos, state);
            grid.addListener(c -> setChanged());
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            ContainerHelper.saveAllItems(tag, grid.getItems(), registries);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            ContainerHelper.loadAllItems(tag, grid.getItems(), registries);
        }

        /** Сообщение игроку, даже если он уже закрыл стол. */
        static void tell(ServerPlayer player, String text) {
            ServerPlayer now = player.getServer().getPlayerList().getPlayer(player.getUUID());
            if (now != null) now.sendSystemMessage(Component.literal(text));
        }
    }
}
