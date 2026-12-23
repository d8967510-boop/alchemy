package alchemy;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Управляемый полёт с топливом и бросок с возвратом. */
final class Extras {
    private static final int TANK = 600;
    private static final Set<UUID> FLYING = new HashSet<>();
    private static final Map<UUID, String> TRIGGER = new HashMap<>();
    private static final Map<UUID, Integer> FUEL = new HashMap<>();
    private static final List<Thrown> THROWN = new ArrayList<>();

    private static final class Thrown {
        ItemEntity item;
        ServerPlayer owner;
        String onHit;
        int power;
        int age;
        boolean back;
    }

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            THROWN.removeIf(Extras::step);
            if (server.getTickCount() % 5 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) fuel(player);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stop(handler.player));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            server.getPlayerList().getPlayers().forEach(Extras::stop);
            THROWN.forEach(t -> t.item.discard());
            THROWN.clear();
            FUEL.clear();
        });
    }

    static void toggleFlight(ServerPlayer player, String trigger) {
        if (player.isCreative() || player.isSpectator()) return;
        if (FLYING.contains(player.getUUID())) {
            stop(player);
        } else if (FUEL.getOrDefault(player.getUUID(), TANK) >= 40) {
            FLYING.add(player.getUUID());
            TRIGGER.put(player.getUUID(), trigger);
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
    }

    private static void stop(ServerPlayer player) {
        if (!FLYING.remove(player.getUUID())) return;
        if (!player.isCreative() && !player.isSpectator()) {
            player.getAbilities().mayfly = false;
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0));
        }
    }

    private static void fuel(ServerPlayer player) {
        UUID id = player.getUUID();
        int fuel = FUEL.getOrDefault(id, TANK);
        if (FLYING.contains(id)) {
            boolean worn = false;
            for (ItemStack stack : player.getArmorSlots()) worn |= !Mechanics.list(stack, TRIGGER.get(id)).isEmpty();
            for (ItemStack stack : player.getHandSlots()) worn |= !Mechanics.list(stack, TRIGGER.get(id)).isEmpty();
            fuel -= 5;
            if (fuel <= 0 || !worn) stop(player);
        } else if (fuel < TANK) {
            fuel = Math.min(TANK, fuel + 3);
        } else return;
        FUEL.put(id, fuel);
        int bars = Math.max(0, fuel) * 20 / TANK;
        player.displayClientMessage(Component.literal("Топливо " + "█".repeat(bars) + "░".repeat(20 - bars)), true);
    }

    static void throwItem(ServerPlayer player, String onHit, int power) {
        if (THROWN.stream().anyMatch(t -> t.owner == player)) return;
        ItemStack held = player.getMainHandItem();
        // летит только картинка без способностей, чтобы предмет нельзя было размножить
        ItemStack picture = new ItemStack(held.getItem());
        CompoundTag tag = new CompoundTag();
        tag.putString("icon", held.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("icon"));
        picture.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Thrown t = new Thrown();
        t.owner = player;
        t.onHit = onHit;
        t.power = power;
        t.item = new ItemEntity(player.level(), player.getX(), player.getEyeY() - 0.3, player.getZ(), picture);
        t.item.setNeverPickUp();
        t.item.setNoGravity(true);
        t.item.setDeltaMovement(player.getLookAngle().scale(1.2));
        player.level().addFreshEntity(t.item);
        THROWN.add(t);
    }

    private static boolean step(Thrown t) {
        t.age++;
        if (t.item.isRemoved() || t.owner.isRemoved() || t.owner.level() != t.item.level() || t.age > 100) {
            t.item.discard();
            return true;
        }
        ServerLevel world = (ServerLevel) t.item.level();
        if (t.back) {
            Vec3 way = t.owner.getEyePosition().subtract(t.item.position());
            if (way.length() < 1.5) {
                t.item.discard();
                return true;
            }
            t.item.setDeltaMovement(way.normalize().scale(1.3));
            t.item.hasImpulse = true;
            return false;
        }
        var hits = world.getEntitiesOfClass(LivingEntity.class, t.item.getBoundingBox().inflate(0.8),
                e -> e != t.owner);
        if (!hits.isEmpty() || t.item.horizontalCollision || t.item.verticalCollision || t.age > 16) {
            for (LivingEntity e : hits) e.hurt(world.damageSources().playerAttack(t.owner), 2 + t.power);
            Vec3 at = t.item.position();
            if (t.onHit.equals("lightning")) {
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(world);
                if (bolt != null) {
                    bolt.moveTo(at);
                    world.addFreshEntity(bolt);
                }
            } else if (t.onHit.equals("explode")) {
                world.explode(t.owner, at.x, at.y, at.z, 2f, Level.ExplosionInteraction.NONE);
            } else if (t.onHit.equals("ignite")) {
                hits.forEach(e -> e.igniteForSeconds(t.power));
            }
            t.back = true;
        }
        return false;
    }
}
