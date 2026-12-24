package alchemy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Выполняет только перечисленные здесь действия и сам ограничивает числа. Код от ИИ не запускается. */
final class Mechanics {
    static final String PROMPT = """
            Поле "mechanics": массив до 3 объектов
            {"when":"use|hit|tick|redstone","target":"self|around|look|monster",
             "action":"pull|push|launch|ignite|damage|lightning|explode|arrow|effect|heal|break|summon",
             "effect":"speed|jump_boost|night_vision|fire_resistance|regeneration|strength|slow_falling|slowness|poison|glowing|levitation",
             "entity":"wolf|cat|iron_golem|bee|chicken","radius":1-8,"power":1-10,"cooldown":секунды}.
            use: правая кнопка (type item, weapon, pickaxe). hit: удар (те же типы).
            tick: пока в руке или надето. redstone: только type block или chest.
            self: игрок; around: мобы вокруг; look: куда смотрит игрок; monster: ближайший монстр.
            action throw: бросить предмет и вернуть (when use или key_X), "on_hit":"lightning|explode|ignite|damage".
            Для молота Тора: {"when":"use","action":"throw","on_hit":"lightning"}.
            Управляемый полёт (джетпак, крылья): {"when":"key_X","action":"jetpack","mode":"toggle"}.
            Топливо и полоска на экране есть у полёта всегда, перезарядка тоже: это не нужно делать механикой.
            Если игрок просит поведение, поле mechanics обязательно, одного урона мало.
            Ещё боевые action: fireball (огненный шар), shield (щит), chain_lightning (по монстрам рядом),
            drain (вампиризм, when hit). Заморозка это freeze.
            Ещё action движения: dash, backdash, leap, high_jump, hover, glide, boost (рывок по взгляду),
            jetpack, levitate, slow_fall, slam (вниз), stop, teleport_look, blink, teleport_up,
            teleport_spawn, random_teleport, mark (запомнить место), recall (вернуться), swap, bring,
            behind, sprint, jump_power, swim_speed, slow, freeze, orbit, bounce, wall_jump, scatter.
            Для self-движения target=self. swap, bring, behind требуют target=look или monster.
            Турель это redstone+monster+arrow или tick+monster+arrow. Комбинируй свободно, но по материалам.
            """;

    private static final Set<String> EFFECTS = Set.of("speed", "jump_boost", "night_vision", "fire_resistance",
            "regeneration", "strength", "slow_falling", "slowness", "poison", "glowing", "levitation");
    private static final Set<String> CREATURES = Set.of("wolf", "cat", "iron_golem", "bee", "chicken");

    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    private static int number(JsonObject o, String key, int fallback, int min, int max) {
        int value = o.has(key) ? o.get(key).getAsInt() : fallback;
        return Math.max(min, Math.min(max, value));
    }

