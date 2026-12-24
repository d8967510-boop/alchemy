package alchemy;

import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.ints.IntList;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Добыча, фермерство, мир, защита, эффекты и ловушки. */
final class World {
    static final Set<String> NAMES = Set.of("ore_sight", "item_magnet", "grow", "plant", "harvest", "breed",
            "weather_clear", "weather_rain", "day", "night", "light", "bridge", "wall", "water", "dome",
            "particles", "sound", "firework", "message", "mine", "homing", "slow_zone", "guards");

    static final String PROMPT = """
            Ещё action (when use, hit, tick или key_X): ore_sight (подсветка руды), item_magnet, grow, plant,
            harvest, breed, weather_clear, weather_rain, day, night, light, bridge, wall, water, dome, particles,
            sound, firework, message (поле "text"), mine (мина), homing (самонаводящийся снаряд),
            slow_zone, guards (временные защитники).
            Пассивные, только с "when":"passive": vein (жила целиком), chop (дерево целиком), autosmelt
            (эти три для pickaxe или weapon), thorns (отражение урона), dodge (уклонение), totem (спасение
            от смерти) для предмета в руке или брони.
            """;

    private record Task(int end, BooleanSupplier step, Runnable cleanup) { }

    private static final List<Task> TASKS = new ArrayList<>();
    private static final Map<UUID, Long> TOTEM = new HashMap<>();
    private static boolean chaining;

    private static void later(ServerLevel world, int ticks, BooleanSupplier step, Runnable cleanup) {
        TASKS.add(new Task(world.getServer().getTickCount() + ticks, step, cleanup));
    }

    private static JsonObject passive(Player player, String action) {
        for (ItemStack stack : player.getAllSlots())
            for (JsonObject m : Mechanics.list(stack, "passive"))
                if (m.has("action") && m.get("action").getAsString().equals(action)) return m;
        return null;
    }

    private static boolean tool(Player player, String action) {
        return Mechanics.list(player.getMainHandItem(), "passive").stream()
                .anyMatch(m -> m.has("action") && m.get("action").getAsString().equals(action));
    }

