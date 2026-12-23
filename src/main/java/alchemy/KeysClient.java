package alchemy;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

/** Следит только за теми клавишами, которые записаны в надетых или взятых в руку предметах. */
final class KeysClient {
    private static final Set<String> down = new HashSet<>();
    private static boolean onGround = true;
    private static int ticks;

    static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.screen != null) return;
            ticks++;
            Set<String> wanted = new HashSet<>();
            for (ItemStack stack : client.player.getHandSlots()) collect(stack, wanted);
            for (ItemStack stack : client.player.getArmorSlots()) collect(stack, wanted);
            Set<String> now = new HashSet<>();
            for (String trigger : wanted) {
                if (!pressed(client, trigger)) continue;
                now.add(trigger);
                boolean fresh = !down.contains(trigger);
                if (trigger.equals("air_jump")) fresh = fresh && !onGround;
                if (fresh) ClientPlayNetworking.send(new Keys.Press(trigger, false));
                else if (ticks % 5 == 0 && (trigger.startsWith("key_") || trigger.startsWith("mouse_")))
                    ClientPlayNetworking.send(new Keys.Press(trigger, true));
            }
            down.clear();
            down.addAll(now);
            onGround = client.player.onGround();
        });
    }

    private static void collect(ItemStack stack, Set<String> out) {
        String json = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("mechanics");
        if (json.isEmpty()) return;
        try {
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                String when = e.getAsJsonObject().get("when").getAsString();
                if (Keys.valid(when)) out.add(when);
            }
        } catch (RuntimeException ignored) { }
    }

    private static boolean pressed(Minecraft client, String trigger) {
        long window = client.getWindow().getWindow();
        return switch (trigger) {
            case "swing" -> client.options.keyAttack.isDown();
            case "air_jump" -> client.options.keyJump.isDown();
            case "sneak" -> client.options.keyShift.isDown();
            case "mouse_middle" -> GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_MIDDLE) == GLFW.GLFW_PRESS;
            case "mouse_4" -> GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_4) == GLFW.GLFW_PRESS;
            case "mouse_5" -> GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_5) == GLFW.GLFW_PRESS;
            // коды букв и цифр в GLFW совпадают с их символами
            default -> InputConstants.isKeyDown(window, Character.toUpperCase(trigger.charAt(4)));
        };
    }
}
