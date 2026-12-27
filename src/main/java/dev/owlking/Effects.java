package dev.owlking;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;

import java.util.*;

/** All client visuals: blade-like slashes, the dome, the red water and the white grid. */
public final class Effects {
    private static final Identifier WHITE = new Identifier("owlking", "textures/entity/white.png");
    public static int charges = 10, domainCd, gridCd, domainTicks, gridTicks;
    public static Vec3d domain = Vec3d.ZERO, grid = Vec3d.ZERO;
    private static long gridSeed;

    public static class Pose {
        public int type, ticks;
        public float side, up;
    }

    private static class Blade {
        Vec3d pos, prev, dir;
        float roll;
        int life;
    }

    public static final Map<Integer, Pose> POSES = new HashMap<>();
    private static final Map<Integer, Blade> BLADES = new HashMap<>();

    public static void receive(PacketByteBuf buf) {
        int type = buf.readInt();
        if (type == 0) {
            int id = buf.readInt();
            Vec3d pos = read(buf), dir = read(buf);
            float roll = buf.readFloat();
            boolean done = buf.readBoolean();
            Blade blade = BLADES.computeIfAbsent(id, k -> new Blade());
            blade.prev = blade.pos == null ? pos.subtract(dir.multiply(2)) : blade.pos;
            blade.pos = pos;
            blade.dir = dir;
            blade.roll = roll;
            blade.life = done ? 3 : 10;
        } else if (type == 1) {
            domain = read(buf);
            domainTicks = buf.readInt();
        } else if (type == 2) {
            grid = read(buf);
            gridSeed = buf.readLong();
            gridTicks = 25;
        } else if (type == 3) {
            charges = buf.readInt();
            domainCd = buf.readInt();
            gridCd = buf.readInt();
        } else if (type == 4) {
            int entity = buf.readInt();
            Pose pose = new Pose();
            pose.type = buf.readInt();
            pose.ticks = buf.readInt();
            pose.side = buf.readFloat();
            pose.up = buf.readFloat();
            POSES.put(entity, pose);
        }
    }