    private static int power(JsonObject m) {
        return m.has("power") ? Math.max(1, Math.min(10, m.get("power").getAsInt())) : 3;
    }

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Task task : List.copyOf(TASKS)) {
                if (server.getTickCount() >= task.end() || task.step().getAsBoolean()) {
                    task.cleanup().run();
                    TASKS.remove(task);
                }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            TASKS.forEach(t -> t.cleanup().run());
            TASKS.clear();
            TOTEM.clear();
        });

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, entity) -> {
            if (!(world instanceof ServerLevel level) || player.isCreative() || entity != null
                    || !tool(player, "autosmelt") || !player.hasCorrectToolForDrops(state)) return true;
            var drops = Block.getDrops(state, level, pos, null, player, player.getMainHandItem());
            level.destroyBlock(pos, false);
            for (ItemStack drop : drops) {
                var recipe = level.getRecipeManager()
                        .getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(drop), level);
                ItemStack out = recipe.map(r -> r.value().getResultItem(level.registryAccess()).copyWithCount(drop.getCount()))
                        .orElse(drop);
                Block.popResource(level, pos, out);
            }
            return false;
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (chaining || player.isShiftKeyDown() || !(player instanceof ServerPlayer miner)) return;
            boolean ore = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().endsWith("_ore");
            if (!(ore && tool(player, "vein")) && !(state.is(BlockTags.LOGS) && tool(player, "chop"))) return;
            chaining = true;
            try {
                Deque<BlockPos> queue = new ArrayDeque<>(List.of(pos));
                int broken = 0;
                while (!queue.isEmpty() && broken < 48) {
                    BlockPos from = queue.poll();
                    for (BlockPos p : BlockPos.betweenClosed(from.offset(-1, -1, -1), from.offset(1, 1, 1))) {
                        if (broken >= 48 || !world.getBlockState(p).is(state.getBlock())) continue;
                        BlockPos next = p.immutable();
                        if (miner.gameMode.destroyBlock(next)) {
                            broken++;
                            queue.add(next);
                        }
                    }
                }
            } finally {
                chaining = false;
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            if (!(victim instanceof ServerPlayer player)) return true;
            JsonObject dodge = passive(player, "dodge");
            if (dodge != null && source.getEntity() != null
                    && player.getRandom().nextInt(100) < power(dodge) * 5) return false;
            JsonObject thorns = passive(player, "thorns");
            if (thorns != null && source.getEntity() instanceof Mob attacker)
                attacker.hurt(player.damageSources().magic(), power(thorns) / 2f);
            return true;
        });

        ServerLivingEntityEvents.ALLOW_DEATH.register((victim, source, amount) -> {
            if (!(victim instanceof ServerPlayer player) || passive(player, "totem") == null) return true;
            long now = player.level().getGameTime();
            if (TOTEM.getOrDefault(player.getUUID(), 0L) > now) return true;
            TOTEM.put(player.getUUID(), now + 6000);
            player.setHealth(8);
            player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 1));
            player.sendSystemMessage(Component.literal("Амулет спас вас. Перезарядка 5 минут."));
            return false;
        });
    }

    /** Временный блок: ставится только в пустое место и сам исчезает. */
    private static void place(ServerLevel world, Player player, BlockPos pos, BlockState state, int ticks) {
        if (!world.getBlockState(pos).isAir() || (player != null && !world.mayInteract(player, pos))) return;
        BlockPos at = pos.immutable();
        world.setBlockAndUpdate(at, state);
        later(world, ticks, () -> false, () -> {
            if (world.getBlockState(at).is(state.getBlock())) world.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        });
    }

    static void apply(JsonObject m, String action, ServerLevel world, Vec3 origin, Player player,
                      Vec3 point, int radius, int power) {
        BlockPos here = BlockPos.containing(origin);
        int r = Math.min(radius, 6);
        var around = BlockPos.betweenClosed(here.offset(-r, -r, -r), here.offset(r, r, r));
        AABB area = new AABB(origin, origin).inflate(radius);
        switch (action) {
            case "ore_sight" -> {
                int found = 0;
                for (BlockPos p : around) {
                    if (found >= 20 || !BuiltInRegistries.BLOCK.getKey(world.getBlockState(p).getBlock())
                            .getPath().endsWith("_ore")) continue;
                    Slime marker = EntityType.SLIME.create(world);
                    if (marker == null) return;
                    marker.setSize(1, true);
                    marker.moveTo(p.getX() + 0.5, p.getY() + 0.25, p.getZ() + 0.5);
                    marker.setNoAi(true);
                    marker.setNoGravity(true);
                    marker.setInvulnerable(true);
                    marker.setInvisible(true);
                    marker.setSilent(true);
                    marker.setGlowingTag(true);
                    world.addFreshEntity(marker);
                    later(world, 160, () -> false, marker::discard);
                    found++;
                }
            }
            case "item_magnet" -> {
                for (ItemEntity item : world.getEntitiesOfClass(ItemEntity.class, area))
                    item.teleportTo(origin.x, origin.y, origin.z);
            }
            case "grow", "harvest" -> {
                for (BlockPos p : around) {
                    BlockState state = world.getBlockState(p);
                    if (!(state.getBlock() instanceof CropBlock crop)) continue;
                    if (action.equals("grow") && !crop.isMaxAge(state))
                        crop.performBonemeal(world, world.random, p.immutable(), state);
                    else if (action.equals("harvest") && crop.isMaxAge(state)) {
                        Block.dropResources(state, world, p);
                        world.setBlockAndUpdate(p, crop.getStateForAge(0));
                    }
                }
            }
            case "plant" -> {
                if (player == null) return;
                for (BlockPos p : around) {
                    if (!world.getBlockState(p).is(Blocks.FARMLAND) || !world.getBlockState(p.above()).isAir()) continue;
                    int slot = player.getInventory().findSlotMatchingItem(new ItemStack(Items.WHEAT_SEEDS));
                    if (slot < 0) return;
                    player.getInventory().removeItem(slot, 1);
                    world.setBlockAndUpdate(p.above(), Blocks.WHEAT.defaultBlockState());
                }
            }
            case "breed" -> world.getEntitiesOfClass(Animal.class, area, a -> a.getAge() == 0 && a.canFallInLove())
                    .stream().limit(6).forEach(a -> a.setInLove(player));
            case "weather_clear" -> world.setWeatherParameters(6000, 0, false, false);
            case "weather_rain" -> world.setWeatherParameters(0, 6000, true, false);
            case "day" -> world.setDayTime(1000);
            case "night" -> world.setDayTime(13000);
            case "light" -> place(world, player, here.above(2), Blocks.LIGHT.defaultBlockState(), 600);
            case "water" -> place(world, player, BlockPos.containing(point).above(),
                    Blocks.WATER.defaultBlockState(), 100);
            case "bridge" -> {
                for (BlockPos p : BlockPos.betweenClosed(here.offset(-1, -1, -1), here.offset(1, -1, 1)))
                    place(world, player, p, Blocks.GLASS.defaultBlockState(), 200);
            }
            case "wall" -> {
                if (player == null) return;
                var facing = player.getDirection();
                BlockPos center = here.relative(facing, 3);
                for (int side = -2; side <= 2; side++)
                    for (int up = 0; up < 3; up++)
                        place(world, player, center.relative(facing.getClockWise(), side).above(up),
                                Blocks.GLASS.defaultBlockState(), 200);
            }
            case "dome" -> {
                for (BlockPos p : BlockPos.betweenClosed(here.offset(-4, 0, -4), here.offset(4, 4, 4))) {
                    double d = Math.sqrt(p.distSqr(here));
                    if (d > 3.5 && d <= 4.5) place(world, player, p, Blocks.GLASS.defaultBlockState(), 200);
                }
            }
            case "particles" -> world.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                    point.x, point.y + 1, point.z, 40, 1, 1, 1, 0.1);
            case "sound" -> world.playSound(null, here, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 1f);
            case "firework" -> {
                ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);
                rocket.set(DataComponents.FIREWORKS, new Fireworks(1, List.of(new FireworkExplosion(
                        FireworkExplosion.Shape.LARGE_BALL, IntList.of(world.random.nextInt(0xFFFFFF)),
                        IntList.of(), true, true))));
                world.addFreshEntity(new FireworkRocketEntity(world, origin.x, origin.y + 2, origin.z, rocket));
            }
            case "message" -> {
                if (player != null && m.has("text")) {
                    String text = m.get("text").getAsString();
                    player.sendSystemMessage(Component.literal(text.substring(0, Math.min(100, text.length()))));
                }
            }
            case "mine" -> later(world, 1200, () -> {
                if (world.random.nextInt(10) == 0)
                    world.sendParticles(ParticleTypes.SMOKE, origin.x, origin.y + 0.1, origin.z, 2, 0, 0, 0, 0);
                if (world.getEntitiesOfClass(Monster.class, new AABB(origin, origin).inflate(1.5)).isEmpty())
                    return false;
                world.explode(player, origin.x, origin.y, origin.z, 2f + power / 5f, Level.ExplosionInteraction.NONE);
                return true;
            }, () -> { });
            case "slow_zone" -> later(world, 200, () -> {
                for (Monster mob : world.getEntitiesOfClass(Monster.class, new AABB(point, point).inflate(r)))
                    mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 2));
                return false;
            }, () -> { });
            case "homing" -> {
                Vec3[] at = {origin.add(0, 1.4, 0)};
                later(world, 60, () -> {
                    var target = world.getEntitiesOfClass(Monster.class, new AABB(at[0], at[0]).inflate(16))
                            .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(at[0])));
                    if (target.isEmpty()) return true;
                    Vec3 way = target.get().getEyePosition().subtract(at[0]);
                    world.sendParticles(ParticleTypes.FLAME, at[0].x, at[0].y, at[0].z, 3, 0, 0, 0, 0);
                    if (way.length() > 1) {
                        at[0] = at[0].add(way.normalize().scale(0.8));
                        return false;
                    }
                    target.get().hurt(world.damageSources().magic(), 2 + power);
                    return true;
                }, () -> { });
            }
            case "guards" -> {
                for (int i = 0; i < 2; i++) {
                    Mob guard = EntityType.IRON_GOLEM.create(world);
                    if (guard == null) return;
                    guard.moveTo(origin.x + i * 2 - 1, origin.y, origin.z + 1);
                    world.addFreshEntity(guard);
                    later(world, 600, () -> false, guard::discard);
                }
            }
            default -> { }
        }
    }
}
