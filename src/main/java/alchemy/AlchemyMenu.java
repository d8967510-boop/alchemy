package alchemy;

import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

public class AlchemyMenu extends ChestMenu {
    private static final int[] GRID = {1, 2, 3, 10, 11, 12, 19, 20, 21};
    private static final int[] RESULTS = {7, 16, 25};
    private static final int CRAFT = 14;

    private final SimpleContainer box;
    private final List<JsonObject> options = new ArrayList<>();
    private String key = "";
    private boolean busy;

    public AlchemyMenu(int id, Inventory inv) {
        this(id, inv, new SimpleContainer(27));
    }

    private AlchemyMenu(int id, Inventory inv, SimpleContainer box) {
        super(MenuType.GENERIC_9x3, id, inv, box, 3);
        this.box = box;
        for (int i = 0; i < 27; i++) if (!isGrid(i)) box.setItem(i, filler());
        button("Создать / перегенерировать");
    }

    private static boolean isGrid(int slot) {
        for (int g : GRID) if (g == slot) return true;
        return false;
    }

    private static ItemStack named(Item item, String name) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    private static ItemStack filler() {
        return named(Items.GRAY_STAINED_GLASS_PANE, " ");
    }

    private void button(String text) {
        box.setItem(CRAFT, named(Items.NETHER_STAR, text));
    }

    /** Описание сетки: ключ рецепта и одновременно запрос для нейросети. */
    private String describe() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            ItemStack s = box.getItem(GRID[i]);
            if (s.isEmpty()) continue;
            out.append("клетка ").append(i + 1).append(": ")
               .append(BuiltInRegistries.ITEM.getKey(s.getItem()));
            Component custom = s.get(DataComponents.CUSTOM_NAME);
            if (custom != null) out.append(" «").append(custom.getString()).append("»");
            out.append('\n');
        }
        return out.toString();
    }

    private static ItemStack toStack(JsonObject o) {
        ResourceLocation id = ResourceLocation.tryParse(o.get("item").getAsString());
        Item item = id == null ? Items.PAPER
                : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.PAPER);
        if (item == Items.AIR) item = Items.PAPER;
        ItemStack s = named(item, o.get("name").getAsString());
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(
                o.get("description").getAsString()).withStyle(ChatFormatting.GRAY))));
        s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    private void show(List<JsonObject> list) {
        options.clear();
        for (JsonObject o : list) {
            if (options.size() == 3) break;
            try {
                toStack(o);
                options.add(o);
            } catch (RuntimeException e) {
                // неполный ответ нейросети: пропускаем вариант
            }
        }
        for (int i = 0; i < 3; i++)
            box.setItem(RESULTS[i], i < options.size() ? toStack(options.get(i)) : filler());
        broadcastChanges();
    }

    private void generate(ServerPlayer player) {
        String now = describe();
        if (busy || now.isEmpty()) return;
        boolean regenerate = now.equals(key) && !options.isEmpty();
        key = now;
        JsonObject saved = Ai.saved(now);
        if (saved != null && !regenerate) {
            show(List.of(saved));
            return;
        }
        busy = true;
        show(List.of());
        button("Думаю...");
        Ai.ask(now).whenComplete((list, error) -> player.getServer().execute(() -> {
            busy = false;
            if (player.containerMenu != this) return;
            button("Создать / перегенерировать");
            if (error != null) {
                player.sendSystemMessage(Component.literal("Ошибка нейросети: " + error.getMessage()));
                broadcastChanges();
            } else show(list);
        }));
    }

    private void take(ServerPlayer player, int index) {
        if (busy || index >= options.size() || !describe().equals(key)) return;
        JsonObject chosen = options.get(index);
        ItemStack result = toStack(chosen);
        for (int g : GRID) box.getItem(g).shrink(1);
        Ai.save(key, chosen);
        player.getInventory().placeItemBackInInventory(result);
        show(List.of());
    }

    @Override
    public void clicked(int slot, int mouse, ClickType type, Player player) {
        if (type == ClickType.PICKUP_ALL) return;
        if (slot >= 0 && slot < 27 && !isGrid(slot)) {
            if (type == ClickType.PICKUP && player instanceof ServerPlayer sp) {
                if (slot == CRAFT) generate(sp);
                for (int i = 0; i < 3; i++) if (slot == RESULTS[i]) take(sp, i);
            }
            return;
        }
        super.clicked(slot, mouse, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return slot.container != box || isGrid(slot.getContainerSlot());
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        for (int g : GRID)
            player.getInventory().placeItemBackInInventory(box.removeItemNoUpdate(g));
    }
}
