package dev.owlking;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.*;

/** Server side of the heart: health, flight, the block wipe and the black hole. */
public final class Heart {
    private static final UUID HEALTH = UUID.fromString("7d0c6a51-5c1f-4c8e-9a0e-2b6f1a9d4e11");
    private static final int HOLE_TIME = 600;
    private static final Random RANDOM = new Random();
    private static final List<Hole> HOLES = new ArrayList<>();
    private static final List<Wipe> WIPES = new ArrayList<>();

    private static class Hole {
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d center;
        int age;
    }

    private static class Wipe {
        ServerPlayerEntity owner;
        ServerWorld world;
        BlockPos base;
        int y = 30;
    }

    static boolean isHole(ServerPlayerEntity player) {
        return HOLES.stream().anyMatch(h -> h.owner == player);
    }

    static void tickPlayer(ServerPlayerEntity player, Powers.State state) {
        boolean skull = player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isOf(OwlKing.SKULL);
        boolean heart = OwlKing.hasHeart(player);

        // 20 hearts with the skull, 30 with the heart too.
        double bonus = heart ? 40 : skull ? 20 : 0;
        EntityAttributeInstance health = player.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH);
        if (health != null) {
            EntityAttributeModifier old = health.getModifier(HEALTH);
            if ((old == null ? 0 : old.getValue()) != bonus) {
                health.removeModifier(HEALTH);
                if (bonus > 0) {
                    health.addTemporaryModifier(new EntityAttributeModifier(HEALTH, "owl health", bonus,
                        EntityAttributeModifier.Operation.ADDITION));
                    player.setHealth(player.getMaxHealth());
                } else if (player.getHealth() > player.getMaxHealth()) {
                    player.setHealth(player.getMaxHealth());
                }
            }
        }
        if (skull && player.age % 20 == 0) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 60, 0, false, false, true));
        }

        boolean free = player.isCreative() || player.isSpectator();
        if (heart && !player.getAbilities().allowFlying) {
            player.getAbilities().allowFlying = true;
            state.flightGiven = true;
            player.sendAbilitiesUpdate();
        } else if (!heart && state.flightGiven) {
            state.flightGiven = false;
            if (!free) {
                player.getAbilities().allowFlying = false;
                player.getAbilities().flying = false;
                player.sendAbilitiesUpdate();
            }
        }

        if (heart && player.getAbilities().flying && !state.wasFlying) { // grand take-off
            ServerWorld world = (ServerWorld) player.world;
            world.spawnParticles(net.minecraft.particle.ParticleTypes.EXPLOSION, player.getX(), player.getY(), player.getZ(), 8, 1.5, 0.2, 1.5, 0);
            world.spawnParticles(net.minecraft.particle.ParticleTypes.CLOUD, player.getX(), player.getY(), player.getZ(), 120, 0.4, 0.1, 0.4, 0.4);
            Powers.blood(world, player.getPos());
            Powers.sound(player, SoundEvents.ENTITY_ENDER_DRAGON_FLAP, 0.6f);
            player.setVelocity(player.getVelocity().add(0, 0.9, 0));
            player.velocityModified = true;
            Powers.impact(player, 4);
        }
        state.wasFlying = player.getAbilities().flying;

        if (heart && !state.hadHeart) { // transformation cutscene
            PacketByteBuf buf = Powers.packet(8);
            buf.writeInt(player.getId());
            buf.writeInt(70);
            Powers.send((ServerWorld) player.world, player.getPos(), buf);
            Powers.sound(player, SoundEvents.ENTITY_WITHER_SPAWN, 1.3f);
        }
        state.hadHeart = heart;
    }

    /** With the heart, the grid skill removes 90% of the blocks within 30. */
    static void wipe(ServerPlayerEntity player) {
        if (!player.getAbilities().allowModifyWorld) return;
        Wipe w = new Wipe();
        w.owner = player;
        w.world = (ServerWorld) player.world;
        w.base = player.getBlockPos();
        WIPES.add(w);
    }

    static void openHole(ServerPlayerEntity player) {
        Hole h = new Hole();
        h.owner = player;
        h.world = (ServerWorld) player.world;
        h.center = player.getPos().add(0, 8, 0);
        HOLES.add(h);
        player.getAbilities().flying = true;
        player.sendAbilitiesUpdate();
        player.requestTeleport(h.center.x, h.center.y, h.center.z);
        PacketByteBuf buf = Powers.packet(10);
        Powers.write(buf, h.center);
        buf.writeInt(HOLE_TIME);
        buf.writeInt(player.getId());
        Powers.send(h.world, h.center, buf);
        Powers.sound(player, SoundEvents.ENTITY_WITHER_DEATH, 0.5f);
    }

    static void tick() {
        WIPES.removeIf(Heart::runWipe);
        HOLES.removeIf(Heart::runHole);
    }

    static void stop() {
        HOLES.forEach(h -> h.owner.setInvisible(false));
        HOLES.clear();
        WIPES.clear();
    }

    private static boolean runWipe(Wipe w) {
        for (int layer = 0; layer < 6 && w.y >= -30; layer++, w.y--) {
            for (int x = -30; x <= 30; x++) {
                for (int z = -30; z <= 30; z++) {
                    if (x * x + w.y * w.y + z * z > 900) continue;
                    if (Math.abs(x) <= 1 && Math.abs(z) <= 1 && w.y < 0 && w.y >= -5) continue; // footing stays
                    if (RANDOM.nextInt(10) == 0) continue;
                    erase(w.owner, w.world, w.base.add(x, w.y, z));
                }
            }
        }
        return w.y < -30;
    }

    private static void erase(ServerPlayerEntity owner, ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.isAir() || state.getHardness(world, pos) < 0 || state.hasBlockEntity()
                || !world.canPlayerModifyAt(owner, pos)) return;
        world.setBlockState(pos, Blocks.AIR.getDefaultState(), 18);
    }

    private static boolean runHole(Hole h) {
        h.age++;
        ServerPlayerEntity owner = h.owner;
        if (!owner.isAlive() || owner.world != h.world) {
            owner.setInvisible(false);
            return true;
        }
        double core = 2 + 8.0 * h.age / HOLE_TIME;
        owner.setInvisible(true);
        owner.timeUntilRegen = 20; // untouchable while being the hole
        owner.fallDistance = 0;
        owner.setHealth(owner.getMaxHealth());
        if (owner.getPos().squaredDistanceTo(h.center) > 4) owner.requestTeleport(h.center.x, h.center.y, h.center.z);

        for (Entity e : h.world.getOtherEntities(owner, new Box(h.center, h.center).expand(60), e -> !e.isSpectator())) {
            if (!(e instanceof LivingEntity) && !(e instanceof ItemEntity)) continue;
            Vec3d to = h.center.subtract(e.getPos());
            if (to.length() < core) {
                if (e instanceof ItemEntity) e.discard();
                else e.damage(DamageSource.player(owner), 1_000_000f);
                continue;
            }
            e.setVelocity(e.getVelocity().multiply(0.8).add(to.normalize().multiply(0.15 + 0.35 * h.age / HOLE_TIME)));
            e.velocityModified = true;
        }
        if (owner.getAbilities().allowModifyWorld) { // the ground is torn away
            double reach = 6 + 24.0 * h.age / HOLE_TIME;
            for (int i = 0; i < 250; i++) {
                BlockPos pos = new BlockPos(h.center.x + (RANDOM.nextDouble() * 2 - 1) * reach,
                    h.center.y - 8 + (RANDOM.nextDouble() * 2 - 0.8) * reach * 0.6,
                    h.center.z + (RANDOM.nextDouble() * 2 - 1) * reach);
                erase(owner, h.world, pos);
            }
        }
        if (h.age < HOLE_TIME) return false;

        // The final shock wave.
        owner.setInvisible(false);
        owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 200, 0, false, false));
        for (Entity e : h.world.getOtherEntities(owner, new Box(h.center, h.center).expand(400),
                e -> e instanceof LivingEntity && e.isAlive())) {
            Vec3d away = e.getPos().subtract(h.center);
            if (away.length() > 400) continue;
            if (away.length() < 100) Powers.hurt(owner, e, 2000);
            e.addVelocity(away.normalize().x * 2, 0.8, away.normalize().z * 2);
            e.velocityModified = true;
        }
        PacketByteBuf buf = Powers.packet(11);
        Powers.write(buf, h.center);
        for (ServerPlayerEntity p : h.world.getPlayers()) {
            if (p.squaredDistanceTo(h.center) <= 160000) {
                ServerPlayNetworking.send(p, OwlKing.FX, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.copy(buf));
            }
        }
        Powers.sound(owner, SoundEvents.ENTITY_GENERIC_EXPLODE, 0.4f);
        return true;
    }
}
