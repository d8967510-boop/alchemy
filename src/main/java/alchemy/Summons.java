package alchemy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/** Существа и транспорт. */
final class Summons {
    static final String PROMPT = """
            Ещё поле "model": до 24 объёмных коробок [x,y,z,ширина,высота,глубина,"#rrggbb"] в сетке 0..16,
            y вверх, перед модели смотрит в +z. Делай модель для предметов, блоков, транспорта.
            Ещё type: "creature" (питомец) с полем "creature":{"base":"wolf|cat|iron_golem|horse|pig|chicken|slime",
            "health":1-100,"damage":0-15,"scale":0.5-3}. Внешность берётся у base, size задаётся scale.
            type "vehicle" (машина, самолёт) с полем "fly":true для летающего. Для транспорта model обязательна.
            """;

    private static final Set<String> BASES = Set.of("wolf", "cat", "iron_golem", "horse", "pig", "chicken", "slime");
    static EntityType<Ride> RIDE;

    static void register() {
        RIDE = Registry.register(BuiltInRegistries.ENTITY_TYPE, AlchemyMod.id("ride"),
                EntityType.Builder.of(Ride::new, MobCategory.MISC).sized(1.4f, 1f).build("ride"));
        FabricDefaultAttributeRegistry.register(RIDE, Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40).add(Attributes.MOVEMENT_SPEED, 0.35)
                .add(Attributes.STEP_HEIGHT, 1.0));
    }

    /** true, если предмет был существом или транспортом и использован. */
    static boolean use(ItemStack stack, Level level, Player player) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        boolean vehicle = tag.contains("fly");
        if (!vehicle && !tag.contains("creature")) return false;
        if (!(level instanceof ServerLevel world)) return true;
        Vec3 at = player.position().add(player.getLookAngle().multiply(2.5, 0, 2.5));
        Mob mob;
        if (vehicle) {
            mob = RIDE.create(world);
            if (mob == null) return true;
            mob.setItemSlot(EquipmentSlot.MAINHAND, stack.copyWithCount(1));
        } else {
            JsonObject c = JsonParser.parseString(tag.getString("creature")).getAsJsonObject();
            String base = c.has("base") ? c.get("base").getAsString() : "wolf";
            if (!BASES.contains(base)) base = "wolf";
            if (!(BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.withDefaultNamespace(base))
                    .create(world) instanceof Mob created)) return true;
            mob = created;
            set(mob, Attributes.MAX_HEALTH, number(c, "health", 20, 1, 100));
            set(mob, Attributes.ATTACK_DAMAGE, number(c, "damage", 3, 0, 15));
            set(mob, Attributes.SCALE, number(c, "scale", 1, 0.5, 3));
            mob.setHealth(mob.getMaxHealth());
            if (mob instanceof TamableAnimal pet) pet.tame(player);
            mob.setCustomName(stack.getHoverName());
        }
        mob.setPersistenceRequired();
        mob.moveTo(at.x, at.y, at.z, player.getYRot(), 0);
        world.addFreshEntity(mob);
        stack.shrink(1);
        return true;
    }

    private static double number(JsonObject o, String key, double fallback, double min, double max) {
        return Math.max(min, Math.min(max, o.has(key) ? o.get(key).getAsDouble() : fallback));
    }

    private static void set(Mob mob, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a,
                            double value) {
        var instance = mob.getAttribute(a);
        if (instance != null) instance.setBaseValue(value);
    }

    static class Ride extends PathfinderMob {
        Ride(EntityType<? extends Ride> type, Level level) { super(type, level); }

        private boolean flies() {
            return getMainHandItem().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getBoolean("fly");
        }

        @Override
        protected InteractionResult mobInteract(Player player, InteractionHand hand) {
            if (!level().isClientSide) {
                if (player.isShiftKeyDown()) {
                    player.getInventory().placeItemBackInInventory(getMainHandItem().copy());
                    discard();
                } else player.startRiding(this);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }

        @Override
        public LivingEntity getControllingPassenger() {
            return getFirstPassenger() instanceof Player player ? player : null;
        }

        @Override
        protected void tickRidden(Player player, Vec3 input) {
            super.tickRidden(player, input);
            setRot(player.getYRot(), 0);
            yRotO = yBodyRot = yHeadRot = getYRot();
            if (flies()) {
                // самолёт летит туда, куда смотрит пилот; без нажатий зависает
                Vec3 way = player.zza > 0 ? player.getLookAngle().scale(0.7) : getDeltaMovement().scale(0.8);
                setDeltaMovement(way.x, player.zza > 0 ? way.y : 0, way.z);
                resetFallDistance();
            }
        }

        @Override
        protected Vec3 getRiddenInput(Player player, Vec3 input) {
            return flies() ? Vec3.ZERO : new Vec3(0, 0, player.zza);
        }

        @Override
        protected float getRiddenSpeed(Player player) {
            return (float) getAttributeValue(Attributes.MOVEMENT_SPEED);
        }

        @Override
        public boolean causeFallDamage(float distance, float multiplier, net.minecraft.world.damagesource.DamageSource s) {
            return false;
        }
    }
}
