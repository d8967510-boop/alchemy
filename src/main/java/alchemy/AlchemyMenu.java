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
    private final SimpleContainer grid;
    private final SimpleContainer results;
    private final ContainerLevelAccess access;
    private final ContainerData busy;
    private final Station.Entity station;

    public AlchemyMenu(int id, Inventory inv) {
        this(id, inv, ContainerLevelAccess.NULL, null);
    }

    AlchemyMenu(int id, Inventory inv, ContainerLevelAccess access, Station.Entity station) {
        super(AlchemyMod.MENU, id);
        this.access = access;
        this.station = station;
        grid = station == null ? new SimpleContainer(9) : station.grid;
        results = station == null ? new SimpleContainer(3) : station.results;
        busy = station == null ? new SimpleContainerData(1) : station.data;
        for (int i = 0; i < 9; i++) addSlot(new Slot(grid, i, 14 + i % 3 * 18, 22 + i / 3 * 18) {
            @Override public boolean mayPlace(ItemStack s) { return !busy(); }
            @Override public boolean mayPickup(Player p) { return !busy(); }
        });
        for (int i = 0; i < 3; i++) addSlot(new Slot(results, i, 134, 18 + i * 22) {
            @Override public boolean mayPlace(ItemStack s) { return false; }
            @Override public boolean mayPickup(Player p) { return false; }
        });
        for (int i = 0; i < 27; i++) addSlot(new Slot(inv, i + 9, 20 + i % 9 * 18, 100 + i / 9 * 18));
        for (int i = 0; i < 9; i++) addSlot(new Slot(inv, i, 20 + i * 18, 158));
        addDataSlots(busy);
    }

    boolean busy() { return busy.get(0) == 1; }

    private String describe() {
        StringBuilder out = new StringBuilder();
        boolean split = station != null && station.getBlockState().is(AlchemyMod.DECON);
        if (split) {
            int used = 0;
            for (int i = 0; i < 9; i++) if (!grid.getItem(i).isEmpty()) used++;
            if (used != 1) return "";
            out.append("РАЗБЕРИ\n");
        }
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

    private void show(List<JsonObject> list) {
        station.options.clear();
        results.clearContent();
        String parts = parts();
        for (JsonObject o : list) {
            if (station.options.size() == 3) break;
            try {
                results.setItem(station.options.size(), Things.build(o, parts));
                station.options.add(o);
            } catch (RuntimeException ignored) { }
        }
        broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player p, int button) {
        if (!(p instanceof ServerPlayer player) || busy()) return false;
        String now = describe();
        if (button == 0 && !now.isEmpty()) {
            boolean again = now.equals(station.key) && !station.options.isEmpty();
            station.key = now;
            var saved = Ai.saved(now);
            if (saved != null && !again) {
                show(saved);
                return true;
            }
            show(List.of());
            station.busy = true;
            Ai.ask(now).whenComplete((list, error) -> player.getServer().execute(() -> {
                station.busy = false;
                if (error != null) Station.Entity.tell(player, "Нейросеть не ответила: " + error.getMessage());
                else if (list.isEmpty()) Station.Entity.tell(player, "Из этого ничего логичного не получается.");
                else {
                    show(list);
                    Station.Entity.tell(player, "Алхимический стол готов.");
                }
            }));
        } else if (button >= 1 && button <= station.options.size() && now.equals(station.key)) {
            ItemStack result = results.getItem(button - 1).copy();
            Ai.save(station.key, station.options);
            for (int i = 0; i < 9; i++) grid.removeItem(i, 1);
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
        return stillValid(access, player, AlchemyMod.TABLE) || stillValid(access, player, AlchemyMod.DECON);
    }
}
