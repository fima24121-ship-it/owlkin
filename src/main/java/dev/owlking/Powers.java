package dev.owlking;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.LiteralText;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;

import java.util.*;

public final class Powers {
    public static final int SLASH = 0, DOMAIN = 1, GRID = 2, WORLD = 3, HOLE = 4, INSTANT = 5, BURST = 6;
    /** Cooldowns in ticks, by skill id. */
    public static final int[] COOLDOWN = {30, 600, 400, 700, 2400, 100, 140};
    /** Slash charges each skill spends. */
    public static final int[] COST = {1, 10, 2, 5, 1, 2, 1};
    public static float damageScale = 1, cooldownScale = 1; // set from the Esc menu
    // Balanced for a 2000 HP boss: at least 3 minutes. The heart triples all of these.
    private static final float SLASH_DAMAGE = 5, DOMAIN_DAMAGE = 40, GRID_DAMAGE = 30, WORLD_DAMAGE = 70,
        INSTANT_DAMAGE = 10, BURST_DAMAGE = 12;
    private static final Map<UUID, Long> HEALED = new HashMap<>();
    private static final int MAX_CHARGES = 10, DOMAIN_TIME = 210, CUTSCENE = 50;
    private static final DustParticleEffect BLOOD = new DustParticleEffect(new Vec3f(0.6f, 0f, 0f), 1.8f);
    private static final Random RANDOM = new Random();

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Integer> NO_FALL = new HashMap<>();
    private static final List<Slash> SLASHES = new ArrayList<>();
    private static final List<Domain> DOMAINS = new ArrayList<>();
    private static final List<Wipe> WIPES = new ArrayList<>();
    private static final List<Boomerang> BOOMERANGS = new ArrayList<>();
    private static final List<Trench> TRENCHES = new ArrayList<>();
    private static int nextId;

    private static class Boomerang {
        int id = nextId++, age, overshoot;
        ServerPlayerEntity owner;
        ServerWorld world;
        LivingEntity target;
        Vec3d start, pos, dir;
        boolean big;
    }

    private static class Trench {
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d start, dir;
        int distance;
        final Set<Integer> hit = new HashSet<>();
    }

    static class State {
        int charges = MAX_CHARGES, recharge, delay, gridWindup;
        final int[] cd = new int[7];
        boolean hadHeart, flightGiven, wasFlying, rageUsed, seen;
        float lastHealth, taken;
        int rage;
    }

    private static class Slash {
        int id = nextId++, age, pierced;
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d pos, dir, aim;
        Entity target;
        float roll;
        boolean heart, free;
        int kills;
        final Set<Integer> hit = new HashSet<>();
    }

    private static class Domain {
        ServerPlayerEntity owner;
        ServerWorld world;
        BlockPos base;
        int age, radius, x, z;
        boolean heart, cleared;
        final Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
    }

    private static class Wipe {
        ServerPlayerEntity owner;
        ServerWorld world;
        BlockPos base;
        int y, radius;
        long seed;
    }

