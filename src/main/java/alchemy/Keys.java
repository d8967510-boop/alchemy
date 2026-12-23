package alchemy;

import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/** Способности по клавишам. */
final class Keys {
    static boolean valid(String trigger) {
        return trigger.matches("key_[a-z0-9]|mouse_middle|mouse_4|mouse_5|swing|air_jump|sneak");
    }

    static final String PROMPT = """
            Ещё значения "when": key_X, где X любая латинская буква или цифра (key_r, key_k, key_5),
            mouse_middle, mouse_4, mouse_5, swing (левая кнопка), air_jump (прыжок в воздухе), sneak.
            Клавишу бери из описания игрока. Русская буква означает ту же физическую клавишу
            латинской раскладки (К это key_r). Если клавиша не названа, используй when use.
            Для этих значений поле "mode": "press" (один раз), "hold" (пока держат), "toggle" (вкл/выкл).
            Они работают с предметом в руке или надетым. Джетпак: action jetpack, mode hold или toggle.
            Правая кнопка мыши это when use. Укажи клавишу в description.
            """;

    record Press(String trigger, boolean held) implements CustomPacketPayload {
        static final Type<Press> TYPE = new Type<>(AlchemyMod.id("press"));
        static final StreamCodec<ByteBuf, Press> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Press::trigger, ByteBufCodecs.BOOL, Press::held, Press::new);

        @Override
        public Type<Press> type() { return TYPE; }
    }

    /** Когда способность снова доступна. */
    private static final Map<String, Long> READY = new HashMap<>();
    /** Включённые переключатели и время их автоматического выключения. */
    private static final Map<String, Long> ACTIVE = new HashMap<>();

    static void register() {
        PayloadTypeRegistry.playC2S().register(Press.TYPE, Press.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Press.TYPE, (press, context) -> {
            if (valid(press.trigger())) fire(context.player(), press.trigger(), press.held());
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 5 != 0) return;
            for (String key : java.util.List.copyOf(ACTIVE.keySet())) {
                String[] parts = key.split("/");
                ServerPlayer player = server.getPlayerList().getPlayer(java.util.UUID.fromString(parts[0]));
                if (player == null || player.level().getGameTime() > ACTIVE.get(key)
                        || !repeat(player, parts[1])) {
                    ACTIVE.remove(key);
                    if (player != null) {
                        READY.put(key, player.level().getGameTime() + 200);
                        player.displayClientMessage(Component.literal("Способность выключена"), true);
                    }
                }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            READY.clear();
            ACTIVE.clear();
        });
    }

    private static ItemStack[] equipped(ServerPlayer player) {
        ItemStack[] out = new ItemStack[6];
        int i = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
            out[i++] = player.getItemBySlot(slot);
        return out;
    }

    private static void apply(ServerPlayer player, JsonObject m) {
        try {
            Mechanics.apply(m, m.get("action").getAsString(), player.serverLevel(), player.position(), player, null);
        } catch (RuntimeException e) {
            System.err.println("Плохая механика: " + e.getMessage());
        }
    }

    private static String mode(JsonObject m) {
        String mode = m.has("mode") ? m.get("mode").getAsString() : "press";
        String action = m.has("action") ? m.get("action").getAsString() : "";
        // удерживать и переключать можно только движение, не взрывы и не призыв
        return Movement.NAMES.contains(action) ? mode : "press";
    }

    private static boolean repeat(ServerPlayer player, String trigger) {
        boolean found = false;
        for (ItemStack stack : equipped(player))
            for (JsonObject m : Mechanics.list(stack, trigger))
                if (mode(m).equals("toggle")) {
                    apply(player, m);
                    found = true;
                }
        return found;
    }

    private static void fire(ServerPlayer player, String trigger, boolean held) {
        if (player.isSpectator() || !player.isAlive()) return;
        String key = player.getUUID() + "/" + trigger;
        long now = player.level().getGameTime();
        if (!held && ACTIVE.remove(key) != null) {
            READY.put(key, now + 100);
            player.displayClientMessage(Component.literal("Способность выключена"), true);
            return;
        }
        for (ItemStack stack : equipped(player))
            for (JsonObject m : Mechanics.list(stack, trigger)) {
                String action = m.has("action") ? m.get("action").getAsString() : "";
                if (action.equals("jetpack")) {
                    if (!held) Extras.toggleFlight(player, trigger);
                    return;
                }
            }
        long wait = READY.getOrDefault(key, 0L) - now;
        if (wait > 0) {
            if (!held) player.displayClientMessage(
                    Component.literal("Перезарядка: " + (wait + 19) / 20 + " с"), true);
            return;
        }
        int cooldown = 0;
        for (ItemStack stack : equipped(player))
            for (JsonObject m : Mechanics.list(stack, trigger)) {
                String mode = mode(m);
                if (held && !mode.equals("hold")) continue;
                if (mode.equals("toggle")) {
                    ACTIVE.put(key, now + 400);
                    player.displayClientMessage(Component.literal("Способность включена на 20 секунд"), true);
                } else {
                    apply(player, m);
                    int seconds = m.has("cooldown") ? m.get("cooldown").getAsInt() : 2;
                    if (mode.equals("press")) cooldown = Math.max(cooldown, Math.max(1, Math.min(60, seconds)) * 20);
                }
            }
        if (cooldown > 0) READY.put(key, now + cooldown);
    }
}
