package dev.owlking;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;

import java.util.*;

/** Client state and everything drawn in the world. All cuts are red neon. */
public final class Effects {
    private static final Identifier WHITE = new Identifier("owlking", "textures/entity/white.png");
    private static final Random RANDOM = new Random();

    public static int charges = 10, domainTicks, gridTicks, sceneTicks, sceneCaster, rainTicks, holeTicks, holeTotal,
        holeOwner, shockTicks, cutTicks, rageTicks, rageCaster;
    private static long gridSeed;
    public static final int[] cooldowns = new int[7];
    public static float domainYaw;
    public static boolean domainHeart, gridHeart;
    public static int domainRadius = 35, gridRadius = 30;
    public static Vec3d domain = Vec3d.ZERO, grid = Vec3d.ZERO, hole = Vec3d.ZERO, shock = Vec3d.ZERO;
    private static Vec3d cutStart = Vec3d.ZERO, cutDir = Vec3d.ZERO;

    public static class Pose {
        public int type, ticks, duration;
        public float side, up;
    }

    private static class Blade {
        Vec3d pos, prev, dir;
        float roll;
        int life;
        boolean heart;
        int style;
    }

    private static class Sweep {
        Vec3d origin, dir, side;
        float[] lengths;
        int life = 14;
    }

    private static class Line {
        boolean flat;
        Vec3d from, to;
        int life = 16;
    }

    private static class Storm {
        int caster, life = 40;
        boolean heart;
        final List<Integer> targets = new ArrayList<>();
    }

    private static class Scar {
        Vec3d sky;
        List<Vec3d> points = new ArrayList<>();
        int age;
    }

    public static final Map<Integer, Pose> POSES = new HashMap<>();
    private static final Map<Integer, Blade> BLADES = new HashMap<>();
    private static final List<Line> LINES = new ArrayList<>();
    private static final List<Storm> STORMS = new ArrayList<>();
    private static final List<Scar> SCARS = new ArrayList<>();
    private static final List<Sweep> SWEEPS = new ArrayList<>();
    private static final Map<Integer, float[]> LEAN = new HashMap<>();

    public static float lean(PlayerEntity player, float tickDelta) {
        float[] l = LEAN.get(player.getId());
        return l == null ? 0 : MathHelper.lerp(tickDelta, l[0], l[1]);
    }

    public static void receive(PacketByteBuf buf) {
        int type = buf.readInt();
        if (type == 0) {
            int id = buf.readInt();
            Vec3d pos = read(buf), dir = read(buf);
            float roll = buf.readFloat();
            boolean done = buf.readBoolean();
            Blade blade = BLADES.computeIfAbsent(id, k -> new Blade());
            blade.heart = buf.readBoolean();
            blade.style = buf.readInt();
            blade.prev = blade.pos == null ? pos.subtract(dir.multiply(2)) : blade.pos;
            blade.pos = pos;
            blade.dir = dir;
            blade.roll = roll;
            blade.life = done ? 3 : 10;
        } else if (type == 1) {
            domain = read(buf);
            domainTicks = buf.readInt();
            domainYaw = buf.readFloat();
            domainHeart = buf.readBoolean();
            domainRadius = buf.readInt();
        } else if (type == 2) {
            grid = read(buf);
            gridHeart = buf.readBoolean();
            gridRadius = buf.readInt();
            gridSeed = buf.readLong();
            gridTicks = 30;
        } else if (type == 3) {
            charges = buf.readInt();
            for (int i = 0; i < cooldowns.length; i++) cooldowns[i] = buf.readInt();
        } else if (type == 4) {
            int entity = buf.readInt();
            Pose pose = new Pose();
            pose.type = buf.readInt();
            pose.ticks = buf.readInt();
            pose.duration = pose.ticks;
            pose.side = buf.readFloat();
            pose.up = buf.readFloat();
            POSES.put(entity, pose);
        } else if (type == 5) {
            cutStart = read(buf);
            cutDir = read(buf);
            buf.readInt();
            cutTicks = 30;
        } else if (type == 6) {
            sceneCaster = buf.readInt();
            sceneTicks = buf.readInt();
            HeartFx.transforming = false;
        } else if (type == 7) {
            HeartFx.impactTicks = buf.readInt();
        } else if (type == 8) {
            sceneCaster = buf.readInt();
            sceneTicks = buf.readInt();
            HeartFx.transforming = true;
        } else if (type == 9) {
            rainTicks = buf.readInt();
        } else if (type == 10) {
            hole = read(buf);
            holeTicks = holeTotal = buf.readInt();
            holeOwner = buf.readInt();
            rainTicks = holeTicks;
        } else if (type == 11) {
            shock = read(buf);
            shockTicks = 80;
            holeTicks = 0;
            HeartFx.nova = 90;
        } else if (type == 12) {
            Line line = new Line();
            line.from = read(buf);
            line.to = read(buf);
            LINES.add(line);
        } else if (type == 13) {
            Storm storm = new Storm();
            storm.caster = buf.readInt();
            storm.heart = buf.readBoolean();
            for (int i = 0, n = buf.readInt(); i < n; i++) storm.targets.add(buf.readInt());
            STORMS.add(storm);
        } else if (type == 18) {
            Sweep sweep = new Sweep();
            sweep.origin = read(buf);
            sweep.dir = read(buf);
            sweep.side = read(buf);
            sweep.lengths = new float[buf.readInt()];
            for (int i = 0; i < sweep.lengths.length; i++) sweep.lengths[i] = buf.readFloat();
            SWEEPS.add(sweep);
        } else if (type == 17) {
            Line line = new Line();
            line.flat = true;
            line.life = 10;
            line.from = read(buf);
            line.to = read(buf);
            LINES.add(line);
        } else if (type == 15) {
            rageCaster = buf.readInt();
            rageTicks = buf.readInt();
        } else if (type == 14) {
            Scar scar = new Scar();
            scar.sky = read(buf);
            for (int i = 0, n = buf.readInt(); i < n; i++) scar.points.add(read(buf));
            SCARS.add(scar);
        }
    }

