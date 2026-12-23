package alchemy;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.block.Blocks;

public class AlchemyMod implements ModInitializer {
    @Override
    public void onInitialize() {
        Ai.load();
        // Shift + ПКМ пустой рукой по кузнечному столу
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || player.isSpectator()
                    || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()
                    || !level.getBlockState(hit.getBlockPos()).is(Blocks.SMITHING_TABLE))
                return InteractionResult.PASS;
            if (!level.isClientSide)
                player.openMenu(new SimpleMenuProvider((id, inv, p) -> new AlchemyMenu(id, inv),
                        Component.literal("Алхимический стол")));
            return InteractionResult.SUCCESS;
        });
    }
}
