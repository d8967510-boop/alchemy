package alchemy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.component.CustomData;

public class AlchemyClient implements ClientModInitializer {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    @Override
    public void onInitializeClient() {
        MenuScreens.register(AlchemyMod.MENU, TableScreen::new);
        BuiltinItemRendererRegistry.INSTANCE.register(AlchemyMod.THING, (stack, mode, pose, buffers, light, overlay) -> {
            String[] icon = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getString("icon").split(",");
            if (icon.length < 256) return;
            VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
            PoseStack.Pose last = pose.last();
            for (int i = 0; i < 256; i++) {
                int color = (int) Long.parseLong(icon[i], 16);
                if (color == 0) continue;
                float x = (i % 16) / 16f, y = (15 - i / 16) / 16f, s = 1 / 16f;
                float[][] corners = {{x, y}, {x + s, y}, {x + s, y + s}, {x, y + s}};
                for (float[] c : corners)
                    out.addVertex(last, c[0], c[1], 0.5f).setColor(color).setUv(0, 0)
                       .setOverlay(overlay).setLight(light).setNormal(last, 0, 0, 1);
            }
        });
    }

    static class TableScreen extends AbstractContainerScreen<AlchemyMenu> {
        private Button create;

        TableScreen(AlchemyMenu menu, Inventory inv, Component title) {
            super(menu, inv, title);
            imageWidth = 200;
            imageHeight = 182;
            inventoryLabelX = 20;
            inventoryLabelY = 89;
        }

        private Button button(String text, int x, int y, int width, int id) {
            return addRenderableWidget(Button.builder(Component.literal(text),
                            b -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id))
                    .bounds(leftPos + x, topPos + y, width, 18).build());
        }

        @Override
        protected void init() {
            super.init();
            create = button("Создать", 72, 40, 54, 0);
            for (int i = 0; i < 3; i++) button("Взять", 155, 17 + i * 22, 38, i + 1);
        }

        @Override
        protected void containerTick() {
            create.active = !menu.busy();
            create.setMessage(Component.literal(menu.busy() ? "Думаю..." : "Создать"));
        }

        @Override
        protected void renderBg(GuiGraphics g, float delta, int mouseX, int mouseY) {
            g.fill(leftPos - 2, topPos - 2, leftPos + imageWidth + 2, topPos + imageHeight + 2, 0xFFD6AA46);
            g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF2C203A);
            for (Slot s : menu.slots) {
                int x = leftPos + s.x, y = topPos + s.y;
                g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF5AE6D2);
                g.fill(x, y, x + 16, y + 16, 0xFF8B8B8B);
            }
        }

        @Override
        protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
            g.drawString(font, title, 14, 7, 0xFFD6AA46);
            g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xFFFFFFFF);
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
            super.render(g, mouseX, mouseY, delta);
            renderTooltip(g, mouseX, mouseY);
        }
    }
}
