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
    public static final int[] COOLDOWN = {30, 600, 400, 700, 2400, 80, 140};
    /** Slash charges each skill spends. */
    public static final int[] COST = {1, 10, 2, 5, 1, 1, 1};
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
    private static int nextId;

    static class State {
        int charges = MAX_CHARGES, recharge, delay, gridWindup;
        final int[] cd = new int[7];
        boolean hadHeart, flightGiven, wasFlying, rageUsed;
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

    /** Right click: an instant straight cut, up to 200 blocks. */
    private static void instant(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d from = player.getEyePos().add(0, -0.3, 0), dir = player.getRotationVector();
        Vec3d to = from.add(dir.multiply(200));
        int broken = 0;
        for (double d = 2; d < 200 && broken < 600; d += 0.6) {
            BlockPos pos = new BlockPos(from.add(dir.multiply(d)));
            if (!world.isChunkLoaded(pos)) { to = from.add(dir.multiply(d)); break; }
            if (erase(player, world, pos)) broken++;
        }
        Vec3d end = to;
        for (Entity e : world.getOtherEntities(player, new Box(from, end).expand(2), e -> e instanceof LivingEntity && e.isAlive())) {
            if (e.getBoundingBox().expand(1.3).raycast(from, end).isPresent()) hurt(player, e, INSTANT_DAMAGE * power(player));
        }
        PacketByteBuf buf = packet(12);
        write(buf, from);
        write(buf, end);
        send(world, player.getPos(), buf, 200);
        swing(player);
        impact(player, 5);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f);
    }

    /** J: cuts leave the owl's back and circle every enemy around. */
    private static boolean burst(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        List<Entity> targets = world.getOtherEntities(player, player.getBoundingBox().expand(30),
            e -> e instanceof LivingEntity && e.isAlive() && e.squaredDistanceTo(player) <= 900);
        if (targets.isEmpty()) return false;
        PacketByteBuf buf = packet(13);
        buf.writeInt(player.getId());
        buf.writeBoolean(OwlKing.hasHeart(player));
        buf.writeInt(Math.min(20, targets.size()));
        for (int i = 0; i < targets.size(); i++) {
            if (i < 20) buf.writeInt(targets.get(i).getId());
            hurt(player, targets.get(i), BURST_DAMAGE * power(player));
        }
        send(world, player.getPos(), buf, 96);
        swing(player);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.2f);
        return true;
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
        d.radius = d.heart ? 150 : 50;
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
                hurt(d.owner, e, (d.heart ? 3 : 1) * DOMAIN_DAMAGE / 30);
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
        w.radius = heart ? 45 : 30;
        w.seed = RANDOM.nextLong();
        WIPES.add(w);
        Box box = new Box(w.base).expand(w.radius, 0, w.radius).stretch(0, 25, 0).stretch(0, -3, 0);
        for (Entity e : w.world.getOtherEntities(player, box, e -> e instanceof LivingEntity && e.isAlive())) {
            int x = e.getBlockX() - w.base.getX(), z = e.getBlockZ() - w.base.getZ();
            if (dangerous(Math.floorDiv(x, 5), Math.floorDiv(z, 5), w.seed)) hurt(player, e, GRID_DAMAGE * power(player));
        }
        PacketByteBuf buf = packet(2);
        write(buf, Vec3d.of(w.base));
        buf.writeBoolean(heart);
        buf.writeInt(w.radius);
        buf.writeLong(w.seed);
        send(w.world, player.getPos(), buf, w.radius + 48);
        impact(player, 10);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 1.8f);
    }

    /** 60% of the 5x5 cells are hit. The client uses the same rule. */
    public static boolean dangerous(int x, int z, long seed) {
        return new Random(seed ^ (x * 341873128712L + z * 132897987541L)).nextInt(100) < 60;
    }

    /** Removes 35% of the area as random 3x3x3 cubes, only from foot level upwards. */
    private static boolean wipe(Wipe w) {
        int r = w.radius;
        for (int layer = 0; layer < 6 && w.y <= 24; layer++, w.y++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    long cube = Math.floorDiv(x, 3) * 7349L + Math.floorDiv(w.y, 3) * 9151L * 31 + Math.floorDiv(z, 3) * 104729L * 977;
                    if (new Random(w.seed ^ cube).nextInt(100) < 35) erase(w.owner, w.world, w.base.add(x, w.y, z));
                }
            }
        }
        return w.y > 24;
    }

    /** H: instant. 80 long, 1-3 wide, 20 up, 3-5 down, with jagged edges and heaps like after a quake. */
    private static void worldCut(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d dir = Vec3d.fromPolar(0, player.getYaw()), side = new Vec3d(-dir.z, 0, dir.x);
        Vec3d start = player.getPos().add(dir.multiply(3));
        Set<Entity> hit = new HashSet<>();
        for (int i = 0; i < 80; i++) {
            double bulge = Math.sin(Math.PI * i / 80.0);
            double half = 0.35 + bulge;
            int depth = 3 + (int) Math.round(2 * bulge);
            Vec3d mid = start.add(dir.multiply(i));
            List<BlockState> debris = new ArrayList<>();
            for (double r = -half; r <= half; r += 0.7) {
                Vec3d p = mid.add(side.multiply(r));
                for (int y = -depth; y <= 20; y++) {
                    BlockPos pos = new BlockPos(p.x, p.y + y, p.z);
                    BlockState state = world.getBlockState(pos);
                    if (erase(player, world, pos) && y < 0 && debris.size() < 12) debris.add(state);
                }
            }
            for (int sign = -1; sign <= 1; sign += 2) {
                if (RANDOM.nextInt(5) == 0) { // a square bite or a heap beside the trench
                    Vec3d p = mid.add(side.multiply(sign * (half + 1.5)));
                    boolean heap = RANDOM.nextBoolean() && !debris.isEmpty();
                    for (int x = 0; x < 2; x++) {
                        for (int z = 0; z < 2; z++) {
                            BlockPos pos = new BlockPos(p.x + x, p.y, p.z + z);
                            if (!heap) erase(player, world, pos.down());
                            else if (world.getBlockState(pos).isAir() && world.canPlayerModifyAt(player, pos)) {
                                world.setBlockState(pos, debris.get(RANDOM.nextInt(debris.size())), 2);
                            }
                        }
                    }
                }
            }
            Box box = new Box(mid, mid).expand(half + 1, 0, half + 1).stretch(0, 20, 0).stretch(0, -depth, 0);
            hit.addAll(world.getOtherEntities(player, box, e -> e instanceof LivingEntity && e.isAlive()));
        }
        for (Entity e : hit) hurt(player, e, WORLD_DAMAGE * power(player));
        PacketByteBuf buf = packet(5);
        write(buf, start);
        write(buf, dir);
        buf.writeInt(player.getId());
        send(world, player.getPos(), buf, 160);
        pose(player, 1, 20, 1.4f, 0.8f);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f);
        sound(player, SoundEvents.ENTITY_GENERIC_EXPLODE, 0.6f);
    }

    static boolean erase(ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        if (!world.isChunkLoaded(pos)) return false;
        BlockState state = world.getBlockState(pos);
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