    private static Vec3d read(PacketByteBuf buf) {
        return new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void tick(MinecraftClient client) {
        if (client.world == null) {
            BLADES.clear();
            POSES.clear();
            LINES.clear();
            SWEEPS.clear();
            STORMS.clear();
            SCARS.clear();
            LEAN.clear();
            domainTicks = gridTicks = sceneTicks = cutTicks = rainTicks = holeTicks = shockTicks = rageTicks = 0;
            HeartFx.reset(client);
            return;
        }
        if (domainTicks > 0) domainTicks--;
        if (gridTicks > 0) gridTicks--;
        if (sceneTicks > 0) sceneTicks--;
        if (cutTicks > 0) cutTicks--;
        if (rainTicks > 0) rainTicks--;
        if (holeTicks > 0) holeTicks--;
        if (shockTicks > 0) shockTicks--;
        if (rageTicks > 0) rageTicks--;
        BLADES.values().removeIf(b -> --b.life <= 0);
        POSES.values().removeIf(p -> --p.ticks <= 0);
        LINES.removeIf(l -> --l.life <= 0);
        SWEEPS.removeIf(s -> --s.life <= 0);
        STORMS.removeIf(s -> --s.life <= 0);
        SCARS.removeIf(s -> ++s.age > 400);

        DustParticleEffect red = new DustParticleEffect(new Vec3f(0.9f, 0.02f, 0.05f), 1.2f);
        for (PlayerEntity p : client.world.getPlayers()) {
            float[] l = LEAN.computeIfAbsent(p.getId(), k -> new float[2]);
            Vec3d moved = new Vec3d(p.getX() - p.prevX, 0, p.getZ() - p.prevZ);
            float target = (float) MathHelper.clamp(moved.dotProduct(Vec3d.fromPolar(0, p.bodyYaw)) * 2.2, -1, 1);
            l[0] = l[1];
            l[1] += (target - l[1]) * 0.15f; // smooth, like inertia

            if (!p.getEquippedStack(EquipmentSlot.HEAD).isOf(OwlKing.SKULL) || p.isInvisible()) continue;
            boolean heart = OwlKing.hasHeart(p);
            if (heart && (p.age % 16 == 0 || p.age % 16 == 3)) {
                client.world.playSound(p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_NOTE_BLOCK_BASEDRUM,
                    p.getSoundCategory(), 0.6f, 0.5f, false);
            }
            if (p == client.player && client.options.getPerspective().isFirstPerson()) continue;
            for (int i = 0; i < (heart ? 4 : 1); i++) {
                client.world.addParticle(red, p.getX() + RANDOM.nextGaussian() * 0.45, p.getY() + RANDOM.nextDouble() * 2,
                    p.getZ() + RANDOM.nextGaussian() * 0.45, 0, 0, 0);
            }
        }
    }

    static RenderLayer darkLayer() {
        return RenderLayer.getEntityTranslucent(WHITE);
    }

    public static void render(WorldRenderContext context) {
        if (context.consumers() == null) return;
        MatrixStack matrices = context.matrixStack();
        Vec3d camera = context.camera().getPos();
        float delta = context.tickDelta();
        matrices.push();
        matrices.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        float time = context.world().getTime() + delta;

        if (domainTicks > 0) {
            float rise = Math.min(1f, (210 - domainTicks + delta) / 30f);
            DomainModel.render(context, matrices, domain, domainYaw, domainHeart, domainRadius, rise);
        }

        // Dark, normally blended layers come first: each getBuffer call closes the previous one.
        if (domainTicks > 0 || holeTicks > 0) {
            VertexConsumer dark = context.consumers().getBuffer(darkLayer());
            if (domainTicks > 0) {
                for (int i = 0; i < 32; i++) {
                    for (int j = 0; j < 8; j++) {
                        soft(dark, m, n, dome(i, j), dome(i + 1, j), dome(i + 1, j + 1), dome(i, j + 1), 12, 0, 4, 150);
                    }
                }
            }
            if (holeTicks > 0) holeSolid(context, dark, m, n, time);
        }

        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());
        for (Blade b : BLADES.values()) {
            Vec3d pos = b.prev.lerp(b.pos, delta);
            double size = b.style > 0 ? 0.45 : b.heart ? 2 : 1;
            boolean red = b.style == 2;
            int gb = red ? 25 : 255;
            crescent(glow, m, pos, b.dir, b.roll, 1.5 * size, 0.14, 255, gb, gb, 235);
            crescent(glow, m, pos, b.dir, b.roll, 1.75 * size, 0.32, red ? 200 : 210, red ? 0 : 220, red ? 10 : 255, 90);
            crescent(glow, m, pos.subtract(b.dir.multiply(0.8)), b.dir, b.roll - 12, 1.2 * size, 0.08, 255, red ? 20 : 235, red ? 20 : 255, 80);
        }
        for (Line line : LINES) {
            if (line.flat) {
                int a = line.life * 22;
                beam(glow, m, line.from, line.to, 0.06, 255, 255, 255, a);
                beam(glow, m, line.from, line.to, 0.22, 235, 240, 255, a / 3);
            } else instantWall(glow, m, line);
        }
        for (Sweep s : SWEEPS) sweep(glow, m, s);
        for (Storm s : STORMS) storm(context, glow, m, s, time, delta);
        for (Scar s : SCARS) scar(glow, m, s);
        auras(context, glow, m, time);
        if (rageTicks > 0) rage(context, glow, m, time);
        if (domainTicks > 0) domainGlow(glow, m, time);
        if (gridTicks > 0) squares(glow, m);
        if (cutTicks > 0) worldSlash(glow, m, delta);
        if (holeTicks > 0) holeGlow(glow, m, time);
        if (shockTicks > 0) shockwave(glow, m, delta);
        if (rainTicks > 0) rain(glow, m, camera, time);
        matrices.pop();
    }