    private static Vec3d read(PacketByteBuf buf) {
        return new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    public static void tick(MinecraftClient client) {
        if (client.world == null) {
            BLADES.clear();
            POSES.clear();
            domainTicks = gridTicks = 0;
            return;
        }
        if (domainTicks > 0) domainTicks--;
        if (gridTicks > 0) gridTicks--;
        BLADES.values().removeIf(b -> --b.life <= 0);
        POSES.values().removeIf(p -> --p.ticks <= 0);
    }

    public static void render(WorldRenderContext context) {
        if (context.consumers() == null) return;
        MatrixStack matrices = context.matrixStack();
        Vec3d camera = context.camera().getPos();
        matrices.push();
        matrices.translate(-camera.x, -camera.y, -camera.z);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        float time = context.world().getTime() + context.tickDelta();

        // Dark layers first (normal transparency).
        if (domainTicks > 0) {
            VertexConsumer dark = context.consumers().getBuffer(RenderLayer.getEntityTranslucent(WHITE));
            for (int i = 0; i < 32; i++) {
                for (int j = 0; j < 8; j++) {
                    soft(dark, m, n, dome(i, j), dome(i + 1, j), dome(i + 1, j + 1), dome(i, j + 1), 8, 0, 4, 140);
                }
                Vec3d c = domain.add(0, 0.06, 0); // red water under the caster
                soft(dark, m, n, c, ring(i, 19.5, 0.06), ring(i + 1, 19.5, 0.06), c, 120, 0, 8, 190);
            }
        }

        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());
        for (Blade b : BLADES.values()) {
            Vec3d pos = b.prev.lerp(b.pos, context.tickDelta());
            crescent(glow, m, pos, b.dir, b.roll, 1.5, 0.14, 235, 235, 255, 210);
            crescent(glow, m, pos, b.dir, b.roll, 1.7, 0.3, 170, 10, 30, 90);
            crescent(glow, m, pos.subtract(b.dir.multiply(0.8)), b.dir, b.roll - 12, 1.2, 0.08, 200, 200, 230, 90);
        }
        if (domainTicks > 0) {
            for (int i = 0; i < 24; i++) { // soft light in the middle
                Vec3d c = domain.add(0, 0.1, 0);
                quad(glow, m, c, ring(i * 4 / 3.0, 5, 0.1), ring((i + 1) * 4 / 3.0, 5, 0.1), c, 255, 60, 50, 35);
            }
            Random random = new Random((long) (time / 2));
            for (int i = 0; i < 90; i++) { // small cuts flying everywhere, inside and on the shell
                double a = random.nextDouble() * Math.PI * 2;
                double r = i < 30 ? 20 : random.nextDouble() * 19;
                double y = i < 30 ? random.nextDouble() * 12 : 0.5 + random.nextDouble() * 9;
                Vec3d p = domain.add(Math.cos(a) * r * (i < 30 ? Math.cos(y / 14) : 1), y, Math.sin(a) * r * (i < 30 ? Math.cos(y / 14) : 1));
                Vec3d d = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.6, random.nextGaussian()).normalize();
                beam(glow, m, p.subtract(d.multiply(1.2)), p.add(d.multiply(1.2)), 0.03,
                    i < 30 ? 20 : 255, 10, i < 30 ? 60 : 255, 200);
            }
        }
        if (gridTicks > 0) {
            int alpha = Math.min(230, gridTicks * 20);
            for (int x = -30; x < 30; x++) {
                for (int z = -30; z < 30; z++) {
                    if (x * x + z * z > 900) continue;
                    if (Powers.safe(Math.floorDiv(x, 5), Math.floorDiv(z, 5), gridSeed)) continue;
                    for (double y = 0.15; y < 5; y += 2.2) {
                        Vec3d a = grid.add(x, y, z);
                        if (Math.floorMod(x, 5) == 0) beam(glow, m, a, a.add(0, 0, 1), 0.05, 255, 255, 255, alpha);
                        if (Math.floorMod(z, 5) == 0) beam(glow, m, a, a.add(1, 0, 0), 0.05, 255, 255, 255, alpha);
                    }
                }
            }
        }
        matrices.pop();
    }

    private static Vec3d dome(int i, int j) {
        double a = i * Math.PI / 16, b = j * Math.PI / 16;
        return domain.add(Math.cos(a) * Math.cos(b) * 20, Math.sin(b) * 20, Math.sin(a) * Math.cos(b) * 20);
    }

    private static Vec3d ring(double i, double radius, double y) {
        double a = i * Math.PI / 16;
        return domain.add(Math.cos(a) * radius, y, Math.sin(a) * radius);
    }

    /** A thin curved blade: thick in the middle, sharp at both ends. */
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

    private static void beam(VertexConsumer vc, Matrix4f m, Vec3d from, Vec3d to, double width, int r, int g, int b, int a) {
        Vec3d d = to.subtract(from).normalize();
        Vec3d helper = Math.abs(d.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d x = d.crossProduct(helper).normalize().multiply(width), y = d.crossProduct(x).normalize().multiply(width);
        Vec3d mid = from.add(to).multiply(0.5);
        quad(vc, m, from, mid.add(x), to, mid.subtract(x), r, g, b, a);
        quad(vc, m, from, mid.add(y), to, mid.subtract(y), r, g, b, a);
    }

    /** Glowing quad, drawn from both sides. */
    private static void quad(VertexConsumer vc, Matrix4f m, Vec3d p1, Vec3d p2, Vec3d p3, Vec3d p4, int r, int g, int b, int a) {
        for (Vec3d p : new Vec3d[] {p1, p2, p3, p4, p4, p3, p2, p1}) {
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).next();
        }
    }

    private static void soft(VertexConsumer vc, Matrix4f m, Matrix3f n, Vec3d p1, Vec3d p2, Vec3d p3, Vec3d p4,
                             int r, int g, int b, int a) {
        for (Vec3d p : new Vec3d[] {p1, p2, p3, p4, p4, p3, p2, p1}) {
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(r, g, b, a).texture(0, 0)
                .overlay(OverlayTexture.DEFAULT_UV).light(0xF000F0).normal(n, 0, 1, 0).next();
        }
    }
}
