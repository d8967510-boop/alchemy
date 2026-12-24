package alchemy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

final class ModelsClient {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    static void register() {
        EntityRendererRegistry.register(Summons.RIDE, RideRenderer::new);
    }

    /** Рисует объёмную модель, если она есть. */
    static boolean draw(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        String model = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("model");
        if (model.isEmpty()) return false;
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
        for (String box : model.split(";")) {
            String[] p = box.split(",");
            float x = Float.parseFloat(p[0]) / 16, y = Float.parseFloat(p[1]) / 16, z = Float.parseFloat(p[2]) / 16;
            float X = x + Float.parseFloat(p[3]) / 16, Y = y + Float.parseFloat(p[4]) / 16, Z = z + Float.parseFloat(p[5]) / 16;
            int c = (int) Long.parseLong(p[6], 16);
            float[][] f = {
                    {0, 0, 1, x, y, Z, X, y, Z, X, Y, Z, x, Y, Z}, {0, 0, -1, X, y, z, x, y, z, x, Y, z, X, Y, z},
                    {1, 0, 0, X, y, Z, X, y, z, X, Y, z, X, Y, Z}, {-1, 0, 0, x, y, z, x, y, Z, x, Y, Z, x, Y, z},
                    {0, 1, 0, x, Y, Z, X, Y, Z, X, Y, z, x, Y, z}, {0, -1, 0, x, y, z, X, y, z, X, y, Z, x, y, Z}};
            PoseStack.Pose last = pose.last();
            for (float[] q : f)
                for (int i = 3; i < 15; i += 3)
                    out.addVertex(last, q[i], q[i + 1], q[i + 2]).setColor(c).setUv(0, 0)
                       .setOverlay(overlay).setLight(light).setNormal(last, q[0], q[1], q[2]);
        }
        return true;
    }

    static class RideRenderer extends EntityRenderer<Summons.Ride> {
        RideRenderer(EntityRendererProvider.Context context) { super(context); }

        @Override
        public void render(Summons.Ride ride, float yaw, float delta, PoseStack pose,
                           MultiBufferSource buffers, int light) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            pose.scale(2.5f, 2.5f, 2.5f);
            pose.translate(-0.5f, 0, -0.5f);
            if (!draw(ride.getMainHandItem(), pose, buffers, light, OverlayTexture.NO_OVERLAY)) {
                pose.translate(0.5f, 0.5f, 0.5f);
                context().renderStatic(ride.getMainHandItem(), ItemDisplayContext.NONE, light,
                        OverlayTexture.NO_OVERLAY, pose, buffers, ride.level(), 0);
            }
            pose.popPose();
        }

        private net.minecraft.client.renderer.entity.ItemRenderer context() {
            return net.minecraft.client.Minecraft.getInstance().getItemRenderer();
        }

        @Override
        public ResourceLocation getTextureLocation(Summons.Ride ride) { return WHITE; }
    }
}