    private static void auras(WorldRenderContext context, VertexConsumer glow, Matrix4f m, float time) {
        MinecraftClient client = MinecraftClient.getInstance();
        for (PlayerEntity p : context.world().getPlayers()) {
            if (!p.getEquippedStack(EquipmentSlot.HEAD).isOf(OwlKing.SKULL) || p.isInvisible()) continue;
            if (p == client.player && client.options.getPerspective().isFirstPerson()) continue;
            Vec3d at = p.getLerpedPos(context.tickDelta());
            boolean heart = OwlKing.hasHeart(p);
            flames(glow, m, at, heart ? 0.75 : 0.55, heart ? 2.8 : 1.3, heart ? 26 : 12, time, heart ? 120 : 70);
        }
    }

    private static void rage(WorldRenderContext context, VertexConsumer glow, Matrix4f m, float time) {
        Entity owl = context.world().getEntityById(rageCaster);
        if (owl == null) return;
        Vec3d at = owl.getLerpedPos(context.tickDelta());
        flames(glow, m, at, 1.6, 5, 30, time, 160);
        flames(glow, m, at, 4, 2, 40, time * 1.3f, 90);
        Random random = new Random((long) (time / 2));
        for (int bolt = 0; bolt < 7; bolt++) { // red and white lightning
            Vec3d last = at.add(0, 1, 0);
            double a = random.nextDouble() * Math.PI * 2;
            for (int i = 1; i <= 6; i++) {
                Vec3d next = at.add(Math.cos(a) * i * 2.5 + random.nextGaussian(), 1 + random.nextGaussian() * 1.5,
                    Math.sin(a) * i * 2.5 + random.nextGaussian());
                beam(glow, m, last, next, 0.1, 255, bolt % 2 == 0 ? 255 : 20, bolt % 2 == 0 ? 255 : 40, 230);
                last = next;
            }
        }
    }

