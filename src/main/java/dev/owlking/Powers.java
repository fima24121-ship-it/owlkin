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
    public static final int SLASH = 0, DOMAIN = 1, GRID = 2, WORLD = 3, HOLE = 4;
    private static final float SLASH_DAMAGE = 50, DOMAIN_DAMAGE = 30, GRID_DAMAGE = 150;
    private static final int MAX_CHARGES = 10, RECHARGE = 30, DOMAIN_TIME = 210, CUTSCENE = 50, COOLDOWN = 200;
    private static final int DOMAIN_RADIUS = 40, GRID_RADIUS = 30, CELL = 5;
    private static final DustParticleEffect BLOOD = new DustParticleEffect(new Vec3f(0.6f, 0f, 0f), 1.8f);
    private static final Random RANDOM = new Random();

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final List<Slash> SLASHES = new ArrayList<>();
    private static final List<Domain> DOMAINS = new ArrayList<>();
    private static final List<WorldCut> CUTS = new ArrayList<>();
    private static final List<Bleed> BLEEDS = new ArrayList<>();
    private static int nextId;

    private static class WorldCut {
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d start, dir;
        int distance;
        boolean heart;
        final Set<Integer> hit = new HashSet<>();
    }

    private static class Bleed {
        ServerWorld world;
        Entity entity;
        int ticks = 80;
    }

    static class State {
        int charges = MAX_CHARGES, recharge, delay, domainCd, gridCd, gridWindup, worldCd, holeCd;
        boolean hadHeart, flightGiven, wasFlying;
        boolean dirty = true;
    }

    private static class Slash {
        int id = nextId++, age;
        ServerPlayerEntity owner;
        ServerWorld world;
        Vec3d pos, dir, aim;
        Entity target;
        float roll;
        boolean heart;
        int pierced;
    }

    private static class Domain {
        ServerPlayerEntity owner;
        ServerWorld world;
        BlockPos base;
        Vec3d forward;
        int age;
        boolean heart;
        final Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
    }

    public static void cast(ServerPlayerEntity player, int skill) {
        if (!player.isAlive() || player.isSpectator() || !OwlKing.hasPower(player)) return;
        State state = STATES.computeIfAbsent(player.getUuid(), id -> new State());
        if (state.gridWindup > 0 || Heart.isHole(player)) return;
        boolean heart = OwlKing.hasHeart(player);
        int cd = heart ? 3 : 1; // the heart makes every cooldown three times shorter
        if (skill == HOLE) {
            if (!heart) say(player, "Нужно сердце совы");
            else if (state.holeCd > 0) say(player, "Чёрная дыра: перезарядка " + (state.holeCd / 20 + 1) + "с");
            else {
                state.holeCd = 600 + 1800 / cd;
                Heart.openHole(player);
            }
            return;
        }
        if (skill == WORLD) {
            if (state.worldCd > 0) say(player, "Мировой разрез: перезарядка " + (state.worldCd / 20 + 1) + "с");
            else if (state.charges < MAX_CHARGES) say(player, "Нужно 10/10 зарядов, сейчас " + state.charges);
            else {
                state.charges = 0;
                state.worldCd = 600 / cd;
                state.dirty = true;
                worldCut(player);
            }
            return;
        }
        if (skill == GRID && state.gridCd > 0) say(player, "Клеточный разрез: перезарядка " + (state.gridCd / 20 + 1) + "с");
        if (skill == SLASH && state.charges > 0 && state.delay == 0) {
            state.charges--;
            state.delay = 3;
            state.dirty = true;
            slash(player);
        } else if (skill == DOMAIN && state.domainCd == 0 && DOMAINS.stream().noneMatch(d -> d.owner == player || d.base.isWithinDistance(player.getBlockPos(), 90))) {
            state.domainCd = DOMAIN_TIME + COOLDOWN / cd;
            state.dirty = true;
            domain(player);
        } else if (skill == GRID && state.gridCd == 0) {
            state.gridCd = COOLDOWN / cd + 40;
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
        s.heart = OwlKing.hasHeart(player);
        s.world = world;
        s.aim = aim;
        s.target = target;
        s.pos = eye.add(look.multiply(1.2)).add(right.multiply(side)).add(0, up - 0.2, 0);
        s.dir = look.add(right.multiply(side * 0.5)).add(0, up * 0.4, 0).normalize();
        s.roll = RANDOM.nextFloat() * 360;
        SLASHES.add(s);
        float[][] swings = {{-1.3f, 0}, {1.3f, 0}, {-0.8f, 0.9f}, {0.8f, -0.7f}, {0, 1.1f}};
        float[] swing = swings[RANDOM.nextInt(swings.length)];
        pose(player, 1, 7, swing[0], swing[1]);
        if (OwlKing.hasHeart(player) || RANDOM.nextInt(3) == 0) impact(player, 2);
        sound(player, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f);
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            Heart.tickPlayer(p, STATES.computeIfAbsent(p.getUuid(), id -> new State()));
        }
        Heart.tick();
        for (Map.Entry<UUID, State> entry : STATES.entrySet()) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            State s = entry.getValue();
            if (s.delay > 0) s.delay--;
            if (s.holeCd > 0) s.holeCd--;
            if (s.domainCd > 0 && --s.domainCd % 20 == 0) s.dirty = true;
            if (s.gridCd > 0 && --s.gridCd % 20 == 0) s.dirty = true;
            if (s.charges < MAX_CHARGES && ++s.recharge >= (player != null && OwlKing.hasHeart(player) ? RECHARGE / 3 : RECHARGE)) {
                s.recharge = 0;
                s.charges++;
                s.dirty = true;
            }
            if (s.worldCd > 0 && --s.worldCd % 20 == 0) s.dirty = true;
            if (s.gridWindup > 0 && --s.gridWindup == 0 && player != null && player.isAlive()) grid(player);
            if (s.dirty && player != null) {
                PacketByteBuf buf = packet(3);
                buf.writeInt(s.charges);
                buf.writeInt(s.domainCd / 20);
                buf.writeInt(s.gridCd / 20);
                buf.writeInt(s.worldCd / 20);
                ServerPlayNetworking.send(player, OwlKing.FX, buf);
                s.dirty = false;
            }
        }
        SLASHES.removeIf(Powers::move);
        DOMAINS.removeIf(Powers::run);
        CUTS.removeIf(Powers::advance);
        BLEEDS.removeIf(b -> {
            Vec3d p = b.entity.getPos().add(0, b.entity.getHeight() / 2, 0); // stays on the body even after death
            b.world.spawnParticles(BLOOD, p.x, p.y, p.z, 8, 0.4, 0.6, 0.4, 0);
            return --b.ticks <= 0;
        });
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
            for (Entity e : s.world.getOtherEntities(s.owner, new Box(s.pos, s.pos).expand(s.heart ? 1.8 : 0.9),
                    e -> e instanceof LivingEntity && e.isAlive())) {
                hurt(s.owner, e, s.heart ? SLASH_DAMAGE * 2 : SLASH_DAMAGE);
                done = true;
            }
            if (!s.world.getBlockState(block).getCollisionShape(s.world, block).isEmpty()) {
                cut(s.owner, s.world, block, true);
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
        send(s.world, s.pos, buf);
        return done;
    }

    private static void domain(ServerPlayerEntity player) {
        Domain d = new Domain();
        d.owner = player;
        d.heart = OwlKing.hasHeart(player);
        d.world = (ServerWorld) player.world;
        d.base = player.getBlockPos();
        Direction face = player.getHorizontalFacing();
        d.forward = new Vec3d(face.getOffsetX(), 0, face.getOffsetZ());
        clear(d, player);
        // The skull is a client model; invisible barriers hold the caster inside its beak.
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                BlockPos pos = d.base.add(x, 1, z);
                BlockState old = d.world.getBlockState(pos);
                if (old.getMaterial().isReplaceable() && !old.hasBlockEntity()) {
                    d.placed.putIfAbsent(pos, old);
                    d.world.setBlockState(pos, Blocks.BARRIER.getDefaultState(), 2);
                }
            }
        }
        player.requestTeleport(d.base.getX() + 0.5, d.base.getY() + 2, d.base.getZ() + 0.5);
        DOMAINS.add(d);
        pose(player, 2, CUTSCENE + 10, 0, 0);
        PacketByteBuf buf = packet(1);
        write(buf, Vec3d.ofBottomCenter(d.base));
        buf.writeInt(DOMAIN_TIME);
        buf.writeFloat(player.getHorizontalFacing().asRotation());
        buf.writeBoolean(d.heart);
        send(d.world, player.getPos(), buf);
        // Everyone caught inside (and the caster) watches the cutscene.
        for (ServerPlayerEntity p : PlayerLookup.around(d.world, player.getPos(), DOMAIN_RADIUS)) {
            PacketByteBuf scene = packet(6);
            scene.writeInt(player.getId());
            scene.writeInt(CUTSCENE);
            ServerPlayNetworking.send(p, OwlKing.FX, scene);
        }
        sound(player, SoundEvents.ENTITY_WITHER_SPAWN, 0.7f);
        impact(player, 6);
    }

    private static boolean run(Domain d) {
        d.age++;
        d.owner.fallDistance = 0;
        Vec3d center = Vec3d.ofBottomCenter(d.base);
        if (d.age >= CUTSCENE + 10 && (d.age - CUTSCENE - 10) % 20 == 0) {
            for (Entity e : d.world.getOtherEntities(d.owner, new Box(d.base).expand(DOMAIN_RADIUS),
                    e -> e instanceof LivingEntity && e.isAlive() && e.squaredDistanceTo(center) <= DOMAIN_RADIUS * DOMAIN_RADIUS)) {
                hurt(d.owner, e, d.heart ? DOMAIN_DAMAGE * 2 : DOMAIN_DAMAGE);
            }
        }
        if (d.age < DOMAIN_TIME && d.owner.isAlive() && d.owner.world == d.world) return false;
        restore(d);
        return true;
    }

    private static void worldCut(ServerPlayerEntity player) {
        WorldCut c = new WorldCut();
        c.owner = player;
        c.heart = OwlKing.hasHeart(player);
        c.world = (ServerWorld) player.world;
        c.dir = Vec3d.fromPolar(0, player.getYaw());
        c.start = player.getPos().add(c.dir.multiply(2));
        CUTS.add(c);
        pose(player, 1, 20, 1.5f, 0.8f);
        PacketByteBuf buf = packet(5);
        write(buf, c.start);
        write(buf, c.dir);
        send(c.world, player.getPos(), buf);
        sound(player, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f);
        sound(player, SoundEvents.ENTITY_GENERIC_EXPLODE, 0.6f);
        impact(player, 8);
        PacketByteBuf rain = packet(9);
        rain.writeInt(300);
        send(c.world, player.getPos(), rain);
    }

    /** Three blocks of the world cut per tick: 60 long, 4-6 wide, 30 up and 5-7 down. */
    private static boolean advance(WorldCut c) {
        Vec3d side = new Vec3d(-c.dir.z, 0, c.dir.x);
        for (int step = 0; step < 3 && c.distance < 60; step++, c.distance++) {
            double bulge = Math.sin(Math.PI * c.distance / 60.0);
            double half = 2 + bulge;
            int depth = 5 + (int) Math.round(2 * bulge);
            Vec3d mid = c.start.add(c.dir.multiply(c.distance));
            List<BlockState> debris = new ArrayList<>();
            for (double r = -half; r <= half; r += 0.7) {
                Vec3d p = mid.add(side.multiply(r));
                for (int y = -depth; y <= 30; y++) {
                    BlockState gone = erase(c, new BlockPos(p.x, p.y + y, p.z));
                    if (gone != null && y < 0 && debris.size() < 20) debris.add(gone);
                }
            }
            for (int sign = -1; sign <= 1; sign += 2) {
                // Earthquake-like cracks running outwards and into the walls.
                if (RANDOM.nextInt(4) == 0) {
                    Vec3d p = mid.add(side.multiply(sign * half));
                    for (int i = 0, length = 3 + RANDOM.nextInt(6); i < length; i++) {
                        p = p.add(side.multiply(sign)).add(c.dir.multiply(RANDOM.nextInt(3) - 1));
                        for (int y = 0; y > -3 + i / 3; y--) erase(c, new BlockPos(p.x, p.y + y - 1, p.z));
                    }
                }
                for (int i = 0; i < 3; i++) {
                    Vec3d p = mid.add(side.multiply(sign * (half + RANDOM.nextDouble() * 1.5)));
                    erase(c, new BlockPos(p.x, p.y - 1 - RANDOM.nextInt(depth), p.z));
                }
                // Small heaps of the broken blocks beside the trench.
                if (!debris.isEmpty() && RANDOM.nextInt(2) == 0) {
                    Vec3d p = mid.add(side.multiply(sign * (half + 1.5 + RANDOM.nextInt(3))));
                    BlockPos pos = new BlockPos(p.x, p.y + 3, p.z);
                    for (int i = 0; i < 6 && c.world.getBlockState(pos.down()).isAir(); i++) pos = pos.down();
                    for (int i = 0, height = 1 + RANDOM.nextInt(2); i < height; i++) {
                        if (c.world.getBlockState(pos.up(i)).isAir() && c.world.canPlayerModifyAt(c.owner, pos.up(i))) {
                            c.world.setBlockState(pos.up(i), debris.get(RANDOM.nextInt(debris.size())), 2);
                        }
                    }
                }
            }
            Box box = new Box(mid, mid).expand(half + 1, 0, half + 1).stretch(0, 30, 0).stretch(0, -depth, 0);
            for (Entity e : c.world.getOtherEntities(c.owner, box, e -> e instanceof LivingEntity && e.isAlive())) {
                if (!c.hit.add(e.getId())) continue;
                Bleed bleed = new Bleed();
                bleed.world = c.world;
                bleed.entity = e;
                BLEEDS.add(bleed);
                hurt(c.owner, e, c.heart ? 10000 : 1000);
            }
            blood(c.world, mid);
        }
        return c.distance >= 60;
    }

    private static BlockState erase(WorldCut c, BlockPos pos) {
        BlockState state = c.world.getBlockState(pos);
        if (state.isAir() || state.getHardness(c.world, pos) < 0 || state.hasBlockEntity()
                || !c.owner.getAbilities().allowModifyWorld || !c.world.canPlayerModifyAt(c.owner, pos)) return null;
        c.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 2);
        return state;
    }

    static void impact(ServerPlayerEntity player, int ticks) {
        PacketByteBuf buf = packet(7);
        buf.writeInt(ticks);
        ServerPlayNetworking.send(player, OwlKing.FX, buf);
    }

    static void say(ServerPlayerEntity player, String text) {
        player.sendMessage(new LiteralText(text), true);
    }

    /** Removes trees, hills and builds inside the dome until the domain ends. Chests and bedrock stay. */
    private static void clear(Domain d, ServerPlayerEntity player) {
        if (!player.getAbilities().allowModifyWorld) return;
        int radius = DOMAIN_RADIUS;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = 0; y < radius; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z > radius * radius) continue;
                    pos.set(d.base.getX() + x, d.base.getY() + y, d.base.getZ() + z);
                    BlockState state = d.world.getBlockState(pos);
                    if (state.isAir() || state.getHardness(d.world, pos) < 0 || state.hasBlockEntity()
                            || !d.world.canPlayerModifyAt(player, pos)) continue;
                    d.placed.put(pos.toImmutable(), state);
                    // 2 | 16: tell clients, but no neighbour updates (nothing pops off or starts flowing)
                    d.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 18);
                }
            }
        }
    }

    /** Brings everything back at once. Blocks that would end up inside someone break instead. */
    private static void restore(Domain d) {
        List<Entity> inside = d.world.getOtherEntities(null, new Box(d.base).expand(DOMAIN_RADIUS + 1),
            e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator());
        d.placed.forEach((pos, old) -> {
            if (d.world.getBlockState(pos).hasBlockEntity()) return; // keep a chest placed meanwhile
            Box block = new Box(pos);
            if (!old.getCollisionShape(d.world, pos).isEmpty()
                    && inside.stream().anyMatch(e -> e.getBoundingBox().intersects(block))) {
                d.world.setBlockState(pos, Blocks.AIR.getDefaultState(), 18);
                Block.dropStacks(old, d.world, pos);
            } else {
                d.world.setBlockState(pos, old, 18);
            }
        });
    }

    public static void stop() {
        DOMAINS.forEach(Powers::restore);
        DOMAINS.clear();
        SLASHES.clear();
        Heart.stop();
        CUTS.clear();
        BLEEDS.clear();
        STATES.clear();
    }

    /** Whether a grid cell is one of the roughly 30% safe ones. The client uses the same rule. */
    public static boolean safe(int cellX, int cellZ, long seed) {
        return new Random(seed ^ (cellX * 341873128712L + cellZ * 132897987541L)).nextInt(100) < 30;
    }

    private static void grid(ServerPlayerEntity player) {
        ServerWorld world = (ServerWorld) player.world;
        impact(player, 8);
        if (OwlKing.hasHeart(player)) Heart.wipe(player);
        BlockPos c = player.getBlockPos();
        long seed = RANDOM.nextLong();
        for (int x = -GRID_RADIUS; x <= GRID_RADIUS; x++) {
            for (int z = -GRID_RADIUS; z <= GRID_RADIUS; z++) {
                if (x * x + z * z > GRID_RADIUS * GRID_RADIUS || x * x + z * z < 9) continue;
                if (Math.floorMod(x, CELL) != 0 && Math.floorMod(z, CELL) != 0) continue;
                if (safe(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL), seed) || OwlKing.hasHeart(player)) continue;
                for (int y = -3; y <= 6; y++) cut(player, world, c.add(x, y, z), false);
                if (RANDOM.nextInt(12) == 0) blood(world, Vec3d.ofCenter(c.add(x, 0, z)));
            }
        }
        for (Entity e : world.getOtherEntities(player, new Box(c).expand(GRID_RADIUS), e -> e instanceof LivingEntity && e.isAlive())) {
            int x = e.getBlockX() - c.getX(), z = e.getBlockZ() - c.getZ();
            boolean heart = OwlKing.hasHeart(player); // with the heart there are no safe cells
            if (x * x + z * z <= GRID_RADIUS * GRID_RADIUS && (heart || !safe(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL), seed))) {
                hurt(player, e, heart ? 2000 : GRID_DAMAGE);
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

    static void hurt(ServerPlayerEntity player, Entity e, float damage) {
        e.timeUntilRegen = 0;
        e.damage(DamageSource.player(player), damage);
        blood((ServerWorld) e.world, e.getBoundingBox().getCenter());
    }

    static void blood(ServerWorld world, Vec3d p) {
        world.spawnParticles(BLOOD, p.x, p.y, p.z, 30, 0.35, 0.45, 0.35, 0);
    }

    static void sound(ServerPlayerEntity player, SoundEvent event, float pitch) {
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

    static void send(ServerWorld world, Vec3d at, PacketByteBuf buf) {
        for (ServerPlayerEntity p : PlayerLookup.around(world, at, 96)) {
            ServerPlayNetworking.send(p, OwlKing.FX, PacketByteBufs.copy(buf));
        }
    }
}
