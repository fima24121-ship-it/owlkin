package dev.owlking;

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
    private static final int HOLE_TIME = 200;
    private static final Random RANDOM = new Random();
    private static final List<Hole> HOLES = new ArrayList<>();

    private static class Hole {
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d center, back;
        double ground;
        int age;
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

        if (heart && !state.hadHeart && state.seen) { // transformation cutscene
            PacketByteBuf buf = Powers.packet(8);
            buf.writeInt(player.getId());
            buf.writeInt(70);
            Powers.send((ServerWorld) player.world, player.getPos(), buf, 96);
            Powers.sound(player, SoundEvents.ENTITY_WITHER_SPAWN, 1.3f);
        }
        state.hadHeart = heart;
        state.seen = true;

        if (!player.isAlive()) {
            state.rageUsed = false;
            state.rage = 0;
            state.taken = 0;
            return;
        }
        if (skull) {
            // For every 3 hearts the owl loses, the attacker takes half a slash.
            float lost = state.lastHealth - player.getHealth();
            LivingEntity attacker = player.getAttacker();
            if (lost > 0 && attacker != null && attacker != player && attacker.isAlive()) {
                state.taken += lost;
                while (state.taken >= 6) {
                    state.taken -= 6;
                    Powers.hurt(player, attacker, 2.5f * Powers.power(player));
                }
            }
            if (!state.rageUsed && !free && player.getHealth() <= 2) rage(player, state);
            if (state.rage > 0 && state.rage-- % 20 == 0) { // drains half a heart from everyone around
                for (Entity e : player.world.getOtherEntities(player, player.getBoundingBox().expand(100),
                        e -> e instanceof LivingEntity && e.isAlive() && e.squaredDistanceTo(player) <= 10000)) {
                    e.timeUntilRegen = 0;
                    e.damage(DamageSource.player(player), 1);
                    player.heal(1);
                }
            }
        }
        state.lastHealth = player.getHealth();
    }

    static void rage(ServerPlayerEntity player, Powers.State state) {
        state.rageUsed = true;
        state.rage = 100;
        PacketByteBuf buf = Powers.packet(15);
        buf.writeInt(player.getId());
        buf.writeInt(100);
        Powers.send((ServerWorld) player.world, player.getPos(), buf, 150);
        Powers.sound(player, SoundEvents.ENTITY_ENDER_DRAGON_GROWL, 0.8f);
    }

    static void openHole(ServerPlayerEntity player) {
        Hole h = new Hole();
        h.owner = player;
        h.world = (ServerWorld) player.world;
        h.center = player.getPos().add(0, 12, 0);
        h.ground = player.getY();
        h.back = Vec3d.fromPolar(0, player.getYaw()).multiply(-1);
        HOLES.add(h);
        player.getAbilities().flying = true;
        player.sendAbilitiesUpdate();
        PacketByteBuf buf = Powers.packet(10);
        Powers.write(buf, h.center);
        buf.writeInt(HOLE_TIME);
        buf.writeInt(player.getId());
        Powers.send(h.world, h.center, buf, 256);
        Powers.sound(player, SoundEvents.ENTITY_WITHER_DEATH, 0.5f);
    }

    static void tick() {
        HOLES.removeIf(Heart::runHole);
    }

    static void stop() {
        HOLES.forEach(h -> h.owner.setInvisible(false));
        HOLES.clear();
    }

    /** A jagged scar in the ground, with a red bolt from the hole to its start. */
    private static void scar(Hole h, double x, double z, int length) {
        double angle = RANDOM.nextDouble() * Math.PI * 2;
        List<Vec3d> points = new ArrayList<>();
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int i = 0; i < length; i++) {
            if (i % 5 == 0) angle += (RANDOM.nextDouble() - 0.5) * 2.2;
            x += Math.cos(angle);
            z += Math.sin(angle);
            pos.set(x, h.ground + 8, z);
            if (!h.world.isChunkLoaded(pos)) break;
            for (int k = 0; k < 24 && h.world.getBlockState(pos).getCollisionShape(h.world, pos).isEmpty(); k++) pos.move(0, -1, 0);
            Powers.erase(h.owner, h.world, pos);
            if (i % 5 == 0) points.add(new Vec3d(x, pos.getY() + 1.05, z));
        }
        if (points.size() < 2) return;
        PacketByteBuf buf = Powers.packet(14);
        Powers.write(buf, h.center);
        buf.writeInt(points.size());
        points.forEach(p -> Powers.write(buf, p));
        Powers.send(h.world, h.center, buf, 512);
    }

    private static boolean runHole(Hole h) {
        h.age++;
        ServerPlayerEntity owner = h.owner;
        if (!owner.isAlive() || owner.world != h.world) {
            owner.setInvisible(false);
            return true;
        }
        if (h.age > HOLE_TIME) { // after the great cut: the owl watches, then falls
            if (h.age < HOLE_TIME + 70) return false;
            owner.setInvisible(false);
            owner.damage(DamageSource.OUT_OF_WORLD, 1_000_000f);
            return true;
        }
        double grow = Math.pow(h.age / (double) HOLE_TIME, 2); // tiny at first, then swelling
        double core = 0.3 + 14 * grow;
        owner.setInvisible(true);
        owner.timeUntilRegen = 20;
        owner.fallDistance = 0;
        owner.setHealth(owner.getMaxHealth());
        // The owner watches from a distance that grows with the hole.
        double distance = core * 2.2 + 8;
        Vec3d view = h.center.add(h.back.multiply(distance)).add(0, distance * 0.25, 0);
        Vec3d look = h.center.subtract(view.add(0, 1.6, 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z)));
        owner.networkHandler.requestTeleport(view.x, view.y, view.z, yaw, pitch);

        for (Entity e : h.world.getOtherEntities(owner, new Box(h.center, h.center).expand(80), e -> !e.isSpectator())) {
            if (!(e instanceof LivingEntity) && !(e instanceof ItemEntity)) continue;
            Vec3d to = h.center.subtract(e.getPos());
            if (to.length() < core) {
                if (e instanceof ItemEntity) e.discard();
                else e.damage(DamageSource.player(owner), 1_000_000f);
                continue;
            }
            e.setVelocity(e.getVelocity().multiply(0.8).add(to.normalize().multiply(0.08 + 0.75 * grow)));
            e.velocityModified = true;
        }
        double reach = 3 + 45 * grow;
        for (int i = 0; i < (int) (50 + 1200 * grow); i++) { // blocks are ripped out of the ground
            Powers.erase(owner, h.world, new BlockPos(h.center.x + (RANDOM.nextDouble() * 2 - 1) * reach,
                h.ground - 8 + RANDOM.nextDouble() * 24, h.center.z + (RANDOM.nextDouble() * 2 - 1) * reach));
        }
        if (h.age % 6 == 0) {
            scar(h, h.center.x + (RANDOM.nextDouble() * 2 - 1) * 45, h.center.z + (RANDOM.nextDouble() * 2 - 1) * 45,
                30 + RANDOM.nextInt(71));
        }
        if (h.age < HOLE_TIME) return false;

        // One flat cut through everything within 500 blocks.
        for (Entity e : h.world.getOtherEntities(owner, new Box(h.center, h.center).expand(500, 40, 500),
                e -> e instanceof LivingEntity && e.isAlive())) {
            if (Math.hypot(e.getX() - h.center.x, e.getZ() - h.center.z) <= 500) Powers.hurt(owner, e, 1000);
        }
        for (int x = -80; x <= 80; x++) {
            for (int z = -80; z <= 80; z++) {
                if (x * x + z * z <= 6400) Powers.erase(owner, h.world, new BlockPos(h.center.x + x, h.ground + 1, h.center.z + z));
            }
        }
        for (int i = 0; i < 120; i++) { // scars everywhere that is loaded
            double a = RANDOM.nextDouble() * Math.PI * 2, r = RANDOM.nextDouble() * 500;
            scar(h, h.center.x + Math.cos(a) * r, h.center.z + Math.sin(a) * r, 30 + RANDOM.nextInt(71));
        }
        // Fire on about 10% of the ground around, and on everything that survived.
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int x = -40; x <= 40; x++) {
            for (int z = -40; z <= 40; z++) {
                if (x * x + z * z > 1600 || RANDOM.nextInt(10) != 0) continue;
                pos.set(h.center.x + x, h.ground + 12, h.center.z + z);
                if (!h.world.isChunkLoaded(pos) || !h.world.canPlayerModifyAt(owner, pos)) continue;
                for (int k = 0; k < 40 && h.world.getBlockState(pos.down()).isAir(); k++) pos.move(0, -1, 0);
                if (h.world.getBlockState(pos).isAir() && !h.world.getBlockState(pos.down()).isAir()
                        && owner.getAbilities().allowModifyWorld) {
                    h.world.setBlockState(pos, net.minecraft.block.AbstractFireBlock.getState(h.world, pos));
                }
            }
        }
        for (Entity e : h.world.getOtherEntities(owner, new Box(h.center, h.center).expand(100),
                e -> e instanceof LivingEntity && e.isAlive())) e.setOnFireFor(8);
        PacketByteBuf buf = Powers.packet(11);
        Powers.write(buf, h.center);
        Powers.send(h.world, h.center, buf, 512);
        Powers.sound(owner, SoundEvents.ENTITY_GENERIC_EXPLODE, 0.4f);
        return false;
    }
}