    static List<JsonObject> list(ItemStack stack, String when) {
        List<JsonObject> out = new ArrayList<>();
        String json = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("mechanics");
        if (json.isEmpty()) return out;
        for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
            if (out.size() < 3 && e.isJsonObject() && text(e.getAsJsonObject(), "when").equals(when))
                out.add(e.getAsJsonObject());
        }
        return out;
    }

    /** Возвращает перезарядку в тиках или 0, если на это событие механик нет. */
    static int run(ItemStack stack, String when, Level level, Vec3 origin, Player player, LivingEntity hit) {
        if (!(level instanceof ServerLevel world)) return 0;
        int longest = 0;
        for (JsonObject m : list(stack, when)) {
            try {
                String action = text(m, "action");
                boolean strong = Set.of("lightning", "explode", "summon", "guards", "mine", "dome", "wall",
                        "day", "night", "weather_clear", "weather_rain", "firework", "message", "sound").contains(action);
                int ticks = number(m, "cooldown", 2, strong ? 5 : 1, 60) * 20;
                longest = Math.max(longest, ticks);
                // для tick и redstone частоту задаёт сама перезарядка
                if ((when.equals("tick") || when.equals("redstone")) && world.getGameTime() % ticks != 0) continue;
                apply(m, action, world, origin, player, hit);
            } catch (RuntimeException e) {
                System.err.println("Плохая механика: " + e.getMessage());
            }
        }
        return longest;
    }

    static void apply(JsonObject m, String action, ServerLevel world, Vec3 origin,
                              Player player, LivingEntity hit) {
        String target = text(m, "target");
        int radius = number(m, "radius", 4, 1, 8);
        int power = number(m, "power", 3, 1, 10);
        Vec3 point = target.equals("look") && player != null ? player.pick(24, 0, false).getLocation() : origin;
        if (hit != null) point = hit.position();
        AABB area = new AABB(point, point).inflate(target.equals("look") ? 2 : radius);

        List<LivingEntity> targets = new ArrayList<>();
        if (hit != null) targets.add(hit);
        else if (target.equals("self") && player != null) targets.add(player);
        else {
            targets.addAll(world.getEntitiesOfClass(Mob.class, area, mob ->
                    !target.equals("monster") || mob instanceof Monster));
            if (target.equals("monster") && targets.size() > 1) {
                targets.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(origin)));
                targets = new ArrayList<>(targets.subList(0, 1));
            }
        }

        if (action.equals("throw")) {
            if (player instanceof net.minecraft.server.level.ServerPlayer thrower)
                Extras.throwItem(thrower, text(m, "on_hit"), power);
            return;
        }

        if (action.equals("fireball") && player != null) {
            var ball = EntityType.SMALL_FIREBALL.create(world);
            if (ball == null) return;
            Vec3 way = player.getLookAngle();
            ball.setPos(player.getX() + way.x, player.getEyeY() + way.y, player.getZ() + way.z);
            ball.setOwner(player);
            ball.setDeltaMovement(way);
            world.addFreshEntity(ball);
            return;
        }
        if (action.equals("shield") && player != null) {
            player.addEffect(new MobEffectInstance(net.minecraft.world.effect.MobEffects.ABSORPTION,
                    200, Math.min(3, power / 3)));
            return;
        }
        if (action.equals("chain_lightning")) {
            world.getEntitiesOfClass(Monster.class, new AABB(point, point).inflate(radius))
                    .stream().limit(Math.min(5, power)).forEach(e -> bolt(world, e.position()));
            return;
        }
        if (action.equals("drain") && player != null) {
            for (LivingEntity e : targets)
                if (e != player && e.hurt(world.damageSources().magic(), power)) player.heal(power / 2f);
            return;
        }

        if (World.NAMES.contains(action)) {
            World.apply(m, action, world, origin, player, point, radius, power);
            return;
        }

        if (Movement.NAMES.contains(action)) {
            Movement.apply(action, world, origin, player, targets, power);
            return;
        }

        switch (action) {
            case "explode" -> world.explode(player, point.x, point.y, point.z, Math.min(4f, 1 + power / 3f),
                    Level.ExplosionInteraction.NONE);
            case "break" -> {
                if (player == null) return;
                BlockPos center = BlockPos.containing(point.add(player.getLookAngle().scale(0.1)));
                for (BlockPos p : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
                    var state = world.getBlockState(p);
                    if (!state.hasBlockEntity() && state.getDestroySpeed(world, p) >= 0
                            && (state.is(BlockTags.MINEABLE_WITH_PICKAXE) || state.is(BlockTags.MINEABLE_WITH_SHOVEL))
                            && world.mayInteract(player, p))
                        world.destroyBlock(p.immutable(), true, player);
                }
            }
            case "summon" -> {
                String kind = text(m, "entity");
                if (!CREATURES.contains(kind) || world.getEntitiesOfClass(Mob.class,
                        new AABB(origin, origin).inflate(32), e -> e.getTags().contains("alchemy")).size() >= 3) return;
                var entity = BuiltInRegistries.ENTITY_TYPE
                        .get(ResourceLocation.withDefaultNamespace(kind)).create(world);
                if (entity == null) return;
                entity.moveTo(origin.x, origin.y + 1, origin.z);
                entity.addTag("alchemy");
                if (entity instanceof TamableAnimal pet && player != null) pet.tame(player);
                world.addFreshEntity(entity);
            }
            default -> {
                for (LivingEntity e : targets) affect(m, action, world, origin, player, e, power);
                if (action.equals("lightning") && target.equals("look") && targets.isEmpty()) bolt(world, point);
            }
        }
    }

    private static void bolt(ServerLevel world, Vec3 at) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(world);
        if (bolt == null) return;
        bolt.moveTo(at);
        world.addFreshEntity(bolt);
    }

    private static void affect(JsonObject m, String action, ServerLevel world, Vec3 origin,
                               Player player, LivingEntity e, int power) {
        Vec3 away = e.position().subtract(origin).normalize();
        switch (action) {
            case "pull" -> e.setDeltaMovement(away.scale(-0.1 * power));
            case "push" -> e.setDeltaMovement(away.scale(0.2 * power).add(0, 0.3, 0));
            case "launch" -> e.setDeltaMovement(e.getDeltaMovement().add(0, 0.15 * power, 0));
            case "ignite" -> e.igniteForSeconds(power);
            case "damage" -> e.hurt(world.damageSources().magic(), power);
            case "heal" -> e.heal(power);
            case "lightning" -> bolt(world, e.position());
            case "effect" -> {
                String name = text(m, "effect");
                if (EFFECTS.contains(name))
                    BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.withDefaultNamespace(name))
                            .ifPresent(h -> e.addEffect(new MobEffectInstance(h, 100 + power * 20, power > 6 ? 1 : 0)));
            }
            case "arrow" -> {
                var arrow = EntityType.ARROW.create(world);
                if (arrow == null) return;
                Vec3 from = origin.add(0, 1.6, 0);
                Vec3 way = e == player ? player.getLookAngle() : e.getEyePosition().subtract(from);
                Vec3 start = from.add(way.normalize());
                arrow.setPos(start.x, start.y, start.z);
                arrow.setOwner(player);
                arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
                arrow.setBaseDamage(1 + power / 3.0);
                arrow.shoot(way.x, way.y, way.z, 2.5f, 1f);
                world.addFreshEntity(arrow);
            }
            default -> { }
        }
        if (action.equals("pull") || action.equals("push") || action.equals("launch") || action.equals("damage"))
            e.hurtMarked = true;
    }
}
