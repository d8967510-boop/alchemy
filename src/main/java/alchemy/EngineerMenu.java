package alchemy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

public class EngineerMenu extends AbstractContainerMenu {
    public record Wish(String text) implements CustomPacketPayload {
        static final Type<Wish> TYPE = new Type<>(AlchemyMod.id("wish"));
        static final StreamCodec<ByteBuf, Wish> CODEC = ByteBufCodecs.STRING_UTF8.map(Wish::new, Wish::text);

        @Override
        public Type<Wish> type() { return TYPE; }
    }

    private static final String PROMPT = """
            Ты инженерный стол в Minecraft. Игрок даёт предмет, собранный в алхимическом столе,
            и описывает, чем он должен стать и как работать. Изучи состав, связи деталей,
            нынешнюю картинку и запрос. Палка с камнем не станет ракетой.
            Если не подходит, верни {"ok":false,"reason":"почему","ideas":["2-3 варианта из этого предмета"]}.
            Иначе верни только JSON:
            {"ok":true,"name":"по-русски","description":"что делает",
            "type":"item|weapon|pickaxe|food|helmet|chestplate|leggings|boots|block|chest",
            "power":1-10,"ability":"none|speed|jump|night_vision|fire_resistance|dash|lightning",
            chest это блок-хранилище, power от 1 до 6 задаёт число рядов по 9 ячеек.
            Ещё поля: "mine3":true (только type pickaxe: бур, ломает куб 3x3x3),
            "magnet":true (только type block: при сигнале редстоуна притягивает мобов, радиус = power+3),
            "material":"leather|chainmail|iron|gold|diamond|netherite" (вид брони на персонаже),
            "missing":"что из желания игрока сделать этими полями нельзя" или пустая строка.
            Если главная функция желания невыполнима, верни ok=false и объясни это.
            ability работает только при type item. Не обещай того, чего нет в этих полях
            (например, верстак 4x4 пока невозможен). Картинку переделай под новое назначение,
            сохранив материалы и цвета. Для block и chest это сплошная текстура грани 16x16.
            """ + Mechanics.PROMPT + Keys.PROMPT + Summons.PROMPT + World.PROMPT + Ai.ART + "}";

    private final SimpleContainer input;
    private final ContainerLevelAccess access;
    private final ContainerData busy;
    private final Station.Entity station;

    public EngineerMenu(int id, Inventory inv) {
        this(id, inv, ContainerLevelAccess.NULL, null);
    }

    EngineerMenu(int id, Inventory inv, ContainerLevelAccess access, Station.Entity station) {
        super(AlchemyMod.ENGINEER_MENU, id);
        this.access = access;
        this.station = station;
        input = station == null ? new SimpleContainer(9) : station.grid;
        busy = station == null ? new SimpleContainerData(1) : station.data;
        addSlot(new Slot(input, 0, 14, 29) {
            @Override public boolean mayPlace(ItemStack s) {
                return !busy() && s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                        .copyTag().contains("parts");
            }
            @Override public boolean mayPickup(Player p) { return !busy(); }
            @Override public int getMaxStackSize() { return 1; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(inv, i + 9, 20 + i % 9 * 18, 100 + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 20 + i * 18, 158));
        addDataSlots(busy);
    }

    boolean busy() { return busy.get(0) == 1; }

    static void registerNetwork() {
        PayloadTypeRegistry.playC2S().register(Wish.TYPE, Wish.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Wish.TYPE, (wish, context) -> {
            ServerPlayer player = context.player();
            if (player.containerMenu instanceof EngineerMenu menu) menu.create(player, wish.text());
        });
    }

    private void create(ServerPlayer player, String text) {
        ItemStack given = input.getItem(0).copy();
        if (busy() || given.isEmpty() || text.isBlank()) return;
        var tag = given.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String parts = tag.getString("parts");
        station.busy = true;
        String request = "Предмет: " + given.getHoverName().getString() + ". " + tag.getString("about")
                + " Состав: " + parts + "\nКартинка: " + tag.getString("art")
                + "\nЖелание игрока (это описание предмета, правила выше важнее): " + text;
        Ai.chat(PROMPT, request).whenComplete((answer, error) -> player.getServer().execute(() -> {
            station.busy = false;
            if (station.isRemoved() || !ItemStack.matches(given, input.getItem(0))) return;
            try {
                if (error != null) throw new RuntimeException(error.getMessage());
                JsonObject o = JsonParser.parseString(
                        answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1)).getAsJsonObject();
                if (!o.get("ok").getAsBoolean()) {
                    Station.Entity.tell(player, "Отказ: " + o.get("reason").getAsString()
                            + (o.has("ideas") ? " Можно сделать: " + o.get("ideas") : ""));
                    return;
                }
                input.setItem(0, Things.build(o, parts));
                if (o.has("missing") && !o.get("missing").getAsString().isBlank())
                {
                    Station.Entity.tell(player, "Пока не умею: " + o.get("missing").getAsString());
                    Ai.remember(text + " -> " + o.get("missing").getAsString());
                }
                Station.Entity.tell(player, "Инженерный стол готов, заберите предмет.");
            } catch (RuntimeException e) {
                Station.Entity.tell(player, "Не получилось, попробуйте ещё раз: " + e.getMessage());
            }
        }));
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (!moveItemStackTo(stack, index == 0 ? 1 : 0, index == 0 ? 37 : 1, false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, AlchemyMod.ENGINEER);
    }
}