    /** Tongues of red fire on a circle. */
    private static void flames(VertexConsumer glow, Matrix4f m, Vec3d at, double radius, double height, int count,
                               float time, int alpha) {
        for (int i = 0; i < count; i++) {
            double a = i * Math.PI * 2 / count;
            double h = height * (0.55 + 0.45 * Math.abs(Math.sin(time * 0.27 + i * 2.1)));
            Vec3d base = at.add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
            Vec3d across = new Vec3d(-Math.sin(a), 0, Math.cos(a)).multiply(radius * 0.3);
            Vec3d tip = base.add(Math.sin(time * 0.4 + i) * radius * 0.25, h, Math.cos(time * 0.33 + i) * radius * 0.25);
            quad(glow, m, base.subtract(across), base.add(across), tip, tip, 220, 0, 15, alpha);
            quad(glow, m, base.subtract(across.multiply(0.5)), base.add(across.multiply(0.5)),
                base.lerp(tip, 0.55), base.lerp(tip, 0.55), 255, 110, 30, alpha);
        }
    }

    private static void storm(WorldRenderContext context, VertexConsumer glow, Matrix4f m, Storm s, float time, float delta) {
        Entity caster = context.world().getEntityById(s.caster);
        float age = 40 - s.life + delta;
        for (int id : s.targets) {
            Entity target = context.world().getEntityById(id);
            if (target == null || caster == null) continue;
            Vec3d middle = target.getLerpedPos(delta).add(0, target.getHeight() / 2, 0);
            Vec3d back = caster.getLerpedPos(delta).add(0, 1.3, 0)
                .subtract(Vec3d.fromPolar(0, caster.getYaw()).multiply(0.6));
            for (int i = 0; i < 4; i++) {
                double a = time * 0.55 + i * Math.PI / 2;
                Vec3d orbit = middle.add(Math.cos(a) * 1.5, Math.sin(a * 1.7 + i) * 0.6, Math.sin(a) * 1.5);
                Vec3d pos = back.lerp(orbit, Math.min(1, age / 8));
                Vec3d dir = new Vec3d(-Math.sin(a), 0.1, Math.cos(a)).normalize();
                crescent(glow, m, pos, dir, i * 45 + time * 9, 0.6, 0.07, 255, 30, 50, Math.min(220, s.life * 20));
            }
            if (s.heart) { // one big cut on top of the four small ones
                crescent(glow, m, middle, Vec3d.fromPolar(0, time * 25), 35, 3, 0.35, 255, 20, 40,
                    Math.min(230, s.life * 14));
            }
        }
    }

    private static void scar(VertexConsumer glow, Matrix4f m, Scar s) {
        int alpha = Math.min(230, (400 - s.age) * 3);
        for (int i = 1; i < s.points.size(); i++) {
            beam(glow, m, s.points.get(i - 1), s.points.get(i), 0.14, 255, 0, 30, alpha);
        }
        if (s.age < 8) { // the red lightning that made it
            Random random = new Random(s.points.get(0).hashCode() + s.age / 2);
            Vec3d last = s.sky;
            for (int i = 1; i <= 8; i++) {
                Vec3d next = s.sky.lerp(s.points.get(0), i / 8.0);
                if (i < 8) next = next.add(random.nextGaussian() * 2, random.nextGaussian(), random.nextGaussian() * 2);
                beam(glow, m, last, next, 0.22, 255, 40, 60, 240);
                last = next;
            }
        }
    }

