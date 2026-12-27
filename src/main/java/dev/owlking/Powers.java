package dev.owlking;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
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
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;

import java.util.*;

public final class Powers {
    public static final int SLASH = 0, DOMAIN = 1, GRID = 2;
    private static final float SLASH_DAMAGE = 50, DOMAIN_DAMAGE = 30, GRID_DAMAGE = 150;
    private static final int MAX_CHARGES = 10, RECHARGE = 30, DOMAIN_TIME = 160, COOLDOWN = 200;
    private static final int DOMAIN_RADIUS = 20, GRID_RADIUS = 30, CELL = 5;
    private static final DustParticleEffect BLOOD = new DustParticleEffect(new Vec3f(0.6f, 0f, 0f), 1.8f);
    private static final Random RANDOM = new Random();

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final List<Slash> SLASHES = new ArrayList<>();
    private static final List<Domain> DOMAINS = new ArrayList<>();
    private static int nextId;

    private static class State {
        int charges = MAX_CHARGES, recharge, delay, domainCd, gridCd, gridWindup;
        boolean dirty = true;
    }

    private static class Slash {
        int id = nextId++, age;
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d pos, dir, aim;
        Entity target;
        float roll;
    }

    private static class Domain {
        ServerPlayerEntity owner;
        ServerWorld world;
        BlockPos base;
        Vec3d forward;
        int age;
        final Map<BlockPos, BlockState> placed = new HashMap<>();
        final List<List<Map.Entry<BlockPos, BlockState>>> layers = new ArrayList<>();
    }

