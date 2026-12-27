package dev.owlking;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;

import java.util.Random;

/** Impact frames, blood rain, black hole, shock wave and the heart's aura. */
public final class HeartFx {
    private static final Identifier HEART = new Identifier("owlking", "textures/entity/heart_scene.png");
    private static final Random RANDOM = new Random();
    public static boolean transforming;
    private static int impactTicks, rainTicks, holeTicks, holeTotal, holeOwner, shockTicks;
    private static Vec3d hole = Vec3d.ZERO, shock = Vec3d.ZERO;

    static void receive(int type, PacketByteBuf buf) {
        if (type == 7) {
            impactTicks = buf.readInt();
        } else if (type == 8) {
            Effects.sceneCaster = buf.readInt();
            Effects.sceneTicks = buf.readInt();
            transforming = true;
        } else if (type == 9) {
            rainTicks = buf.readInt();
        } else if (type == 10) {
            hole = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            holeTicks = holeTotal = buf.readInt();
            holeOwner = buf.readInt();
            rainTicks = holeTicks;
        } else if (type == 11) {
            shock = new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
            shockTicks = 80;
            holeTicks = 0;
            impactTicks = 10;
        }
    }

    static void tick(MinecraftClient client) {
        if (client.world == null) {
            impactTicks = rainTicks = holeTicks = shockTicks = 0;
            return;
        }
        if (impactTicks > 0) impactTicks--;
        if (rainTicks > 0) rainTicks--;
        if (holeTicks > 0) holeTicks--;
        if (shockTicks > 0) shockTicks--;
        DustParticleEffect red = new DustParticleEffect(new Vec3f(0.9f, 0.02f, 0.05f), 1.5f);
        for (PlayerEntity p : client.world.getPlayers()) {
            if (!OwlKing.hasHeart(p) || p.isInvisible()) continue;
            if (p.age % 16 == 0 || p.age % 16 == 3) { // double beat
                client.world.playSound(p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_NOTE_BLOCK_BASEDRUM,
                    p.getSoundCategory(), 0.6f, 0.5f, false);
            }
            if (p == client.player) continue; // the owner does not see the red aura
            for (int i = 0; i < 5; i++) {
                double a = p.age * 0.5 + i * 1.26;
                client.world.addParticle(red, p.getX() + Math.cos(a) * 0.9, p.getY() + RANDOM.nextDouble() * 2.2,
                    p.getZ() + Math.sin(a) * 0.9, 0, 0, 0);
            }
        }
    }

    static void hud(MinecraftClient client, MatrixStack matrices, int w, int h) {
        if (holeTicks > 0 && client.player.getPos().squaredDistanceTo(hole) < 96 * 96) {
            DrawableHelper.fill(matrices, 0, 0, w, h, 0x48B00000); // red sky
            boolean owner = client.player.getId() == holeOwner;
            if (owner && holeTotal - holeTicks < 80) { // opening scene, only for the owl
                int age = holeTotal - holeTicks;
                DrawableHelper.fill(matrices, 0, 0, w, h, 0xF0120000);
                circle(matrices, w / 2, h / 2, age * h / 150 + 8, 0xFFD0001A);
                circle(matrices, w / 2, h / 2, age * h / 170, 0xFF000000);
                for (int i = 0; i < 60; i++) {
                    double a = i * 2.4, r = (w / 2.0) * (1 - ((age * 3 + i * 7) % 60) / 60.0) + h / 6.0;
                    int x = (int) (w / 2 + Math.cos(a) * r), y = (int) (h / 2 + Math.sin(a) * r);
                    DrawableHelper.fill(matrices, x, y, x + 3, y + 3, i % 3 == 0 ? 0xFFFFFFFF : 0xFFFF2030);
                }
            }
        }
        if (impactTicks > 0) { // short black and white impact frame with speed lines
            boolean white = impactTicks > 4;
            DrawableHelper.fill(matrices, 0, 0, w, h, impactTicks > 2 ? (white ? 0x70FFFFFF : 0x70000000) : 0x20000000);
            Random random = new Random(impactTicks);
            for (int i = 0; i < 40; i++) {
                int y = random.nextInt(h), length = random.nextInt(w / 3) + 20;
                int x = i % 2 == 0 ? 0 : w - length;
                DrawableHelper.fill(matrices, x, y, x + length, y + 2, white ? 0xC0000000 : 0xC0FFFFFF);
            }
        }
    }