    private static void domainGlow(VertexConsumer glow, Matrix4f m, float time) {
        int r = domainRadius;
        Vec3d forward = Vec3d.fromPolar(0, domainYaw), side = Vec3d.fromPolar(0, domainYaw + 90);
        for (int i = 0; i < 24; i++) { // soft light in the middle
            quad(glow, m, domain.add(0, 0.06, 0), ring(i * 4 / 3.0, 6, 0.06), ring((i + 1) * 4 / 3.0, 6, 0.06),
                domain.add(0, 0.06, 0), 255, 40, 40, 35);
        }
        for (int ring = 1; ring <= 5; ring++) { // ripples on the red floor
            double radius = (time * 0.4 + ring * r / 5.0) % r;
            for (int i = 0; i < 48; i++) {
                beam(glow, m, ring(i * 2 / 3.0, radius, 0.05), ring((i + 1) * 2 / 3.0, radius, 0.05), 0.07, 190, 0, 15, 90);
            }
        }
        Random random = new Random((long) (time / 2));
        for (int i = 0; i < 260; i++) {
            boolean shell = i < 80;
            double a = random.nextDouble() * Math.PI * 2;
            double y = shell ? random.nextDouble() * r * 0.6 : 0.5 + random.nextDouble() * 18;
            double radius = shell ? r * Math.cos(Math.asin(y / r)) : 4 + random.nextDouble() * Math.min(r - 6, 45);
            Vec3d p = domain.add(Math.cos(a) * radius, y, Math.sin(a) * radius);
            Vec3d d = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.6, random.nextGaussian()).normalize();
            double length = 2 + random.nextDouble() * 3;
            beam(glow, m, p.subtract(d.multiply(length)), p.add(d.multiply(length)), 0.045, 255, 255, 255, 225);
        }
        // the big fire behind the skull, and small ones on the side skulls
        flames(glow, m, domain.add(forward.multiply(-2.4)).add(0, 4.5, 0), 2.6, 5.5, 28, time, 110);
        for (int s = -1; s <= 1; s += 2) {
            flames(glow, m, domain.add(side.multiply(s * 2.8)).add(0, 6.2, 0), 0.35, 1.2, 8, time, 130);
            if (domainHeart) {
                flames(glow, m, domain.add(side.multiply(s * 11)).add(forward.multiply(-2)).add(0, 4.5, 0), 1.2, 2.5, 14, time, 120);
                for (int i = 0; i < 4; i++) {
                    Vec3d at = domain.add(side.multiply(s * 11)).add(0, 3 + Math.sin(time * 0.3 + i), 0);
                    crescent(glow, m, at.add(forward.multiply((time * 0.8 + i * 5) % 20)), forward, i * 45 + time * 12,
                        1, 0.08, 255, 255, 255, 200);
                }
                Vec3d eye = domain.add(side.multiply(s * 2.8)).add(forward.multiply(-1.2)).add(0, 3.6, 0);
                beam(glow, m, eye, eye.add(forward.multiply(0.5)).add(0, -3.2, 0), 0.09, 255, 10, 40, 255);
                Vec3d drop = eye.add(forward.multiply(0.3)).add(0, -((time * 0.12) % 3), 0);
                beam(glow, m, drop, drop.add(0, -0.5, 0), 0.16, 255, 80, 100, 255);
            }
        }
        Vec3d mouth = domain.add(forward.multiply(2.9));
        for (int i = 0; i < 24; i++) { // waterfall from the beak
            Vec3d x = side.multiply((i - 12) * 0.08);
            Vec3d top = mouth.add(x).add(0, 2.1, 0), bottom = mouth.add(x.multiply(1.8)).add(forward.multiply(0.8));
            beam(glow, m, top, bottom, 0.05, 130, 0, 12, 160);
            Vec3d p = top.lerp(bottom, (time * 0.09 + i * 0.37) % 1);
            beam(glow, m, p, p.lerp(bottom, 0.25), 0.04, 255, 120, 120, 230);
        }
    }

    private static void squares(VertexConsumer glow, Matrix4f m) {
        int alpha = Math.min(230, gridTicks * 12), r = gridRadius;
        for (int x = -r; x < r; x++) {
            for (int z = -r; z < r; z++) {
                if (!Powers.dangerous(Math.floorDiv(x, 5), Math.floorDiv(z, 5), gridSeed)) continue;
                for (double y = 0.15; y < 6; y += 2.8) {
                    Vec3d a = grid.add(x, y, z);
                    if (Math.floorMod(x, 5) == 0) beam(glow, m, a, a.add(0, 0, 1), 0.05, 255, 255, 255, alpha);
                    if (Math.floorMod(z, 5) == 0) beam(glow, m, a, a.add(1, 0, 0), 0.05, 255, 255, 255, alpha);
                }
            }
        }
    }

    /** The right click line: one wide horizontal white line that has just flown through the air. */
    private static void sweep(VertexConsumer glow, Matrix4f m, Sweep s) {
        int alpha = Math.min(245, s.life * 20);
        int half = s.lengths.length / 2;
        Vec3d lastStart = null, lastEnd = null;
        for (int i = 0; i < s.lengths.length; i++) {
            Vec3d start = s.origin.add(s.side.multiply(i - half)).add(s.dir.multiply(1.5));
            Vec3d end = s.origin.add(s.side.multiply(i - half)).add(s.dir.multiply(s.lengths[i]));
            if (lastEnd != null) {
                quad(glow, m, lastStart, start, end, lastEnd, 235, 240, 255, alpha / 5); // faint sheet of the flight
                beam(glow, m, lastEnd, end, 0.1, 255, 255, 255, alpha); // the line itself, hugging what it hit
                beam(glow, m, lastEnd, end, 0.35, 235, 240, 255, alpha / 3);
            }
            if (i % 5 == 0) beam(glow, m, start, end, 0.03, 255, 255, 255, alpha / 2); // streaks of its path
            lastStart = start;
            lastEnd = end;
        }
        beam(glow, m, s.origin.add(s.side.multiply(-half)), s.origin.add(s.side.multiply(half)), 0.08, 255, 255, 255, alpha);
    }

    /** The world cut: a huge white blade into the sky that runs forward and fades in 1.5 s. */
    private static void worldSlash(VertexConsumer glow, Matrix4f m, float delta) {
        float age = 30 - cutTicks + delta;
        double length = Math.min(100, age * 10);
        int alpha = (int) MathHelper.clamp((30 - age) * 10, 0, 245);
        Vec3d end = cutStart.add(cutDir.multiply(length));
        Vec3d side = new Vec3d(-cutDir.z, 0, cutDir.x);
        for (int s = -1; s <= 1; s += 2) {
            Vec3d x = side.multiply(s * 0.9);
            quad(glow, m, cutStart.add(x).add(0, -5, 0), end.add(x).add(0, -5, 0), end.add(0, 220, 0), cutStart.add(0, 220, 0),
                235, 240, 255, alpha / 3);
            beam(glow, m, cutStart.add(x.multiply(1.4)), end.add(x.multiply(1.4)), 0.12, 255, 255, 255, alpha);
        }
        quad(glow, m, cutStart.add(0, -5, 0), end.add(0, -5, 0), end.add(0, 220, 0), cutStart.add(0, 220, 0),
            255, 255, 255, alpha * 2 / 3);
        beam(glow, m, end.add(0, -5, 0), end.add(0, 220, 0), 0.6, 255, 255, 255, alpha);
    }

    /** Right click: a thin white wall with ragged dark-grey edges at the bottom. */
    private static void instantWall(VertexConsumer glow, Matrix4f m, Line line) {
        int alpha = Math.min(245, line.life * 17);
        Vec3d dir = line.to.subtract(line.from), side = new Vec3d(-dir.z, 0, dir.x).normalize();
        quad(glow, m, line.from.add(0, -3, 0), line.to.add(0, -3, 0), line.to.add(0, 40, 0), line.from.add(0, 40, 0),
            255, 255, 255, alpha / 2);
        Random random = new Random(line.from.hashCode());
        for (int i = 0; i < 16; i++) { // a few fine strokes, like a sketch of light
            Vec3d base = line.from.add(dir.multiply(i / 16.0));
            double lean = (random.nextDouble() - 0.5) * 1.2;
            beam(glow, m, base.add(0, -3, 0), base.add(side.multiply(lean)).add(0, 10 + random.nextDouble() * 25, 0),
                0.05, 255, 255, 255, alpha);
            Vec3d edge = base.add(side.multiply(i % 2 == 0 ? 1.3 : -1.3));
            beam(glow, m, edge, edge.add(random.nextGaussian() * 0.5, random.nextDouble() * 2.5, random.nextGaussian() * 0.5),
                0.07, 150, 150, 165, alpha);
        }
        beam(glow, m, line.from.add(0, 0.1, 0), line.to.add(0, 0.1, 0), 0.18, 255, 255, 255, alpha);
    }

    /** The same growth curve as on the server: tiny at first. */
    private static double holeCore() {
        double t = (holeTotal - holeTicks) / (double) Math.max(1, holeTotal);
        return 0.3 + 14 * t * t;
    }

    /** Solid parts of the black hole: the core and the blocks being sucked in. */
    private static void holeSolid(WorldRenderContext context, VertexConsumer dark, Matrix4f m, Matrix3f n, float time) {
        double core = holeCore();
        if (context.camera().getPos().distanceTo(hole) > core + 0.5) {
            for (int i = 0; i < 24; i++) {
                for (int j = -6; j < 6; j++) {
                    soft(dark, m, n, sphere(core, i, j), sphere(core, i + 1, j), sphere(core, i + 1, j + 1),
                        sphere(core, i, j + 1), 0, 0, 0, 255);
                }
            }
        }
        for (int i = 0; i < 160; i++) { // torn out blocks spiralling inwards
            Random random = new Random(i * 517L);
            double t = (time * (0.008 + random.nextDouble() * 0.01) + random.nextDouble()) % 1;
            double d = core + (1 - t) * (4 + core * 3), a = random.nextDouble() * Math.PI * 2 + t * 6;
            Vec3d p = hole.add(Math.cos(a) * d, -(1 - t) * 14 + random.nextGaussian() * 3, Math.sin(a) * d);
            double size = (0.25 + random.nextDouble() * 0.45) * Math.min(1, 0.2 + core / 8);
            int[] color = i % 3 == 0 ? new int[] {95, 65, 45} : i % 3 == 1 ? new int[] {90, 140, 60} : new int[] {120, 120, 120};
            cube(dark, m, n, p, size, color);
        }
    }

    private static void cube(VertexConsumer vc, Matrix4f m, Matrix3f n, Vec3d p, double s, int[] c) {
        Vec3d[] v = new Vec3d[8];
        for (int i = 0; i < 8; i++) v[i] = p.add((i & 1) == 0 ? -s : s, (i & 2) == 0 ? -s : s, (i & 4) == 0 ? -s : s);
        int[][] faces = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
        for (int f = 0; f < 6; f++) {
            float shade = 0.6f + 0.08f * f;
            soft(vc, m, n, v[faces[f][0]], v[faces[f][1]], v[faces[f][2]], v[faces[f][3]],
                (int) (c[0] * shade), (int) (c[1] * shade), (int) (c[2] * shade), 255);
        }
    }

    private static void holeGlow(VertexConsumer glow, Matrix4f m, float time) {
        double core = holeCore();
        for (int ring = 0; ring < 7; ring++) { // wide neon rings
            double r = core * (1.25 + ring * 0.38), tilt = Math.sin(ring * 1.9) * 0.55;
            double spin = time * (0.16 - ring * 0.015) * (ring % 2 == 0 ? 1 : -1);
            Vec3d last = null, lastOuter = null;
            for (int i = 0; i <= 64; i++) {
                double a = spin + i * Math.PI / 32;
                Vec3d p = hole.add(Math.cos(a) * r, Math.cos(a) * r * tilt, Math.sin(a) * r);
                Vec3d outer = hole.add(Math.cos(a) * r * 1.13, Math.cos(a) * r * 1.13 * tilt, Math.sin(a) * r * 1.13);
                if (last != null) {
                    quad(glow, m, last, p, outer, lastOuter, 255, 0, 40 + ring * 12, 90);
                    beam(glow, m, last, p, 0.02 + core * 0.012, 255, 60, 80, 240);
                }
                last = p;
                lastOuter = outer;
            }
        }
        for (int i = 0; i < 200; i++) {
            Random random = new Random(i * 131L);
            Vec3d dir = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.5, random.nextGaussian()).normalize();
            double d = core + (4 + core * 3) * (1 - (time * 0.035 + random.nextDouble()) % 1);
            beam(glow, m, hole.add(dir.multiply(d)), hole.add(dir.multiply(d + 0.5 + core * 0.3)), 0.02 + core * 0.006, 255, 30, 50, 210);
        }
    }

    private static Vec3d ball(double radius, int i, int j) {
        double a = i * Math.PI / 12, b = j * Math.PI / 12;
        return shock.add(Math.cos(a) * Math.cos(b) * radius, Math.sin(b) * radius, Math.sin(a) * Math.cos(b) * radius);
    }

    private static void shockwave(VertexConsumer glow, Matrix4f m, float delta) {
        double age = 80 - shockTicks + delta;
        for (int shell = 0; shell < 3; shell++) { // the supernova: white core, orange and red shells
            double radius = Math.min(90, age * (3.2 - shell * 0.7));
            int a = (int) Math.max(0, (shell == 0 ? 210 : 110) - age * (shell == 0 ? 3 : 1.4));
            if (a == 0) continue;
            int green = shell == 0 ? 250 : shell == 1 ? 140 : 20, blue = shell == 0 ? 235 : 20;
            for (int i = 0; i < 24; i++) {
                for (int j = -6; j < 6; j++) {
                    quad(glow, m, ball(radius, i, j), ball(radius, i + 1, j), ball(radius, i + 1, j + 1), ball(radius, i, j + 1),
                        255, green, blue, a);
                }
            }
        }
        for (int i = 0; i < 90; i++) { // rays of light
            Random random = new Random(i * 41L);
            Vec3d dir = new Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
            beam(glow, m, shock, shock.add(dir.multiply(Math.min(130, age * (3 + random.nextDouble() * 4)))), 0.5,
                255, 200, 150, (int) Math.max(0, 200 - age * 3));
        }
        double r = age * 6.5; // past 500 blocks
        int alpha = Math.min(255, shockTicks * 6);
        Vec3d last = null, lastIn = null;
        for (int i = 0; i <= 128; i++) {
            double a = i * Math.PI / 64;
            Vec3d p = shock.add(Math.cos(a) * r, -10, Math.sin(a) * r);
            Vec3d in = shock.add(Math.cos(a) * r * 0.9, -10, Math.sin(a) * r * 0.9);
            if (last != null) {
                quad(glow, m, last, p, in, lastIn, 255, 0, 30, alpha / 2); // one flat, even cut
                beam(glow, m, last, p, 0.9, 255, 255, 255, alpha);
            }
            last = p;
            lastIn = in;
        }
    }

    private static void rain(VertexConsumer glow, Matrix4f m, Vec3d camera, float time) {
        for (int i = 0; i < 180; i++) {
            Random random = new Random(i * 912L);
            double fall = (time * 1.1 + random.nextDouble() * 20) % 20;
            Vec3d p = new Vec3d(Math.floor(camera.x / 2) * 2 + random.nextDouble() * 30 - 15, camera.y + 10 - fall,
                Math.floor(camera.z / 2) * 2 + random.nextDouble() * 30 - 15);
            beam(glow, m, p, p.add(0, 0.6, 0), 0.015, 190, 0, 10, 200);
        }
    }

    private static Vec3d sphere(double radius, int i, int j) {
        double a = i * Math.PI / 12, b = j * Math.PI / 12;
        return hole.add(Math.cos(a) * Math.cos(b) * radius, Math.sin(b) * radius, Math.sin(a) * Math.cos(b) * radius);
    }

    private static Vec3d dome(int i, int j) {
        double a = i * Math.PI / 16, b = j * Math.PI / 16, r = domainRadius;
        return domain.add(Math.cos(a) * Math.cos(b) * r, Math.sin(b) * r, Math.sin(a) * Math.cos(b) * r);
    }

    private static Vec3d ring(double i, double radius, double y) {
        double a = i * Math.PI / 16;
        return domain.add(Math.cos(a) * radius, y, Math.sin(a) * radius);
    }

    private static void crescent(VertexConsumer vc, Matrix4f m, Vec3d pos, Vec3d dir, float roll,
                                 double size, double thick, int r, int g, int b, int a) {
        Vec3d helper = Math.abs(dir.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d right = dir.crossProduct(helper).normalize(), up = right.crossProduct(dir).normalize();
        double angle = Math.toRadians(roll);
        Vec3d wide = right.multiply(Math.cos(angle)).add(up.multiply(Math.sin(angle)));
        Vec3d normal = dir.crossProduct(wide).normalize();
        Vec3d outerPrev = null, innerPrev = null, topPrev = null;
        for (int i = 0; i <= 12; i++) {
            double s = i / 6.0 - 1;
            Vec3d outer = pos.add(wide.multiply(s * size)).add(dir.multiply((1 - s * s) * size * 0.55));
            Vec3d inner = outer.subtract(dir.multiply((1 - s * s) * thick * 2));
            Vec3d top = outer.subtract(dir.multiply((1 - s * s) * thick)).add(normal.multiply((1 - s * s) * thick * 0.4));
            if (outerPrev != null) {
                quad(vc, m, outerPrev, outer, top, topPrev, r, g, b, a);
                quad(vc, m, topPrev, top, inner, innerPrev, r, g, b, a / 2);
            }
            outerPrev = outer;
            innerPrev = inner;
            topPrev = top;
        }
    }

    static void beam(VertexConsumer vc, Matrix4f m, Vec3d from, Vec3d to, double width, int r, int g, int b, int a) {
        Vec3d d = to.subtract(from).normalize();
        Vec3d helper = Math.abs(d.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d x = d.crossProduct(helper).normalize().multiply(width), y = d.crossProduct(x).normalize().multiply(width);
        Vec3d mid = from.add(to).multiply(0.5);
        quad(vc, m, from, mid.add(x), to, mid.subtract(x), r, g, b, a);
        quad(vc, m, from, mid.add(y), to, mid.subtract(y), r, g, b, a);
    }

    static void quad(VertexConsumer vc, Matrix4f m, Vec3d p1, Vec3d p2, Vec3d p3, Vec3d p4, int r, int g, int b, int a) {
        for (Vec3d p : new Vec3d[] {p1, p2, p3, p4, p4, p3, p2, p1}) {
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).next();
        }
    }

    static void soft(VertexConsumer vc, Matrix4f m, Matrix3f n, Vec3d p1, Vec3d p2, Vec3d p3, Vec3d p4,
                     int r, int g, int b, int a) {
        for (Vec3d p : new Vec3d[] {p1, p2, p3, p4, p4, p3, p2, p1}) {
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).texture(0, 0)
                .overlay(OverlayTexture.DEFAULT_UV).light(0xF000F0).normal(n, 0, 1, 0).next();
        }
    }
}
