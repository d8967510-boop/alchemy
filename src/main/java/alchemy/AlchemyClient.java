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
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.client.rendering.v1.ArmorRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.component.CustomData;

public class AlchemyClient implements ClientModInitializer {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    @Override
    public void onInitializeClient() {
        KeysClient.register();
        ModelsClient.register();
        MenuScreens.register(AlchemyMod.MENU, TableScreen::new);
        MenuScreens.register(AlchemyMod.BIG_MENU, TableScreen::new);
        MenuScreens.register(AlchemyMod.ENGINEER_MENU, EngineerScreen::new);
        for (var item : Things.ALL)
            BuiltinItemRendererRegistry.INSTANCE.register(item, (stack, mode, pose, buffers, light, overlay) -> {
                if (ModelsClient.draw(stack, pose, buffers, light, overlay)) return;
                if (stack.is(Things.CUBE_ITEM)) cube(stack, pose, buffers, light, overlay);
                else face(stack, pose, buffers, light, overlay, 0.5f);
            });
        ArmorRenderer.register((pose, buffers, stack, entity, slot, light, context) -> {
            var model = new HumanoidModel<LivingEntity>(Minecraft.getInstance().getEntityModels()
                    .bakeLayer(slot == EquipmentSlot.LEGS ? ModelLayers.PLAYER_INNER_ARMOR : ModelLayers.PLAYER_OUTER_ARMOR));
            context.copyPropertiesTo(model);
            model.setAllVisible(false);
            model.head.visible = slot == EquipmentSlot.HEAD;
            model.body.visible = slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS;
            model.leftArm.visible = model.rightArm.visible = slot == EquipmentSlot.CHEST;
            model.leftLeg.visible = model.rightLeg.visible = slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET;
            String kind = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getString("material");
            if (!java.util.List.of("leather", "chainmail", "gold", "diamond", "netherite").contains(kind))
                kind = "iron";
            int color = kind.equals("leather") || kind.equals("iron") ? mainColor(stack) : 0xFFFFFFFF;
            var texture = ResourceLocation.withDefaultNamespace("textures/models/armor/" + kind + "_layer_"
                    + (slot == EquipmentSlot.LEGS ? 2 : 1) + ".png");
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.armorCutoutNoCull(texture)),
                    light, OverlayTexture.NO_OVERLAY, color);
        }, Things.HELMET, Things.CHEST, Things.LEGS, Things.BOOTS);
        BlockEntityRenderers.register(Things.CUBE_ENTITY, context ->
                (be, delta, pose, buffers, light, overlay) -> {
                    if (!ModelsClient.draw(be.item, pose, buffers, light, overlay))
                        cube(be.item, pose, buffers, light, overlay);
                });
    }

    private static int mainColor(ItemStack stack) {
        var count = new java.util.HashMap<String, Integer>();
        for (String c : stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("icon").split(","))
            if (c.length() == 8) count.merge(c, 1, Integer::sum);
        // контур тёмный, поэтому берём самый частый из светлых цветов
        return count.entrySet().stream()
                .filter(e -> {
                    int v = (int) Long.parseLong(e.getKey(), 16);
                    return ((v >> 16 & 255) + (v >> 8 & 255) + (v & 255)) > 180;
                })
                .max(java.util.Map.Entry.comparingByValue())
                .map(e -> (int) Long.parseLong(e.getKey(), 16)).orElse(0xFFFFFFFF);
    }

    private static void cube(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        for (int i = 0; i < 6; i++) {
            pose.pushPose();
            pose.translate(0.5f, 0.5f, 0.5f);
            pose.mulPose(i < 4 ? Axis.YP.rotationDegrees(i * 90) : Axis.XP.rotationDegrees(i == 4 ? 90 : -90));
            pose.translate(-0.5f, -0.5f, -0.5f);
            face(stack, pose, buffers, light, overlay, 1f);
            pose.popPose();
        }
    }

    private static void face(ItemStack stack, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay, float z) {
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
                out.addVertex(last, c[0], c[1], z).setColor(color).setUv(0, 0)
                   .setOverlay(overlay).setLight(light).setNormal(last, 0, 0, 1);
        }
    }

    static class EngineerScreen extends AbstractContainerScreen<EngineerMenu> {
        private EditBox wish;
        private Button create;

        EngineerScreen(EngineerMenu menu, Inventory inv, Component title) {
            super(menu, inv, title);
            imageWidth = 200;
            imageHeight = 182;
            inventoryLabelX = 20;
            inventoryLabelY = 89;
        }

        @Override
        protected void init() {
            super.init();
            String old = wish == null ? "" : wish.getValue();
            wish = new EditBox(font, leftPos + 40, topPos + 28, 148, 18, Component.literal("Желание"));
            wish.setMaxLength(200);
            wish.setHint(Component.literal("Что сделать?"));
            wish.setValue(old);
            addRenderableWidget(wish);
            create = addRenderableWidget(Button.builder(Component.literal("Создать"),
                    b -> ClientPlayNetworking.send(new EngineerMenu.Wish(wish.getValue())))
                    .bounds(leftPos + 40, topPos + 54, 148, 18).build());
        }

        @Override
        protected void containerTick() {
            create.active = !menu.busy();
            create.setMessage(Component.literal(menu.busy() ? "Думаю..." : "Создать"));
        }

        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            if (key != 256 && wish.isFocused()) {
                wish.keyPressed(key, scan, modifiers);
                return true;
            }
            return super.keyPressed(key, scan, modifiers);
        }

        @Override
        protected void renderBg(GuiGraphics g, float delta, int mouseX, int mouseY) {
            panel(g, menu.slots, leftPos, topPos, imageWidth, imageHeight);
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

    private static void panel(GuiGraphics g, Iterable<Slot> slots, int left, int top, int w, int h) {
        g.fill(left - 2, top - 2, left + w + 2, top + h + 2, 0xFFD6AA46);
        g.fill(left, top, left + w, top + h, 0xFF2C203A);
        for (Slot s : slots) {
            int x = left + s.x, y = top + s.y;
            g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF5AE6D2);
            g.fill(x, y, x + 16, y + 16, 0xFF8B8B8B);
        }
    }

    static class TableScreen extends AbstractContainerScreen<AlchemyMenu> {
        private Button create;

        TableScreen(AlchemyMenu menu, Inventory inv, Component title) {
            super(menu, inv, title);
            imageWidth = menu.side == 3 ? 200 : 258;
            imageHeight = menu.inventoryY() + 82;
            inventoryLabelX = menu.side == 3 ? 20 : 48;
            inventoryLabelY = menu.inventoryY() - 11;
        }

        private Button button(String text, int x, int y, int width, int id) {
            return addRenderableWidget(Button.builder(Component.literal(text),
                            b -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id))
                    .bounds(leftPos + x, topPos + y, width, 18).build());
        }

        @Override
        protected void init() {
            super.init();
            boolean small = menu.side == 3;
            create = button("Создать", small ? 72 : 190, small ? 40 : 90, small ? 54 : 60, 0);
            for (int i = 0; i < 3; i++) button("Взять", small ? 155 : 211, 17 + i * 22, 38, i + 1);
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