    /** Called instead of dying. Returns false to keep the owl alive at 1 HP, once per life. */
    public static boolean allowDeath(ServerPlayerEntity player, DamageSource source) {
        State state = STATES.get(player.getUuid());
        if (state == null || state.rageUsed || source == DamageSource.OUT_OF_WORLD
                || !player.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD).isOf(OwlKing.SKULL)) return true;
        player.setHealth(1);
        Heart.rage(player, state);
        return false;
    }

    static float power(ServerPlayerEntity player) {
        return OwlKing.hasHeart(player) ? 3 : 1;
    }

    public static void cast(ServerPlayerEntity player, int skill) {
        if (skill < 0 || skill > BURST || !player.isAlive() || player.isSpectator() || !OwlKing.hasPower(player)) return;
        State state = STATES.computeIfAbsent(player.getUuid(), id -> new State());
        if (state.gridWindup > 0 || Heart.isHole(player)) return;
        if (skill == SLASH) {
            if (state.charges >= COST[SLASH] && state.delay == 0) {
                state.charges -= COST[SLASH];
                state.delay = 3;
                slash(player);
            }
            return;
        }
        if (skill == HOLE && !OwlKing.hasHeart(player)) {
            say(player, "Нужно сердце совы");
            return;
        }
        if (state.cd[skill] > 0) {
            say(player, "Перезарядка: " + (state.cd[skill] / 20 + 1) + "с");
            return;
        }
        if (state.charges < COST[skill]) {
            say(player, "Нужно зарядов: " + COST[skill] + ", есть " + state.charges);
            return;
        }
        if (skill == WORLD) {
            worldCut(player);
        } else if (skill == DOMAIN) {
            if (DOMAINS.stream().anyMatch(d -> d.owner == player || d.base.isWithinDistance(player.getBlockPos(), 320))) return;
            domain(player);
        } else if (skill == GRID) {
            state.gridWindup = 40;
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 10, false, false));
            pose(player, 2, 46, 0, 0);
            sound(player, SoundEvents.BLOCK_BEACON_ACTIVATE, 0.6f);
        } else if (skill == HOLE) {
            Heart.openHole(player);
        } else if (skill == INSTANT) {
            instant(player);
        } else if (skill == BURST && !burst(player)) {
            say(player, "Рядом нет врагов");
            return;
        }
        state.charges -= COST[skill];
        float cd = COOLDOWN[skill] * cooldownScale / (OwlKing.hasHeart(player) ? 1.5f : 1);
        state.cd[skill] = (int) cd + (skill == DOMAIN ? DOMAIN_TIME : 0);
    }

    private static void swing(ServerPlayerEntity player) {
        // Pose 1 is the right arm, pose 3 the left one.
        pose(player, RANDOM.nextBoolean() ? 1 : 3, 7, (RANDOM.nextFloat() - 0.5f) * 2.4f, RANDOM.nextFloat() * 1.6f - 0.6f);
    }

    private static void slash(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d eye = player.getEyePos(), look = player.getRotationVector();
        Vec3d aim = player.raycast(64, 1f, false).getPos();
        double best = eye.squaredDistanceTo(aim);
        Entity target = null;
        for (Entity e : world.getOtherEntities(player, new Box(eye, aim).expand(2), e -> e instanceof LivingEntity && e.isAlive())) {
            Optional<Vec3d> point = e.getBoundingBox().expand(0.6).raycast(eye, aim);
            if (point.isPresent() && eye.squaredDistanceTo(point.get()) < best) {
                best = eye.squaredDistanceTo(point.get());
                target = e;
            }
        }
        Vec3d right = Vec3d.fromPolar(0, player.getYaw() + 90);
        float side = (RANDOM.nextFloat() - 0.5f) * 1.6f, up = (RANDOM.nextFloat() - 0.3f) * 0.8f;
        Slash s = new Slash();
        s.owner = player;
        s.world = world;
        s.heart = OwlKing.hasHeart(player);
        s.aim = aim;
        s.target = target;
        s.pos = eye.add(look.multiply(1.2)).add(right.multiply(side)).add(0, up - 0.2, 0);
        s.dir = look.add(right.multiply(side * 0.5)).add(0, up * 0.4, 0).normalize();
        s.roll = RANDOM.nextFloat() * 360;
        SLASHES.add(s);
        swing(player);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f);
        if (player.getPitch() > 60) { // slashing downwards lifts the owl about a block
            Vec3d forward = Vec3d.fromPolar(0, player.getYaw());
            player.setVelocity(forward.x * 0.3, 0.45, forward.z * 0.3);
            player.velocityModified = true;
            noFall(player, 100);
        }
    }

    /** Right click: an instant 60 block wide horizontal line flies where you look (100 blocks).
     *  In every column it breaks only the first block it touches; mobs are hit all the way through. */
    private static void instant(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d origin = player.getEyePos().add(0, -0.2, 0), dir = player.getRotationVector();
        Vec3d side = Vec3d.fromPolar(0, player.getYaw() + 90), normal = side.crossProduct(dir).normalize();
        final int half = 30;
        float[] lengths = new float[half * 2 + 1];
        for (int i = -half; i <= half; i++) {
            Vec3d base = origin.add(side.multiply(i));
            double end = 100;
            for (double d = 1; d <= 100; d += 0.5) {
                BlockPos pos = new BlockPos(base.add(dir.multiply(d)));
                if (!world.isChunkLoaded(pos)) { end = d; break; }
                if (!world.getBlockState(pos).getCollisionShape(world, pos).isEmpty()) {
                    erase(player, world, pos);
                    end = d;
                    break;
                }
            }
            lengths[i + half] = (float) end;
        }
        Box area = new Box(origin, origin.add(dir.multiply(100))).expand(half + 2);
        for (Entity e : world.getOtherEntities(player, area, e -> e instanceof LivingEntity && e.isAlive())) {
            Vec3d rel = e.getBoundingBox().getCenter().subtract(origin);
            double across = rel.dotProduct(side), along = rel.dotProduct(dir), off = Math.abs(rel.dotProduct(normal));
            if (Math.abs(across) <= half + 0.5 && along > 0 && along <= 100 && off <= 1.2 + e.getHeight() / 2) {
                hurt(player, e, SLASH_DAMAGE * 2 * power(player));
            }
        }
        PacketByteBuf buf = packet(18);
        write(buf, origin);
        write(buf, dir);
        write(buf, side);
        buf.writeInt(lengths.length);
        for (float length : lengths) buf.writeFloat(length);
        send(world, player.getPos(), buf, 160);
        swing(player);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f);
    }

    /** One vertical white wall of the H skill. 1-3 blocks wide with ragged edges and heights. */
    private static void wall(ServerPlayerEntity player, Vec3d origin, Vec3d dir, double length, float damage) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d side = new Vec3d(-dir.z, 0, dir.x);
        Vec3d from = origin.add(dir.multiply(1.5)), to = origin.add(dir.multiply(length));
        for (double d = 1.5; d <= length; d += 0.5) {
            Vec3d p = origin.add(dir.multiply(d));
            for (int off = -1; off <= 1; off++) {
                if (off != 0 && RANDOM.nextInt(100) >= 40) continue;
                Vec3d q = p.add(side.multiply(off));
                int low = -3 + RANDOM.nextInt(3) - 1, high = 22 + RANDOM.nextInt(5) - 2;
                for (int y = low; y <= high; y++) erase(player, world, new BlockPos(q.x, q.y + y, q.z), true);
            }
        }
        Box area = new Box(from, to).expand(2, 0, 2).stretch(0, 26, 0).stretch(0, -4, 0);
        for (Entity e : world.getOtherEntities(player, area, e -> e instanceof LivingEntity && e.isAlive())) {
            double along = (e.getX() - origin.x) * dir.x + (e.getZ() - origin.z) * dir.z;
            double off = (e.getX() - origin.x) * side.x + (e.getZ() - origin.z) * side.z;
            if (along > 0 && along <= length && Math.abs(off) <= 1.4 + e.getWidth() / 2) hurt(player, e, damage);
        }
        PacketByteBuf buf = packet(12);
        write(buf, from);
        write(buf, to);
        send(world, player.getPos(), buf, 160);
    }

    /** J: blades rise from the back, then keep slicing through their target like boomerangs. */
    private static boolean burst(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        List<Entity> targets = world.getOtherEntities(player, player.getBoundingBox().expand(30),
            e -> e instanceof LivingEntity && e.isAlive() && e.squaredDistanceTo(player) <= 900);
        if (targets.isEmpty()) return false;
        Vec3d forward = Vec3d.fromPolar(0, player.getYaw()), side = new Vec3d(-forward.z, 0, forward.x);
        int count = OwlKing.hasHeart(player) ? 8 : 5;
        for (int i = 0; i < count; i++) { // one after another: one, two, three...
            Boomerang b = new Boomerang();
            b.owner = player;
            b.world = world;
            b.target = (LivingEntity) targets.get(i % targets.size()); // each goes for a different enemy
            b.start = player.getPos().add(0, 1.3, 0).subtract(forward.multiply(0.7)).add(side.multiply((i % 3 - 1) * 0.5));
            b.pos = b.start;
            b.dir = new Vec3d(0, 1, 0);
            b.age = -i * 8;
            BOOMERANGS.add(b);
        }
        swing(player);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f);
        return true;
    }

    private static boolean fly(Boomerang b) {
        if (++b.age < 0) return false;
        Vec3d old = b.pos;
        boolean done = b.age > 400 || !b.target.isAlive() || b.target.world != b.world;
        if (b.age <= 20) { // smooth rise of 5 blocks
            double t = b.age / 20.0;
            b.pos = b.start.add(0, 5 * t * t * (3 - 2 * t), 0);
        } else {
            Vec3d middle = b.target.getBoundingBox().getCenter();
            if (b.overshoot > 0) b.overshoot--; // fly on past the target before turning back
            else {
                Vec3d to = middle.subtract(b.pos).normalize();
                b.dir = b.dir.multiply(0.55).add(to.multiply(0.45)).add(RANDOM.nextGaussian() * 0.05,
                    RANDOM.nextGaussian() * 0.05, RANDOM.nextGaussian() * 0.05).normalize();
            }
            double speed = Math.min(1.5, 0.3 + (b.age - 20) * 0.06);
            b.pos = b.pos.add(b.dir.multiply(speed));
            boolean through = b.overshoot == 0 && b.target.getBoundingBox().expand(0.6).raycast(old, b.pos).isPresent();
            if (through || b.overshoot == 0 && b.pos.squaredDistanceTo(middle) < 1) {
                gentleHurt(b.owner, b.target, BURST_DAMAGE / 4 * power(b.owner));
                b.overshoot = 4 + RANDOM.nextInt(5);
                b.dir = b.dir.add(RANDOM.nextGaussian() * 0.35, RANDOM.nextGaussian() * 0.25,
                    RANDOM.nextGaussian() * 0.35).normalize();
            }
        }
        Vec3d moved = b.pos.subtract(old);
        PacketByteBuf buf = packet(0);
        buf.writeInt(b.id);
        write(buf, b.pos);
        write(buf, moved.lengthSquared() > 0.0001 ? moved.normalize() : b.dir);
        buf.writeFloat(b.id * 67f);
        buf.writeBoolean(done);
        buf.writeBoolean(false);
        buf.writeInt(OwlKing.hasHeart(b.owner) ? 2 : 1); // small blades, red with the heart
        send(b.world, b.pos, buf, 96);
        return done;
    }

    /** Damage without knockback. */
    static void gentleHurt(ServerPlayerEntity player, Entity e, float damage) {
        Vec3d velocity = e.getVelocity();
        hurt(player, e, damage);
        e.setVelocity(velocity);
        e.velocityModified = true;
    }

    /** H: a clean trench, 100 blocks long, running forward very fast. */
    private static boolean runTrench(Trench c) {
        Vec3d side = new Vec3d(-c.dir.z, 0, c.dir.x);
        for (int step = 0; step < 10 && c.distance < 100; step++, c.distance++) {
            for (double a = 0; a < 1; a += 0.5) {
                Vec3d mid = c.start.add(c.dir.multiply(c.distance + a));
                for (double r = -1.2; r <= 1.2; r += 0.6) {
                    Vec3d p = mid.add(side.multiply(r));
                    for (int y = -5; y <= 40; y++) erase(c.owner, c.world, new BlockPos(p.x, p.y + y, p.z));
                }
            }
            Vec3d mid = c.start.add(c.dir.multiply(c.distance));
            Box box = new Box(mid, mid).expand(1.8, 0, 1.8).stretch(0, 60, 0).stretch(0, -6, 0);
            for (Entity e : c.world.getOtherEntities(c.owner, box, e -> e instanceof LivingEntity && e.isAlive())) {
                if (c.hit.add(e.getId())) hurt(c.owner, e, WORLD_DAMAGE * power(c.owner));
            }
        }
        return c.distance >= 100;
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            State s = STATES.computeIfAbsent(player.getUuid(), id -> new State());
            Heart.tickPlayer(player, s);
            if (s.delay > 0) s.delay--;
            for (int i = 0; i < s.cd.length; i++) if (s.cd[i] > 0) s.cd[i]--;
            if (s.charges < MAX_CHARGES && ++s.recharge >= COOLDOWN[SLASH] * cooldownScale / (OwlKing.hasHeart(player) ? 2.5f : 1)) {
                s.recharge = 0;
                s.charges++;
            }
            if (s.gridWindup > 0 && --s.gridWindup == 0 && player.isAlive()) grid(player);
            if (player.age % 4 == 0) {
                PacketByteBuf buf = packet(3);
                buf.writeInt(s.charges);
                for (int cd : s.cd) buf.writeInt(cd);
                ServerPlayNetworking.send(player, OwlKing.FX, buf);
            }
        }
        NO_FALL.entrySet().removeIf(entry -> {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(entry.getKey());
            if (p != null) p.fallDistance = 0;
            entry.setValue(entry.getValue() - 1);
            return p == null || entry.getValue() <= 0;
        });
        Heart.tick();
        SLASHES.removeIf(Powers::move);
        BOOMERANGS.removeIf(Powers::fly);
        TRENCHES.removeIf(Powers::runTrench);
        DOMAINS.removeIf(Powers::run);
        WIPES.removeIf(Powers::wipe);
    }

    static void noFall(ServerPlayerEntity player, int ticks) {
        NO_FALL.put(player.getUuid(), ticks);
    }

    private static boolean move(Slash s) {
        s.age++;
        Vec3d goal = s.target != null && s.target.isAlive() ? s.target.getBoundingBox().getCenter() : s.aim;
        Vec3d to = goal.subtract(s.pos);
        if (!s.free && s.age > 3 && to.lengthSquared() > 0.01) {
            double turn = Math.min(1, 0.18 + (s.age - 3) * 0.1);
            s.dir = s.dir.multiply(1 - turn).add(to.normalize().multiply(turn)).normalize();
        }
        s.roll += 14;
        boolean done = false;
        Vec3d step = s.dir.multiply(0.6);
        for (int i = 0; i < 4 && !done; i++) {
            s.pos = s.pos.add(step);
            BlockPos block = new BlockPos(s.pos);
            for (Entity e : s.world.getOtherEntities(s.owner, new Box(s.pos, s.pos).expand(s.heart ? 1.8 : 0.9),
                    e -> e instanceof LivingEntity && e.isAlive())) {
                if (done || !s.hit.add(e.getId())) continue;
                hurt(s.owner, e, s.heart ? SLASH_DAMAGE * 3 : SLASH_DAMAGE);
                e.addVelocity(s.dir.x * 0.3, 0.1, s.dir.z * 0.3);
                e.velocityModified = true;
                if (!e.isAlive() && ++s.kills < 2) redirect(s); // killed: fly on to one more
                else done = true;
            }
            if (!s.world.getBlockState(block).getCollisionShape(s.world, block).isEmpty()) {
                erase(s.owner, s.world, block);
                blood(s.world, s.pos);
                done = ++s.pierced >= (s.heart ? 4 : 1);
            }
        }
        done |= s.age > 40;
        PacketByteBuf buf = packet(0);
        buf.writeInt(s.id);
        write(buf, s.pos);
        write(buf, s.dir);
        buf.writeFloat(s.roll);
        buf.writeBoolean(done);
        buf.writeBoolean(s.heart);
        buf.writeInt(0);
        send(s.world, s.pos, buf, 96);
        return done;
    }

    /** Turns once towards the nearest creature, without homing afterwards. */
    private static void redirect(Slash s) {
        Entity next = null;
        for (Entity e : s.world.getOtherEntities(s.owner, new Box(s.pos, s.pos).expand(16),
                e -> e instanceof LivingEntity && e.isAlive() && !s.hit.contains(e.getId()))) {
            if (next == null || e.squaredDistanceTo(s.pos) < next.squaredDistanceTo(s.pos)) next = e;
        }
        if (next != null) s.dir = next.getBoundingBox().getCenter().subtract(s.pos).normalize();
        s.free = true;
        s.age = 10;
    }

    private static void domain(ServerPlayerEntity player) {
        Domain d = new Domain();
        d.owner = player;
        d.world = (ServerWorld) player.world;
        d.base = player.getBlockPos();
        d.heart = OwlKing.hasHeart(player);
        d.radius = 35; // 70 blocks across
        d.x = -d.radius;
        d.z = -d.radius;
        DOMAINS.add(d);
        for (int x = -1; x <= 1; x++) { // invisible support under the caster, inside the beak
            for (int z = -1; z <= 1; z++) replace(d, d.base.add(x, 1, z), Blocks.BARRIER.getDefaultState());
        }
        player.requestTeleport(d.base.getX() + 0.5, d.base.getY() + 2, d.base.getZ() + 0.5);
        pose(player, 2, CUTSCENE + 10, 0, 0);
        PacketByteBuf buf = packet(1);
        write(buf, Vec3d.ofBottomCenter(d.base));
        buf.writeInt(DOMAIN_TIME);
        buf.writeFloat(player.getHorizontalFacing().asRotation());
        buf.writeBoolean(d.heart);
        buf.writeInt(d.radius);
        send(d.world, player.getPos(), buf, d.radius + 32);
        for (ServerPlayerEntity p : PlayerLookup.around(d.world, player.getPos(), d.radius)) {
            PacketByteBuf scene = packet(6);
            scene.writeInt(player.getId());
            scene.writeInt(CUTSCENE);
            ServerPlayNetworking.send(p, OwlKing.FX, scene);
        }
        sound(player, SoundEvents.ENTITY_WITHER_SPAWN, 0.7f);
    }

    private static void replace(Domain d, BlockPos pos, BlockState with) {
        BlockState old = d.world.getBlockState(pos);
        if (old == with || old.getHardness(d.world, pos) < 0 || old.hasBlockEntity()
                || !d.owner.getAbilities().allowModifyWorld || !d.world.canPlayerModifyAt(d.owner, pos)) return;
        d.placed.putIfAbsent(pos.toImmutable(), old);
        d.world.setBlockState(pos, with, 18); // no neighbour updates
    }

    /** Clears a slice of the dome and lays the flat red floor, a few columns per tick. */
    private static void clear(Domain d) {
        int budget = 50000, r = d.radius;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        while (budget > 0 && d.x <= r) {
            int flat = r * r - d.x * d.x - d.z * d.z;
            pos.set(d.base.getX() + d.x, d.base.getY() - 1, d.base.getZ() + d.z);
            if (flat >= 0 && d.world.isChunkLoaded(pos)) {
                replace(d, pos, Blocks.RED_STAINED_GLASS.getDefaultState());
                int height = Math.min(24, (int) Math.sqrt(flat));
                for (int y = 0; y <= height; y++) {
                    pos.set(d.base.getX() + d.x, d.base.getY() + y, d.base.getZ() + d.z);
                    BlockState state = d.world.getBlockState(pos);
                    if (!state.isAir() && state.getBlock() != Blocks.BARRIER) replace(d, pos, Blocks.AIR.getDefaultState());
                }
                budget -= height * 1 + 20;
            } else budget -= 1;
            if (++d.z > r) { d.z = -r; d.x++; }
        }
        d.cleared = d.x > r;
    }

    private static boolean run(Domain d) {
        d.age++;
        d.owner.fallDistance = 0;
        if (!d.cleared) clear(d);
        Vec3d center = Vec3d.ofBottomCenter(d.base);
        Box area = new Box(d.base).expand(d.radius);
        if (d.age % 10 == 0) { // everyone stands on the same floor
            for (Entity e : d.world.getOtherEntities(d.owner, area, e -> e instanceof LivingEntity && e.getY() < d.base.getY() - 0.5)) {
                e.requestTeleport(e.getX(), d.base.getY(), e.getZ());
                e.fallDistance = 0;
            }
        }
        if (d.age >= CUTSCENE + 10 && (d.age - CUTSCENE - 10) % 5 == 0) {
            for (Entity e : d.world.getOtherEntities(d.owner, area, e -> e instanceof LivingEntity && e.isAlive()
                    && e.squaredDistanceTo(center) <= d.radius * d.radius)) {
                gentleHurt(d.owner, e, (d.heart ? 3 : 1) * DOMAIN_DAMAGE / 30);
            }
        }
        if (d.age < DOMAIN_TIME && d.owner.isAlive() && d.owner.world == d.world) return false;
        restore(d);
        return true;
    }

    private static void restore(Domain d) {
        List<Entity> inside = d.world.getOtherEntities(null, new Box(d.base).expand(d.radius + 1),
            e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator());
        d.placed.forEach((pos, old) -> {
            if (d.world.getBlockState(pos).hasBlockEntity()) return;
            if (!old.getCollisionShape(d.world, pos).isEmpty()) {
                Box block = new Box(pos);
                if (inside.stream().anyMatch(e -> e.getBoundingBox().intersects(block))) {
                    d.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 18);
                    Block.dropStacks(old, d.world, pos);
                    return;
                }
            }
            d.world.setBlockState(pos, old, 18);
        });
        for (Entity e : inside) { // the floor may be gone under them now
            ((LivingEntity) e).addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 100, 0, false, false));
        }
    }

    private static void grid(ServerPlayerEntity player) {
        boolean heart = OwlKing.hasHeart(player);
        Wipe w = new Wipe();
        w.owner = player;
        w.world = (ServerWorld) player.world;
        w.base = player.getBlockPos();
        w.radius = 50;
        w.y = -5;
        w.seed = RANDOM.nextLong();
        WIPES.add(w);
        Box box = new Box(w.base).expand(w.radius, 0, w.radius).stretch(0, 20, 0).stretch(0, -5, 0);
        for (Entity e : w.world.getOtherEntities(player, box, e -> e instanceof LivingEntity && e.isAlive())) {
            int x = e.getBlockX() - w.base.getX(), z = e.getBlockZ() - w.base.getZ();
            if (x * x + z * z <= w.radius * w.radius && dangerous(Math.floorDiv(x, 5), Math.floorDiv(z, 5), w.seed)) hurt(player, e, GRID_DAMAGE * power(player));
        }
        PacketByteBuf buf = packet(2);
        write(buf, Vec3d.of(w.base));
        buf.writeBoolean(heart);
        buf.writeInt(w.radius);
        buf.writeLong(w.seed);
        send(w.world, player.getPos(), buf, w.radius + 48);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 1.8f);
    }

    /** 60% of the 5x5 cells are hit. The client uses the same rule. */
    public static boolean dangerous(int x, int z, long seed) {
        return new Random(seed ^ (x * 341873128712L + z * 132897987541L)).nextInt(100) < 60;
    }

    /** Cuts squares: walls every 5 blocks, only in the dangerous cells. */
    private static boolean wipe(Wipe w) {
        int r = w.radius;
        for (int layer = 0; layer < 5 && w.y <= 20; layer++, w.y++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + z * z > r * r || (Math.floorMod(x, 5) != 0 && Math.floorMod(z, 5) != 0)) continue;
                    if (w.y < 0 && Math.abs(x) <= 2 && Math.abs(z) <= 2) continue; // keep the footing
                    if (dangerous(Math.floorDiv(x, 5), Math.floorDiv(z, 5), w.seed)) {
                        erase(w.owner, w.world, w.base.add(x, w.y, z), true);
                        if (RANDOM.nextInt(10) == 0) { // the edge sometimes crumbles a block further
                            erase(w.owner, w.world, w.base.add(x + RANDOM.nextInt(3) - 1, w.y, z + RANDOM.nextInt(3) - 1), true);
                        }
                    }
                }
            }
        }
        return w.y > 20;
    }

    private static void worldCut(ServerPlayerEntity player) {
        Vec3d pos = player.getPos();
        float yaw = player.getYaw();
        if (OwlKing.hasHeart(player)) { // eight walls around, 4x each and the permanent x3
            for (int k = 0; k < 8; k++) wall(player, pos, Vec3d.fromPolar(0, yaw + k * 45), 30, SLASH_DAMAGE * 12);
        } else {
            Vec3d dir = Vec3d.fromPolar(0, yaw), side = new Vec3d(-dir.z, 0, dir.x);
            wall(player, pos, dir, 30, SLASH_DAMAGE * 5);
            for (int s = -1; s <= 1; s += 2) wall(player, pos.add(side.multiply(s * 4)), dir, 25.5, SLASH_DAMAGE * 3);
        }
        swing(player);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f);
        sound(player, SoundEvents.ENTITY_GENERIC_EXPLODE, 0.5f);
    }

    static boolean erase(ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        return erase(player, world, pos, false);
    }

    /** Stone, iron and gravel are not cut by T and H. */
    private static boolean hardRock(BlockState s) {
        return s.isIn(net.minecraft.tag.BlockTags.BASE_STONE_OVERWORLD) || s.isIn(net.minecraft.tag.BlockTags.IRON_ORES)
            || s.isOf(Blocks.GRAVEL) || s.isOf(Blocks.IRON_BLOCK) || s.isOf(Blocks.COBBLESTONE);
    }

    static boolean erase(ServerPlayerEntity player, ServerWorld world, BlockPos pos, boolean careful) {
        if (!world.isChunkLoaded(pos)) return false;
        BlockState state = world.getBlockState(pos);
        if (careful && hardRock(state)) return false;
        if (state.isAir() || state.getHardness(world, pos) < 0 || state.hasBlockEntity()
                || !player.getAbilities().allowModifyWorld || !world.canPlayerModifyAt(player, pos)
                || DOMAINS.stream().anyMatch(d -> d.placed.containsKey(pos))) return false;
        world.setBlockState(pos, Blocks.AIR.getDefaultState(), 18);
        return true;
    }

    public static void stop() {
        DOMAINS.forEach(Powers::restore);
        DOMAINS.clear();
        SLASHES.clear();
        BOOMERANGS.clear();
        TRENCHES.clear();
        WIPES.clear();
        Heart.stop();
        STATES.clear();
        HEALED.clear();
    }

    static void hurt(ServerPlayerEntity player, Entity e, float damage) {
        e.timeUntilRegen = 0;
        e.damage(DamageSource.player(player), damage * damageScale);
        if (e instanceof LivingEntity living) { // the owl heals 5% of each enemy's health, once per 2 s
            long now = player.world.getTime();
            Long last = HEALED.get(e.getUuid());
            if (last == null || now - last >= 40 || now < last) {
                HEALED.put(e.getUuid(), now);
                player.heal(living.getMaxHealth() * 0.05f);
            }
        }
        blood((ServerWorld) e.world, e.getBoundingBox().getCenter());
    }

    static void blood(ServerWorld world, Vec3d p) {
        world.spawnParticles(BLOOD, p.x, p.y, p.z, 20, 0.35, 0.45, 0.35, 0);
    }

    static void sound(ServerPlayerEntity player, SoundEvent event, float pitch) {
        player.world.playSound(null, player.getX(), player.getY(), player.getZ(), event, SoundCategory.PLAYERS, 1f, pitch);
    }

    static void say(ServerPlayerEntity player, String text) {
        player.sendMessage(new LiteralText(text), true);
    }

    static void impact(ServerPlayerEntity player, int ticks) {
        PacketByteBuf buf = packet(7);
        buf.writeInt(ticks);
        ServerPlayNetworking.send(player, OwlKing.FX, buf);
    }

    private static void pose(ServerPlayerEntity player, int type, int ticks, float side, float up) {
        PacketByteBuf buf = packet(4);
        buf.writeInt(player.getId());
        buf.writeInt(type);
        buf.writeInt(ticks);
        buf.writeFloat(side);
        buf.writeFloat(up);
        send((ServerWorld) player.world, player.getPos(), buf, 96);
    }

    static PacketByteBuf packet(int type) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(type);
        return buf;
    }

    static void write(PacketByteBuf buf, Vec3d v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    static void send(ServerWorld world, Vec3d at, PacketByteBuf buf, double range) {
        for (ServerPlayerEntity p : PlayerLookup.around(world, at, range)) {
            ServerPlayNetworking.send(p, OwlKing.FX, PacketByteBufs.copy(buf));
        }
    }
}