    private static void circle(MatrixStack matrices, int cx, int cy, int radius, int color) {
        for (int y = -radius; y <= radius; y += 2) {
            int x = (int) Math.sqrt(radius * radius - y * y);
            DrawableHelper.fill(matrices, cx - x, cy + y, cx + x, cy + y + 2, color);
        }
    }

    /** Transformation: the owl with a huge beating heart behind. */
    static void transformation(MinecraftClient client, MatrixStack matrices, int w, int h) {
        DrawableHelper.fill(matrices, 0, 0, w, h, 0xFF080001);
        int t = 70 - Effects.sceneTicks;
        for (int i = 0; i < 36; i++) {
            Random random = new Random(i * 31L + t / 3);
            int x = random.nextInt(w), length = 20 + random.nextInt(h / 2), y = random.nextInt(h);
            DrawableHelper.fill(matrices, x, y, x + 2, y + length, i % 4 == 0 ? 0xFFFFFFFF : 0xFF90000F);
        }
        int size = (int) (h * 0.75 * (1 + 0.12 * Math.abs(Math.sin(t * 0.4))));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.setShaderTexture(0, HEART);
        DrawableHelper.drawTexture(matrices, (w - size) / 2, (h - size) / 2, size, size, 0, 0, 128, 128, 128, 128);
        Entity caster = client.world == null ? null : client.world.getEntityById(Effects.sceneCaster);
        if (caster instanceof LivingEntity living) {
            InventoryScreen.drawEntity(w / 2, h * 85 / 100, h / 5 + t / 3, 0, 0, living);
        }
        if (t > 62) DrawableHelper.fill(matrices, 0, 0, w, h, 0x90FFFFFF);
    }

    static void renderCore(WorldRenderContext context, Matrix4f m, Matrix3f n) {
        if (holeTicks <= 0) return;
        double core = 2 + 8.0 * (holeTotal - holeTicks) / holeTotal;
        if (context.camera().getPos().distanceTo(hole) <= core + 0.5) return;
        VertexConsumer black = context.consumers().getBuffer(Effects.darkLayer());
        for (int i = 0; i < 24; i++) {
            for (int j = -6; j < 6; j++) {
                Effects.soft(black, m, n, sphere(core, i, j), sphere(core, i + 1, j),
                    sphere(core, i + 1, j + 1), sphere(core, i, j + 1), 0, 0, 0, 255);
            }
        }
    }

