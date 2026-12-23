package alchemy;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Holder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Кирпичики движения. */
final class Movement {
    static final Set<String> NAMES = Set.of("dash", "backdash", "leap", "high_jump", "hover", "glide", "boost",
            "jetpack", "levitate", "slow_fall", "slam", "stop", "teleport_look", "blink", "teleport_up",
            "teleport_spawn", "random_teleport", "mark", "recall", "swap", "bring", "behind", "sprint",
            "jump_power", "swim_speed", "slow", "freeze", "orbit", "bounce", "wall_jump", "scatter");

    /** Эти действия всегда двигают самого игрока. */
    static final Set<String> OWN = Set.of("teleport_look", "blink", "teleport_up", "teleport_spawn",
            "random_teleport", "mark", "recall");

    private static final Map<UUID, Map.Entry<Level, Vec3>> MARKS = new HashMap<>();

    static void apply(String action, ServerLevel world, Vec3 origin, Player player,
                      List<LivingEntity> targets, int power) {
        if (OWN.contains(action)) {
            if (player != null) move(action, world, origin, player, player, power);
        } else {
            for (LivingEntity e : targets) move(action, world, origin, player, e, power);
        }
    }

    private static void teleport(ServerLevel world, LivingEntity e, Vec3 to) {
        // не телепортируем внутрь блоков и за границу мира
        if (!world.getWorldBorder().isWithinBounds(to.x, to.z) || to.y < world.getMinBuildHeight()
                || !world.noCollision(e, e.getBoundingBox().move(to.subtract(e.position())))) return;
        e.teleportTo(to.x, to.y, to.z);
        e.resetFallDistance();
    }

    private static void effect(LivingEntity e, Holder<MobEffect> effect, int ticks, int level) {
        e.addEffect(new MobEffectInstance(effect, ticks, level));
    }

    private static void move(String action, ServerLevel world, Vec3 origin, Player player,
                             LivingEntity e, int power) {
        Vec3 look = e.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z).normalize();
        Vec3 speed = e.getDeltaMovement();
        double force = 0.2 + power * 0.15;
        int time = 40 + power * 20;
        switch (action) {
            case "dash" -> e.setDeltaMovement(flat.scale(force).add(0, 0.2, 0));
            case "backdash" -> e.setDeltaMovement(flat.scale(-force).add(0, 0.2, 0));
            case "leap" -> {
                e.setDeltaMovement(flat.scale(force).add(0, 0.7, 0));
                effect(e, MobEffects.SLOW_FALLING, 60, 0);
            }
            case "high_jump" -> {
                e.setDeltaMovement(speed.x, 0.5 + power * 0.12, speed.z);
                effect(e, MobEffects.SLOW_FALLING, time, 0);
            }
            case "hover" -> {
                e.setDeltaMovement(speed.x, 0.05, speed.z);
                effect(e, MobEffects.SLOW_FALLING, time, 0);
            }
            case "glide" -> {
                e.setDeltaMovement(flat.scale(force * 0.6).add(0, -0.05, 0));
                effect(e, MobEffects.SLOW_FALLING, time, 0);
            }
            case "boost" -> e.setDeltaMovement(look.scale(force));
            case "jetpack" -> effect(e, MobEffects.SLOW_FALLING, time, 0);
            case "levitate" -> effect(e, MobEffects.LEVITATION, time, power > 5 ? 1 : 0);
            case "slow_fall" -> effect(e, MobEffects.SLOW_FALLING, time, 0);
            case "slam" -> {
                e.setDeltaMovement(0, -force, 0);
                e.resetFallDistance();
            }
            case "stop" -> {
                e.setDeltaMovement(Vec3.ZERO);
                e.resetFallDistance();
            }
            case "teleport_look" -> teleport(world, e, player.pick(8 + power * 4, 0, false)
                    .getLocation().subtract(look.scale(0.8)));
            case "blink" -> teleport(world, e, e.position().add(flat.scale(3 + power)));
            case "teleport_up" -> {
                if (!world.dimensionType().hasCeiling())
                    teleport(world, e, new Vec3(e.getX(), world.getHeight(Heightmap.Types.MOTION_BLOCKING,
                            e.getBlockX(), e.getBlockZ()), e.getZ()));
            }
            case "teleport_spawn" -> {
                if (world.dimension() == Level.OVERWORLD)
                    teleport(world, e, Vec3.atBottomCenterOf(world.getSharedSpawnPos().above()));
            }
            case "random_teleport" -> e.randomTeleport(e.getX() + (Math.random() - 0.5) * power * 6, e.getY(),
                    e.getZ() + (Math.random() - 0.5) * power * 6, true);
            case "mark" -> MARKS.put(e.getUUID(), Map.entry(world, e.position()));
            case "recall" -> {
                var mark = MARKS.get(e.getUUID());
                if (mark != null && mark.getKey() == world) teleport(world, e, mark.getValue());
            }
            case "swap" -> {
                if (player == null || e == player) return;
                Vec3 mine = player.position();
                Vec3 theirs = e.position();
                teleport(world, player, theirs.add(0, 0.1, 0));
                teleport(world, e, mine);
            }
            case "bring" -> {
                if (player != null && e != player)
                    teleport(world, e, player.position().add(player.getLookAngle().multiply(2, 0, 2)));
            }
            case "behind" -> {
                if (player != null && e != player) teleport(world, player, e.position().subtract(flat.scale(1.5)));
            }
            case "sprint" -> effect(e, MobEffects.MOVEMENT_SPEED, time, power > 5 ? 2 : 1);
            case "jump_power" -> effect(e, MobEffects.JUMP, time, power > 5 ? 2 : 1);
            case "swim_speed" -> effect(e, MobEffects.DOLPHINS_GRACE, time, 0);
            case "slow" -> effect(e, MobEffects.MOVEMENT_SLOWDOWN, time, 1);
            case "freeze" -> {
                e.setDeltaMovement(Vec3.ZERO);
                effect(e, MobEffects.MOVEMENT_SLOWDOWN, time, 6);
            }
            case "orbit" -> {
                Vec3 out = e.position().subtract(origin).normalize();
                e.setDeltaMovement(-out.z * force, 0.1, out.x * force);
            }
            case "bounce" -> {
                e.setDeltaMovement(speed.x, force, speed.z);
                e.resetFallDistance();
            }
            case "wall_jump" -> {
                if (e.horizontalCollision) {
                    e.setDeltaMovement(flat.scale(-0.4).add(0, 0.7, 0));
                    e.resetFallDistance();
                }
            }
            case "scatter" -> e.setDeltaMovement((Math.random() - 0.5) * force * 2, 0.4,
                    (Math.random() - 0.5) * force * 2);
            default -> { }
        }
        if (!Set.of("levitate", "slow_fall", "sprint", "jump_power", "swim_speed", "slow", "jetpack",
                "mark", "recall", "teleport_look", "blink", "teleport_up", "teleport_spawn",
                "random_teleport", "swap", "bring", "behind").contains(action)) e.hurtMarked = true;
    }
}
