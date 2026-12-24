package alchemy;

import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class Things {
    static final Block CUBE = new Cube();
    static final Item CUBE_ITEM = new BlockItem(CUBE, new Item.Properties());
    static final Item HELMET = new Armor(EquipmentSlot.HEAD);
    static final Item CHEST = new Armor(EquipmentSlot.CHEST);
    static final Item LEGS = new Armor(EquipmentSlot.LEGS);
    static final Item BOOTS = new Armor(EquipmentSlot.FEET);
    static final List<Item> ALL = new ArrayList<>();
    static BlockEntityType<CubeEntity> CUBE_ENTITY;

    static void register() {
        Registry.register(BuiltInRegistries.BLOCK, AlchemyMod.id("cube"), CUBE);
        item("cube", CUBE_ITEM);
        item("helmet", HELMET);
        item("chestplate", CHEST);
        item("leggings", LEGS);
        item("boots", BOOTS);
        ALL.add(AlchemyMod.THING);
        CUBE_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, AlchemyMod.id("cube"),
                BlockEntityType.Builder.of(CubeEntity::new, CUBE).build(null));
    }

    private static void item(String name, Item item) {
        Registry.register(BuiltInRegistries.ITEM, AlchemyMod.id(name), item);
        ALL.add(item);
    }

    static ItemStack build(JsonObject o, String parts) {
        String type = o.has("type") ? o.get("type").getAsString() : "item";
        int power = o.has("power") ? Math.max(1, Math.min(10, o.get("power").getAsInt())) : 1;
        ItemStack s = new ItemStack(switch (type) {
            case "block", "chest" -> CUBE_ITEM;
            case "helmet" -> HELMET;
            case "chestplate" -> CHEST;
            case "leggings" -> LEGS;
            case "boots" -> BOOTS;
            default -> AlchemyMod.THING;
        });
        String name = o.get("name").getAsString();
        String about = o.get("description").getAsString();

        var palette = o.getAsJsonObject("palette");
        var rows = o.getAsJsonArray("pixels");
        StringBuilder icon = new StringBuilder();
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
        tag.putString("art", palette + " " + rows);
        if (type.equals("creature") && o.has("creature")) tag.putString("creature", o.get("creature").toString());
        if (type.equals("vehicle")) tag.putBoolean("fly", o.has("fly") && o.get("fly").getAsBoolean());
        if (o.has("model")) {
            StringBuilder boxes = new StringBuilder();
            int count = 0;
            for (var element : o.getAsJsonArray("model")) {
                var b = element.getAsJsonArray();
                if (b.size() < 7 || count++ >= 24) continue;
                for (int i = 0; i < 6; i++) boxes.append(Math.max(0, Math.min(16, b.get(i).getAsFloat()))).append(',');
                String hex = b.get(6).getAsString().replace("#", "");
                boxes.append("ff").append(hex.matches("[0-9a-fA-F]{6}") ? hex : "888888").append(';');
            }
            tag.putString("model", boxes.toString());
        }
        if (o.has("mechanics")) tag.putString("mechanics", o.get("mechanics").toString());
        tag.putBoolean("mine3", type.equals("pickaxe") && o.has("mine3") && o.get("mine3").getAsBoolean());
        if (type.equals("block") && o.has("magnet") && o.get("magnet").getAsBoolean())
            tag.putInt("magnet", power + 3);
        tag.putString("material", o.has("material") ? o.get("material").getAsString() : "iron");
        if (type.equals("chest")) tag.putInt("rows", Math.min(power, 6));
        tag.putString("ability", o.has("ability") ? o.get("ability").getAsString() : "none");
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal(about).withStyle(ChatFormatting.GRAY),
                Component.literal("Состав: " + parts).withStyle(ChatFormatting.DARK_GRAY))));

        if (o.has("mechanics")) {
            var lines = new ArrayList<Component>(s.get(DataComponents.LORE).lines());
            for (var element : o.getAsJsonArray("mechanics")) {
                var m = element.getAsJsonObject();
                lines.add(Component.literal("⚙ " + (m.has("when") ? m.get("when").getAsString() : "?") + " → "
                        + (m.has("action") ? m.get("action").getAsString() : "?")).withStyle(ChatFormatting.AQUA));
            }
            s.set(DataComponents.LORE, new ItemLore(lines));
        }

        switch (type) {
            case "food" -> s.set(DataComponents.FOOD,
                    new FoodProperties.Builder().nutrition(power).saturationModifier(0.5f).build());
            case "weapon" -> attribute(s, Attributes.ATTACK_DAMAGE, power, EquipmentSlotGroup.MAINHAND);
            case "pickaxe" -> s.set(DataComponents.TOOL, new Tool(
                    List.of(Tool.Rule.minesAndDrops(BlockTags.MINEABLE_WITH_PICKAXE, 2f + power * 2),
                            Tool.Rule.minesAndDrops(BlockTags.MINEABLE_WITH_SHOVEL, 2f + power * 2)), 1f, 1));
            case "helmet" -> attribute(s, Attributes.ARMOR, Math.min(power, 3), EquipmentSlotGroup.HEAD);
            case "chestplate" -> attribute(s, Attributes.ARMOR, Math.min(power, 8), EquipmentSlotGroup.CHEST);
            case "leggings" -> attribute(s, Attributes.ARMOR, Math.min(power, 6), EquipmentSlotGroup.LEGS);
            case "boots" -> attribute(s, Attributes.ARMOR, Math.min(power, 3), EquipmentSlotGroup.FEET);
            default -> { }
        }
        return s;
    }

    private static void attribute(ItemStack s, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a,
                                  double value, EquipmentSlotGroup slot) {
        s.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(a, new AttributeModifier(AlchemyMod.id("power"), value, AttributeModifier.Operation.ADD_VALUE), slot)
                .build());
    }

    static class Gadget extends Item {
        Gadget() { super(new Item.Properties()); }

        @Override
        public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
            if (attacker instanceof Player player && !player.getCooldowns().isOnCooldown(this)) {
                int cooldown = Mechanics.run(stack, "hit", player.level(), player.position(), player, target);
                if (cooldown > 0) player.getCooldowns().addCooldown(this, cooldown);
            }
            return true;
        }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (entity instanceof Player player && (selected || player.getOffhandItem() == stack))
                Mechanics.run(stack, "tick", level, player.position(), player, null);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (Summons.use(stack, level, player))
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            int cooldown = Mechanics.run(stack, "use", level, player.position(), player, null);
            if (cooldown > 0) {
                player.getCooldowns().addCooldown(this, cooldown);
                return InteractionResultHolder.success(stack);
            }
            String ability = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getString("ability");
            var effect = switch (ability) {
                case "speed" -> MobEffects.MOVEMENT_SPEED;
                case "jump" -> MobEffects.JUMP;
                case "night_vision" -> MobEffects.NIGHT_VISION;
                case "fire_resistance" -> MobEffects.FIRE_RESISTANCE;
                default -> null;
            };
            if (effect == null && !ability.equals("dash") && !ability.equals("lightning"))
                return super.use(level, player, hand);
            if (!level.isClientSide) {
                if (effect != null) player.addEffect(new MobEffectInstance(effect, 600, 1));
                else if (ability.equals("dash")) {
                    Vec3 look = player.getLookAngle();
                    player.push(look.x * 1.5, look.y * 0.8 + 0.3, look.z * 1.5);
                    player.hurtMarked = true;
                } else {
                    LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
                    if (bolt != null) {
                        bolt.moveTo(player.pick(30, 0, false).getLocation());
                        level.addFreshEntity(bolt);
                    }
                }
                player.getCooldowns().addCooldown(this, 600);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
    }

    static class Armor extends Item implements Equipable {
        private final EquipmentSlot slot;

        Armor(EquipmentSlot slot) {
            super(new Item.Properties().stacksTo(1));
            this.slot = slot;
        }

        @Override
        public EquipmentSlot getEquipmentSlot() { return slot; }

        @Override
        public void inventoryTick(ItemStack stack, Level level, Entity entity, int index, boolean selected) {
            if (entity instanceof Player player && player.getItemBySlot(slot) == stack)
                Mechanics.run(stack, "tick", level, player.position(), player, null);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            return swapWithEquipmentSlot(this, level, player, hand);
        }
    }

    static class Cube extends Block implements EntityBlock {
        Cube() { super(BlockBehaviour.Properties.of().strength(1.5f).noOcclusion()); }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new CubeEntity(pos, state);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
                Level level, BlockState state, BlockEntityType<T> type) {
            if (level.isClientSide || type != CUBE_ENTITY) return null;
            return (world, pos, s, be) -> {
                if (world.hasNeighborSignal(pos))
                    Mechanics.run(((CubeEntity) be).item, "redstone", world, Vec3.atCenterOf(pos), null, null);
                int radius = ((CubeEntity) be).item.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                        .copyTag().getInt("magnet");
                if (radius == 0 || !world.hasNeighborSignal(pos)) return;
                Vec3 center = Vec3.atCenterOf(pos);
                for (Mob mob : world.getEntitiesOfClass(Mob.class,
                        new net.minecraft.world.phys.AABB(pos).inflate(radius))) {
                    Vec3 way = center.subtract(mob.position());
                    if (way.length() < 1.3) continue;
                    mob.setDeltaMovement(mob.getDeltaMovement().scale(0.8).add(way.normalize().scale(0.15)));
                    mob.hurtMarked = true;
                }
            };
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.ENTITYBLOCK_ANIMATED;
        }

        @Override
        protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                Player player, net.minecraft.world.phys.BlockHitResult hit) {
            if (!(level.getBlockEntity(pos) instanceof CubeEntity cube) || cube.rows() == 0)
                return net.minecraft.world.InteractionResult.PASS;
            if (!level.isClientSide) {
                var types = new net.minecraft.world.inventory.MenuType<?>[]{
                        net.minecraft.world.inventory.MenuType.GENERIC_9x1, net.minecraft.world.inventory.MenuType.GENERIC_9x2,
                        net.minecraft.world.inventory.MenuType.GENERIC_9x3, net.minecraft.world.inventory.MenuType.GENERIC_9x4,
                        net.minecraft.world.inventory.MenuType.GENERIC_9x5, net.minecraft.world.inventory.MenuType.GENERIC_9x6};
                int rows = cube.rows();
                player.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, p) ->
                        new net.minecraft.world.inventory.ChestMenu(types[rows - 1], id, inv, cube.storage(), rows) {
                            @Override public boolean stillValid(Player who) {
                                return !cube.isRemoved() && who.distanceToSqr(Vec3.atCenterOf(pos)) < 64;
                            }
                        }, cube.item.getHoverName()));
            }
            return net.minecraft.world.InteractionResult.SUCCESS;
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
            if (!state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof CubeEntity cube)
                net.minecraft.world.Containers.dropContents(level, pos, cube.storage());
            super.onRemove(state, level, pos, next, moved);
        }

        @Override
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            if (level.getBlockEntity(pos) instanceof CubeEntity cube) {
                cube.item = stack.copyWithCount(1);
                cube.setChanged();
                level.sendBlockUpdated(pos, state, state, 3);
            }
        }

        @Override
        protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
            return params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof CubeEntity cube
                    ? List.of(cube.item.copy()) : List.of();
        }
    }

    static class CubeEntity extends BlockEntity {
        ItemStack item = ItemStack.EMPTY;

        private net.minecraft.world.SimpleContainer storage;
        private final net.minecraft.core.NonNullList<ItemStack> loaded =
                net.minecraft.core.NonNullList.withSize(54, ItemStack.EMPTY);

        CubeEntity(BlockPos pos, BlockState state) { super(CUBE_ENTITY, pos, state); }

        int rows() {
            return item.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("rows");
        }

        net.minecraft.world.SimpleContainer storage() {
            if (storage == null) {
                storage = new net.minecraft.world.SimpleContainer(rows() * 9);
                for (int i = 0; i < storage.getContainerSize(); i++) storage.setItem(i, loaded.get(i));
                storage.addListener(c -> setChanged());
            }
            return storage;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            if (!item.isEmpty()) tag.put("item", item.save(registries));
            var all = storage == null ? loaded : storage.getItems();
            net.minecraft.world.ContainerHelper.saveAllItems(tag, all, registries);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            item = ItemStack.parseOptional(registries, tag.getCompound("item"));
            net.minecraft.world.ContainerHelper.loadAllItems(tag, loaded, registries);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