    static void render(WorldRenderContext context, VertexConsumer glow, Matrix4f m, float time) {
        Vec3d camera = context.camera().getPos();
        if (rainTicks > 0) { // blood rain around the viewer
            for (int i = 0; i < 180; i++) {
                Random random = new Random(i * 912L);
                double fall = (time * 1.1 + random.nextDouble() * 20) % 20;
                Vec3d p = new Vec3d(Math.floor(camera.x / 2) * 2 + random.nextDouble() * 30 - 15, camera.y + 10 - fall,
                    Math.floor(camera.z / 2) * 2 + random.nextDouble() * 30 - 15);
                Effects.beam(glow, m, p, p.add(0, 0.6, 0), 0.015, 190, 0, 10, 200);
            }
        }
        if (Effects.domainTicks > 0) {
            Vec3d forward = Vec3d.fromPolar(0, Effects.domainYaw), side = Vec3d.fromPolar(0, Effects.domainYaw + 90);
            Vec3d mouth = Effects.domain.add(forward.multiply(2.9));
            for (int i = 0; i < 24; i++) { // waterfall from the beak
                Vec3d x = side.multiply((i - 12) * 0.08);
                Vec3d top = mouth.add(x).add(0, 2.1, 0), bottom = mouth.add(x.multiply(1.8)).add(forward.multiply(0.8));
                Effects.beam(glow, m, top, bottom, 0.05, 130, 0, 12, 160);
                double f = (time * 0.09 + i * 0.37) % 1;
                Vec3d p = top.lerp(bottom, f);
                Effects.beam(glow, m, p, p.lerp(bottom, 0.25), 0.04, 255, 120, 120, 230);
            }
            if (Effects.domainHeart) {
                for (int s = -1; s <= 1; s += 2) { // neon tears
                    Vec3d eye = Effects.domain.add(side.multiply(s * 2.8)).add(forward.multiply(-1.2)).add(0, 3.6, 0);
                    Effects.beam(glow, m, eye, eye.add(forward.multiply(0.5)).add(0, -3.2, 0), 0.09, 255, 10, 40, 255);
                    Vec3d drop = eye.add(forward.multiply(0.3)).add(0, -((time * 0.12) % 3), 0);
                    Effects.beam(glow, m, drop, drop.add(0, -0.5, 0), 0.16, 255, 80, 100, 255);
                }
                for (int i = 0; i < 70; i++) { // rising red aura
                    Random random = new Random(i * 77L);
                    double a = random.nextDouble() * Math.PI * 2, r = 4 + random.nextDouble() * 34;
                    double y = (time * 0.15 + random.nextDouble() * 14) % 14;
                    Vec3d p = Effects.domain.add(Math.cos(a) * r, y, Math.sin(a) * r);
                    Effects.beam(glow, m, p, p.add(0, 2.5, 0), 0.12, 255, 0, 20, 90);
                }
            }
        }
        if (holeTicks > 0) {
            double core = 2 + 8.0 * (holeTotal - holeTicks) / holeTotal;
            for (int ring = 0; ring < 5; ring++) { // swirling red rings
                double r = core * (1.15 + ring * 0.3), tilt = ring * 0.5 - 1, spin = time * (0.2 - ring * 0.02);
                Vec3d last = null;
                for (int i = 0; i <= 48; i++) {
                    double a = spin + i * Math.PI / 24;
                    Vec3d p = hole.add(Math.cos(a) * r, Math.cos(a) * r * tilt * 0.3, Math.sin(a) * r);
                    if (last != null) Effects.beam(glow, m, last, p, 0.15, 255, ring * 20, 30, 200);
                    last = p;
                }
            }
            for (int i = 0; i < 120; i++) { // everything streams into the middle
                Random random = new Random(i * 131L);
                Vec3d dir = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.5, random.nextGaussian()).normalize();
                double d = core + 30 * (1 - (time * 0.03 + random.nextDouble()) % 1);
                Effects.beam(glow, m, hole.add(dir.multiply(d)), hole.add(dir.multiply(d + 2.5)), 0.06, 255, 40, 50, 210);
            }
        }
        if (shockTicks > 0) {
            double r = (80 - shockTicks + context.tickDelta()) * 5; // reaches 400 blocks
            Vec3d last = null;
            for (int i = 0; i <= 96; i++) {
                double a = i * Math.PI / 48;
                Vec3d p = shock.add(Math.cos(a) * r, -6, Math.sin(a) * r);
                if (last != null) {
                    Effects.quad(glow, context.matrixStack().peek().getPositionMatrix(), last, p, p.add(0, 14, 0),
                        last.add(0, 14, 0), 255, 40, 50, shockTicks * 2);
                    Effects.beam(glow, m, last, p, 0.8, 255, 255, 255, 230);
                }
                last = p;
            }
            for (int i = 0; i < 160; i++) { // small cuts flying outwards
                Random random = new Random(i * 17L);
                Vec3d dir = new Vec3d(random.nextGaussian(), random.nextGaussian() * 0.35, random.nextGaussian()).normalize();
                Vec3d p = shock.add(dir.multiply(r * (0.2 + random.nextDouble() * 0.8)));
                Vec3d across = dir.crossProduct(new Vec3d(0, 1, 0)).normalize().multiply(3);
                Effects.beam(glow, m, p.subtract(across), p.add(across), 0.12, 255, 255, 255, shockTicks * 3);
            }
        }
    }

    private static Vec3d sphere(double radius, int i, int j) {
        double a = i * Math.PI / 12, b = j * Math.PI / 12;
        return hole.add(Math.cos(a) * Math.cos(b) * radius, Math.sin(b) * radius, Math.sin(a) * Math.cos(b) * radius);
    }
}