    public static void cast(ServerPlayerEntity player, int skill) {
        if (!player.isAlive() || player.isSpectator() || !OwlKing.hasPower(player)) return;
        State state = STATES.computeIfAbsent(player.getUuid(), id -> new State());
        if (state.gridWindup > 0) return;
        if (skill == SLASH && state.charges > 0 && state.delay == 0) {
            state.charges--;
            state.delay = 3;
            state.dirty = true;
            slash(player);
        } else if (skill == DOMAIN && state.domainCd == 0 && DOMAINS.stream().noneMatch(d -> d.owner == player)) {
            state.domainCd = DOMAIN_TIME + COOLDOWN;
            state.dirty = true;
            domain(player);
        } else if (skill == GRID && state.gridCd == 0) {
            state.gridCd = COOLDOWN + 40;
            state.gridWindup = 40;
            state.dirty = true;
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 10, false, false));
            pose(player, 2, 46, 0, 0);
            sound(player, SoundEvents.BLOCK_BEACON_ACTIVATE, 0.6f);
        }
    }

    private static void slash(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        Vec3d eye = player.getEyePos(), look = player.getRotationVector();
        HitResult hit = player.raycast(64, 1f, false);
        Vec3d aim = hit.getPos();
        double best = eye.squaredDistanceTo(aim);
        Entity target = null;
        for (Entity e : world.getOtherEntities(player, new Box(eye, aim).expand(2), e -> e instanceof LivingEntity && e.isAlive())) {
            Optional<Vec3d> point = e.getBoundingBox().expand(0.6).raycast(eye, aim);
            if (point.isPresent() && eye.squaredDistanceTo(point.get()) < best) {
                best = eye.squaredDistanceTo(point.get());
                target = e;
            }
        }
        // Thrown off to one side, then it bends back towards the aimed point.
        Vec3d right = Vec3d.fromPolar(0, player.getYaw() + 90);
        float side = (RANDOM.nextFloat() - 0.5f) * 1.6f, up = (RANDOM.nextFloat() - 0.3f) * 0.8f;
        Slash s = new Slash();
        s.owner = player;
        s.world = world;
        s.aim = aim;
        s.target = target;
        s.pos = eye.add(look.multiply(1.2)).add(right.multiply(side)).add(0, up - 0.2, 0);
        s.dir = look.add(right.multiply(side * 0.5)).add(0, up * 0.4, 0).normalize();
        s.roll = RANDOM.nextFloat() * 360;
        SLASHES.add(s);
        pose(player, 1, 6, side, up);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f);
    }

    public static void tick(MinecraftServer server) {
        for (Map.Entry<UUID, State> entry : STATES.entrySet()) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            State s = entry.getValue();
            if (s.delay > 0) s.delay--;
            if (s.domainCd > 0 && --s.domainCd % 20 == 0) s.dirty = true;
            if (s.gridCd > 0 && --s.gridCd % 20 == 0) s.dirty = true;
            if (s.charges < MAX_CHARGES && ++s.recharge >= RECHARGE) {
                s.recharge = 0;
                s.charges++;
                s.dirty = true;
            }
            if (s.gridWindup > 0 && --s.gridWindup == 0 && player != null && player.isAlive()) grid(player);
            if (s.dirty && player != null) {
                PacketByteBuf buf = packet(3);
                buf.writeInt(s.charges);
                buf.writeInt(s.domainCd / 20);
                buf.writeInt(s.gridCd / 20);
                ServerPlayNetworking.send(player, OwlKing.FX, buf);
                s.dirty = false;
            }
        }
        SLASHES.removeIf(Powers::move);
        DOMAINS.removeIf(Powers::run);
    }

    /** @return true when the slash is finished */
    private static boolean move(Slash s) {
        s.age++;
        Vec3d goal = s.target != null && s.target.isAlive() ? s.target.getBoundingBox().getCenter() : s.aim;
        Vec3d to = goal.subtract(s.pos);
        if (s.age > 3 && to.lengthSquared() > 0.01) {
            double turn = Math.min(1, 0.18 + (s.age - 3) * 0.1);
            s.dir = s.dir.multiply(1 - turn).add(to.normalize().multiply(turn)).normalize();
        }
        s.roll += 14;
        boolean done = false;
        Vec3d step = s.dir.multiply(0.6);
        for (int i = 0; i < 4 && !done; i++) {
            s.pos = s.pos.add(step);
            BlockPos block = new BlockPos(s.pos);
            for (Entity e : s.world.getOtherEntities(s.owner, new Box(s.pos, s.pos).expand(0.9),
                    e -> e instanceof LivingEntity && e.isAlive())) {
                hurt(s.owner, e, SLASH_DAMAGE);
                done = true;
            }
            if (!s.world.getBlockState(block).getCollisionShape(s.world, block).isEmpty()) {
                cut(s.owner, s.world, block, true);
                blood(s.world, s.pos);
                done = true;
            }
        }
        done |= s.age > 40;
        PacketByteBuf buf = packet(0);
        buf.writeInt(s.id);
        write(buf, s.pos);
        write(buf, s.dir);
        buf.writeFloat(s.roll);
        buf.writeBoolean(done);
        send(s.world, s.pos, buf);
        return done;
    }

    private static void domain(ServerPlayerEntity player) {
        Domain d = new Domain();
        d.owner = player;
        d.world = (ServerWorld) player.world;
        d.base = player.getBlockPos();
        Direction face = player.getHorizontalFacing();
        d.forward = new Vec3d(face.getOffsetX(), 0, face.getOffsetZ());
        Direction side = face.rotateYClockwise();
        // A white owl skull built from blocks: open beak, the caster stands inside the mouth.
        for (int y = 0; y <= 13; y++) {
            List<Map.Entry<BlockPos, BlockState>> layer = new ArrayList<>();
            for (int f = -9; f <= 7; f++) {
                for (int r = -9; r <= 9; r++) {
                    BlockState block = skull(r, y, f);
                    if (block != null) layer.add(Map.entry(d.base.up(y).offset(face, f).offset(side, r), block));
                }
            }
            d.layers.add(layer);
        }
        DOMAINS.add(d);
        pose(player, 2, 30, 0, 0);
        PacketByteBuf buf = packet(1);
        write(buf, Vec3d.ofBottomCenter(d.base));
        buf.writeInt(DOMAIN_TIME);
        send(d.world, player.getPos(), buf);
        sound(player, SoundEvents.ENTITY_WITHER_SPAWN, 0.7f);
    }

    private static BlockState skull(int r, int y, int f) {
        BlockState white = Blocks.QUARTZ_BLOCK.getDefaultState(), black = Blocks.BLACK_CONCRETE.getDefaultState();
        int w = Math.abs(r);
        // Lower jaw: a narrowing floor at height 4..5 with raised rims.
        if (f >= -3 && f <= 6 && (y == 4 || y == 5) && w <= Math.max(1, 4 - Math.max(0, f) / 2)) return f >= 5 ? black : white;
        if (y == 6 && f >= -3 && f <= 4 && w == Math.max(1, 4 - Math.max(0, f) / 2)) return white;
        // Neck column under the jaw.
        if (y < 4 && w <= 2 && f >= -4 && f <= 0) return white;
        // Cranium behind and above the mouth.
        double cranium = r * r / 36.0 + (y - 9) * (y - 9) / 17.0 + (f + 4) * (f + 4) / 22.0;
        if (cranium <= 1 && cranium > 0.45 && !(f > -3 && y < 10)) return white;
        // Upper beak, ending in a black hook.
        if (f >= -1 && f <= 7 && y >= (f >= 6 ? 8 : 10) && y <= 11 - Math.max(0, f - 4) && w <= Math.max(0, 3 - Math.max(0, f) / 2))
            return f >= 4 ? black : white;
        // Two hollow eye tubes.
        double ring = Math.hypot(w - 6, y - 9);
        if (f >= -4 && f <= 0 && ring >= 1.6 && ring <= 2.8) return white;
        return null;
    }

    private static boolean run(Domain d) {
        d.age++;
        if (d.age <= d.layers.size() * 2 && d.age % 2 == 0) { // the skull rises layer by layer
            int y = d.age / 2 - 1;
            for (Map.Entry<BlockPos, BlockState> e : d.layers.get(y)) {
                BlockState old = d.world.getBlockState(e.getKey());
                if (old.getMaterial().isReplaceable() && !old.hasBlockEntity()) {
                    d.placed.put(e.getKey(), old);
                    d.world.setBlockState(e.getKey(), e.getValue(), 2);
                }
            }
            if (y <= 5 && d.owner.isAlive() && d.owner.world == d.world) {
                d.owner.requestTeleport(d.base.getX() + 0.5, d.base.getY() + Math.min(6, y + 2), d.base.getZ() + 0.5);
            }
        }
        d.owner.fallDistance = 0;
        Vec3d center = Vec3d.ofBottomCenter(d.base);
        if (d.age % 20 == 0 && d.age <= DOMAIN_TIME) {
            for (Entity e : d.world.getOtherEntities(d.owner, new Box(d.base).expand(DOMAIN_RADIUS),
                    e -> e instanceof LivingEntity && e.isAlive() && e.squaredDistanceTo(center) <= DOMAIN_RADIUS * DOMAIN_RADIUS)) {
                hurt(d.owner, e, DOMAIN_DAMAGE);
            }
        }
        if (d.age < DOMAIN_TIME && d.owner.isAlive() && d.owner.world == d.world) return false;
        restore(d);
        return true;
    }

    private static void restore(Domain d) {
        d.placed.forEach((pos, old) -> d.world.setBlockState(pos, old, 2));
    }

    public static void stop() {
        DOMAINS.forEach(Powers::restore);
        DOMAINS.clear();
        SLASHES.clear();
        STATES.clear();
    }

    /** Whether a grid cell is one of the roughly 30% safe ones. The client uses the same rule. */
    public static boolean safe(int cellX, int cellZ, long seed) {
        return new Random(seed ^ (cellX * 341873128712L + cellZ * 132897987541L)).nextInt(100) < 30;
    }

    private static void grid(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        BlockPos c = player.getBlockPos();
        long seed = RANDOM.nextLong();
        for (int x = -GRID_RADIUS; x <= GRID_RADIUS; x++) {
            for (int z = -GRID_RADIUS; z <= GRID_RADIUS; z++) {
                if (x * x + z * z > GRID_RADIUS * GRID_RADIUS || x * x + z * z < 9) continue;
                if (Math.floorMod(x, CELL) != 0 && Math.floorMod(z, CELL) != 0) continue;
                if (safe(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL), seed)) continue;
                for (int y = -3; y <= 6; y++) cut(player, world, c.add(x, y, z), false);
                if (RANDOM.nextInt(12) == 0) blood(world, Vec3d.ofCenter(c.add(x, 0, z)));
            }
        }
        for (Entity e : world.getOtherEntities(player, new Box(c).expand(GRID_RADIUS), e -> e instanceof LivingEntity && e.isAlive())) {
            int x = e.getBlockX() - c.getX(), z = e.getBlockZ() - c.getZ();
            if (x * x + z * z <= GRID_RADIUS * GRID_RADIUS && !safe(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL), seed)) {
                hurt(player, e, GRID_DAMAGE);
            }
        }
        PacketByteBuf buf = packet(2);
        write(buf, Vec3d.of(c));
        buf.writeLong(seed);
        send(world, player.getPos(), buf);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 1.8f);
    }

    private static void cut(ServerPlayerEntity player, ServerWorld world, BlockPos pos, boolean effect) {
        BlockState state = world.getBlockState(pos);
        float hardness = state.getHardness(world, pos);
        if (state.isAir() || hardness < 0 || hardness > 30 || state.hasBlockEntity()
                || !player.getAbilities().allowModifyWorld || !world.canPlayerModifyAt(player, pos)
                || DOMAINS.stream().anyMatch(d -> d.placed.containsKey(pos))) return;
        if (effect) world.breakBlock(pos, true, player);
        else world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
    }

    private static void hurt(ServerPlayerEntity player, Entity e, float damage) {
        e.timeUntilRegen = 0;
        e.damage(DamageSource.player(player), damage);
        blood((ServerWorld) e.world, e.getBoundingBox().getCenter());
    }

    private static void blood(ServerWorld world, Vec3d p) {
        world.spawnParticles(BLOOD, p.x, p.y, p.z, 30, 0.35, 0.45, 0.35, 0);
    }

    private static void sound(ServerPlayerEntity player, SoundEvent event, float pitch) {
        player.world.playSound(null, player.getX(), player.getY(), player.getZ(), event, SoundCategory.PLAYERS, 1f, pitch);
    }

    private static void pose(ServerPlayerEntity player, int type, int ticks, float side, float up) {
        PacketByteBuf buf = packet(4);
        buf.writeInt(player.getId());
        buf.writeInt(type);
        buf.writeInt(ticks);
        buf.writeFloat(side);
        buf.writeFloat(up);
        send((ServerWorld) player.world, player.getPos(), buf);
    }

    private static PacketByteBuf packet(int type) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(type);
        return buf;
    }

    private static void write(PacketByteBuf buf, Vec3d v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static void send(ServerWorld world, Vec3d at, PacketByteBuf buf) {
        for (ServerPlayerEntity p : PlayerLookup.around(world, at, 96)) {
            ServerPlayNetworking.send(p, OwlKing.FX, PacketByteBufs.copy(buf));
        }
    }
}
