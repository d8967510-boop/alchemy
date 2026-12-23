package alchemy;

import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

public class AlchemyMenu extends AbstractContainerMenu {
    private final SimpleContainer grid = new SimpleContainer(9);
    private final SimpleContainer results = new SimpleContainer(3);
    private final ContainerLevelAccess access;
    private final DataSlot busy = DataSlot.standalone();
    private final List<JsonObject> options = new ArrayList<>();
    private String key = "";

    public AlchemyMenu(int id, Inventory inv) {
        this(id, inv, ContainerLevelAccess.NULL);
    }

    public AlchemyMenu(int id, Inventory inv, ContainerLevelAccess access) {
        super(AlchemyMod.MENU, id);
        this.access = access;
        for (int i = 0; i < 9; i++) addSlot(new Slot(grid, i, 14 + i % 3 * 18, 22 + i / 3 * 18));
        for (int i = 0; i < 3; i++) addSlot(new Slot(results, i, 134, 18 + i * 22) {
            @Override public boolean mayPlace(ItemStack s) { return false; }
            @Override public boolean mayPickup(Player p) { return false; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(inv, i + 9, 20 + i % 9 * 18, 100 + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 20 + i * 18, 158));
        addDataSlot(busy);
    }

    boolean busy() { return busy.get() == 1; }

    private String describe() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            ItemStack s = grid.getItem(i);
            if (s.isEmpty()) continue;
            out.append("клетка ").append(i + 1).append(": ").append(s.getHoverName().getString());
            CompoundTag tag = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (tag.contains("parts"))
                out.append(" (").append(tag.getString("about"))
                   .append(" Состав: ").append(tag.getString("parts")).append(')');
            else out.append(" [ванильный: ").append(s.getItem()).append(']');
            out.append('\n');
        }
        return out.toString();
    }

    private String parts() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            ItemStack s = grid.getItem(i);
            if (s.isEmpty()) continue;
            CompoundTag tag = s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            String name = s.getHoverName().getString();
            if (tag.contains("parts")) name += " [" + tag.getString("parts") + "]";
            names.add(name);
        }
        String all = String.join(", ", names);
        return all.length() > 300 ? all.substring(0, 300) : all;
    }

    private static ItemStack toStack(JsonObject o, String parts) {
        ItemStack s = new ItemStack(AlchemyMod.THING);
        String name = o.get("name").getAsString();
        String about = o.get("description").getAsString();
        StringBuilder icon = new StringBuilder();
        var palette = o.getAsJsonObject("palette");
        var rows = o.getAsJsonArray("pixels");
        for (int y = 0; y < 16; y++) {
            String row = y < rows.size() ? rows.get(y).getAsString() : "";
            for (int x = 0; x < 16; x++) {
                String c = x < row.length() ? row.substring(x, x + 1) : ".";
                int color = 0;
                if (palette.has(c)) {
                    try {
                        color = 0xFF000000 | Integer.parseInt(palette.get(c).getAsString().replace("#", ""), 16);
                    } catch (NumberFormatException ignored) { }
                }
                icon.append(Integer.toHexString(color)).append(',');
            }
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("icon", icon.toString());
        tag.putString("about", about);
        tag.putString("parts", parts);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal(about).withStyle(ChatFormatting.GRAY),
                Component.literal("Состав: " + parts).withStyle(ChatFormatting.DARK_GRAY))));
        return s;
    }

    private void show(List<JsonObject> list) {
        options.clear();
        results.clearContent();
        String parts = parts();
        for (JsonObject o : list) {
            if (options.size() == 3) break;
            try {
                results.setItem(options.size(), toStack(o, parts));
                options.add(o);
            } catch (RuntimeException ignored) { }
        }
        broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player p, int button) {
        if (!(p instanceof ServerPlayer player) || busy()) return false;
        String now = describe();
        if (button == 0 && !now.isEmpty()) {
            boolean again = now.equals(key) && !options.isEmpty();
            key = now;
            JsonObject saved = Ai.saved(now);
            if (saved != null && !again) {
                show(List.of(saved));
                return true;
            }
            show(List.of());
            busy.set(1);
            Ai.ask(now).whenComplete((list, error) -> player.getServer().execute(() -> {
                busy.set(0);
                if (player.containerMenu != this) return;
                if (error != null)
                    player.sendSystemMessage(Component.literal("Нейросеть не ответила, попробуйте ещё раз. " + error.getCause()));
                else if (list.isEmpty())
                    player.sendSystemMessage(Component.literal("Из этого ничего логичного не получается."));
                else show(list);
                broadcastChanges();
            }));
        } else if (button >= 1 && button <= options.size() && now.equals(key)) {
            ItemStack result = results.getItem(button - 1).copy();
            Ai.save(key, options.get(button - 1));
            for (int i = 0; i < 9; i++) grid.getItem(i).shrink(1);
            player.getInventory().placeItemBackInInventory(result);
            show(List.of());
        }
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem() || (index >= 9 && index < 12)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (!moveItemStackTo(stack, index < 9 ? 12 : 0, index < 9 ? 48 : 9, false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, AlchemyMod.TABLE);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!player.level().isClientSide) clearContainer(player, grid);
    }
}
