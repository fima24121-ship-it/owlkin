package dev.owlking;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.owlking.mixin.ShaderInvoker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

/** Everything on the screen: skill panel, curse title, soft flashes, the anime frame and cutscenes. */
public final class HeartFx {
    private static final Identifier HEART = new Identifier("owlking", "textures/entity/heart_scene.png");
    public static boolean transforming;
    static float delta; // partial tick of the current frame
    static int impactTicks, nova;
    private static int animeTicks, curseTicks;
    private static boolean hadSkull;

    /** Black and white view with block outlines, using the game's own sobel shader. */
    static void anime(int ticks) {
        MinecraftClient client = MinecraftClient.getInstance();
        ((ShaderInvoker) client.gameRenderer).owlking$loadShader(new Identifier("shaders/post/sobel.json"));
        animeTicks = ticks;
    }

    static void reset(MinecraftClient client) {
        if (animeTicks > 0) client.gameRenderer.disableShader();
        animeTicks = impactTicks = nova = curseTicks = 0;
        hadSkull = false;
    }

    static void tick(MinecraftClient client) {
        if (client.player == null) return;
        if (animeTicks > 0 && --animeTicks == 0) client.gameRenderer.disableShader();
        if (impactTicks > 0) impactTicks--;
        if (nova > 0) nova--;
        if (curseTicks > 0) curseTicks--;
        boolean skull = client.player.getEquippedStack(EquipmentSlot.HEAD).isOf(OwlKing.SKULL);
        if (skull && !hadSkull) curseTicks = 60;
        hadSkull = skull;
    }

    static void hud(MinecraftClient client, MatrixStack matrices, int w, int h) {
        boolean heart = OwlKing.hasHeart(client.player);
        if (Effects.domainTicks > 0 && client.player.getPos().squaredDistanceTo(Effects.domain)
                < Effects.domainRadius * Effects.domainRadius) {
            DrawableHelper.fill(matrices, 0, 0, w, h, 0x44000000);
        }
        if (Effects.holeTicks > 0 && client.player.getPos().squaredDistanceTo(Effects.hole) < 150 * 150) {
            DrawableHelper.fill(matrices, 0, 0, w, h, 0x38B00000); // red sky
        }
        if (impactTicks > 0) { // soft darkening with a red neon edge, fading out
            float f = Math.min(1f, impactTicks / 8f);
            DrawableHelper.fill(matrices, 0, 0, w, h, (int) (f * 45) << 24);
            for (int i = 0; i < 10; i++) {
                int color = ((int) (f * (10 - i) * 9) << 24) | 0xFF0022, a = i * 3, b = a + 3;
                DrawableHelper.fill(matrices, a, a, b, h - a, color);
                DrawableHelper.fill(matrices, w - b, a, w - a, h - a, color);
                DrawableHelper.fill(matrices, b, a, w - b, b, color);
                DrawableHelper.fill(matrices, b, h - b, w - b, h - a, color);
            }
        }
        if (Effects.rageTicks > 0) { // black and white slashes of light
            Entity owl = client.world.getEntityById(Effects.rageCaster);
            if (owl != null && client.player.squaredDistanceTo(owl) < 150 * 150) {
                DrawableHelper.fill(matrices, 0, 0, w, h, 0x30900000);
                Random random = new Random(Effects.rageTicks / 3);
                for (int i = 0; i < 24; i++) {
                    boolean side = random.nextBoolean();
                    int length = 20 + random.nextInt(w / 4), y = random.nextInt(h), x = side ? 0 : w - length;
                    DrawableHelper.fill(matrices, x, y, x + length, y + 1 + random.nextInt(3), i % 2 == 0 ? 0xB0000000 : 0x90FFFFFF);
                }
            }
        }
        if (animeTicks > 0) { // speed lines over the black and white frame
            Random random = new Random(animeTicks / 3);
            for (int i = 0; i < 46; i++) {
                int y = random.nextInt(h), length = random.nextInt(w / 3) + 20, x = i % 2 == 0 ? 0 : w - length;
                DrawableHelper.fill(matrices, x, y, x + length, y + 1 + random.nextInt(2), 0xD0FFFFFF);
            }
        }
        if (curseTicks > 0) {
            float f = Math.min(1f, Math.min(curseTicks, 60 - curseTicks) / 12f);
            DrawableHelper.fill(matrices, 0, 0, w, h, (int) (f * 190) << 24);
            if (f > 0.1f) title(client, matrices, "ТЫ ПРОКЛЯТ", w, h / 2 - 12, 3f, 0xC40018);
        }
    }

    private static void title(MinecraftClient client, MatrixStack matrices, String text, int w, int y, float scale, int color) {
        matrices.push();
        matrices.translate(w / 2f, y, 0);
        matrices.scale(scale, scale, 1);
        client.textRenderer.drawWithShadow(matrices, text, -client.textRenderer.getWidth(text) / 2f, 0, color);
        matrices.pop();
    }

    private static final String[] ICONS = {"slash", "territory", "cube", "world", "hole", "instant", "burst"};
    private static final int[] MAX = new int[7];

    static void panel(MinecraftClient client, MatrixStack matrices, int w, int h) {
        boolean heart = OwlKing.hasHeart(client.player);
        String[] keys = {"ЛКМ", "G", "T", "H", "S+⇧+G", "ПКМ", "R"};
        int[] order = {Powers.SLASH, Powers.INSTANT, Powers.GRID, Powers.BURST, Powers.WORLD, Powers.DOMAIN, Powers.HOLE};
        int count = heart ? 7 : 6, x = w - 6 - count * 26, y = h - 66;
        DrawableHelper.fill(matrices, x - 5, y - 16, w - 2, y + 36, 0xC0140003);
        DrawableHelper.fill(matrices, x - 5, y - 16, w - 2, y - 14, 0xFFC40018);
        client.textRenderer.drawWithShadow(matrices, (heart ? "СЕРДЦЕ СОВЫ  " : "КОРОЛЬ СОВ  ") + Effects.charges + "/10", x, y - 11, 0xFF4050);
        for (int i = 0; i < count; i++) {
            int id = order[i], left = x + i * 26, cd = Effects.cooldowns[id];
            if (cd > MAX[id] || cd == 0) MAX[id] = cd;
            float part = cd > 0 && MAX[id] > 0 ? cd / (float) MAX[id] : 0;
            boolean poor = Effects.charges < Powers.COST[id];
            // green: ready, yellow: almost, red: not yet
            int color = part == 0 && !poor ? 0xFF2FD45A : !poor && part < 0.34f ? 0xFFE8C21E : 0xFFD1202F;
            DrawableHelper.fill(matrices, left, y, left + 24, y + 24, color);
            DrawableHelper.fill(matrices, left + 1, y + 1, left + 23, y + 23, 0xFF2A0006);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.setShaderTexture(0, new Identifier("owlking", "textures/gui/" + ICONS[id] + ".png"));
            DrawableHelper.drawTexture(matrices, left + 4, y + 4, 16, 16, 0, 0, 16, 16, 16, 16);
            if (part > 0) {
                DrawableHelper.fill(matrices, left + 1, y + 1, left + 23, y + 1 + (int) (22 * part), 0xB0000000);
                String text = String.valueOf(cd / 20 + 1);
                client.textRenderer.drawWithShadow(matrices, text, left + 12 - client.textRenderer.getWidth(text) / 2f, y + 8, 0xFFFFFF);
            }
            matrices.push(); // small key label under the icon
            matrices.translate(left + 12, y + 27, 0);
            matrices.scale(0.65f, 0.65f, 1);
            client.textRenderer.drawWithShadow(matrices, keys[id], -client.textRenderer.getWidth(keys[id]) / 2f, 0, 0xFF8088);
            matrices.pop();
        }
    }

    /** Cruel owl hearts drawn over the normal ones. */
    static void hearts(MinecraftClient client, MatrixStack matrices, int w, int h) {
        if (!client.player.getEquippedStack(EquipmentSlot.HEAD).isOf(OwlKing.SKULL)
                || client.player.isCreative() || client.player.isSpectator()) return;
        int max = MathHelper.ceil(client.player.getMaxHealth() / 2);
        int health = MathHelper.ceil(client.player.getHealth());
        int rows = MathHelper.ceil((client.player.getMaxHealth() + client.player.getAbsorptionAmount()) / 20);
        int step = Math.max(10 - (rows - 2), 3);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        for (int i = max - 1; i >= 0; i--) {
            String name = health >= i * 2 + 2 ? "heart_full" : health == i * 2 + 1 ? "heart_half" : "heart_empty";
            RenderSystem.setShaderTexture(0, new Identifier("owlking", "textures/gui/" + name + ".png"));
            int shake = health <= 8 ? (client.player.age + i) % 3 - 1 : 0;
            DrawableHelper.drawTexture(matrices, w / 2 - 91 + i % 10 * 8, h - 39 - i / 10 * step + shake, 9, 9, 0, 0, 9, 9, 9, 9);
        }
    }

    /** The blinding light of the supernova: one flash that slowly fades. */
    static void flash(MatrixStack matrices, int w, int h) {
        if (nova <= 0) return;
        float f = nova > 70 ? 1 : nova / 70f;
        DrawableHelper.fill(matrices, 0, 0, w, h, ((int) (f * f * 255) << 24) | 0xFFF6EA);
        if (nova < 55) DrawableHelper.fill(matrices, 0, 0, w, h, (int) (nova * 1.3f) << 24 | 0xFF2000);
    }

    static float ease(float x) {
        x = MathHelper.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Smoothly moving rays from the middle, cinema bars and a title. Shared by both cutscenes. */
    static void frame(MinecraftClient client, MatrixStack matrices, int w, int h, float t, float total, String text) {
        for (int i = 0; i < 70; i++) {
            Random random = new Random(i * 31L);
            double a = random.nextDouble() * Math.PI * 2;
            double r = h * 0.35 + (random.nextDouble() * w + t * (6 + random.nextInt(8))) % (w * 0.6);
            for (int k = 0; k < 7; k++) {
                int x = (int) (w / 2 + Math.cos(a) * (r + k * 4)), y = (int) (h / 2 + Math.sin(a) * (r + k * 4));
                DrawableHelper.fill(matrices, x, y, x + 2, y + 2, i % 5 == 0 ? 0xFFFFFFFF : 0xFFA00014);
            }
        }
        int bar = (int) (h / 9 * ease(t / 8));
        DrawableHelper.fill(matrices, 0, 0, w, bar, 0xFF000000);
        DrawableHelper.fill(matrices, 0, h - bar, w, h, 0xFF000000);
        if (t > 12) title(client, matrices, text, w, h - bar - 24, 2f, 0xFF2838);
        float fade = 1 - ease(Math.min(t / 6, (total - t) / 8));
        if (fade > 0.02f) DrawableHelper.fill(matrices, 0, 0, w, h, (int) (fade * 255) << 24);
    }

    /** The heart flies into the owl, beats faster and faster, then the owl awakens. */
    static void transformation(MinecraftClient client, MatrixStack matrices, int w, int h) {
        DrawableHelper.fill(matrices, 0, 0, w, h, 0xFF080001);
        float t = 70 - Effects.sceneTicks + HeartFx.delta;
        Entity caster = client.world == null ? null : client.world.getEntityById(Effects.sceneCaster);
        if (caster instanceof LivingEntity living) {
            InventoryScreen.drawEntity(w / 2, (int) (h * 0.86f), (int) (h / 4.5f + ease((t - 40) / 25) * h / 14), 0, 0, living);
        }
        float fly = ease(t / 30);
        float beat = 1 + (t > 30 ? 0.18f * (float) Math.abs(Math.sin((t - 30) * (0.25 + (t - 30) * 0.006))) : 0);
        if (fly < 1 || t < 55) {
            int size = (int) ((h * 0.6f * (1 - fly) + h * 0.14f) * beat);
            int cy = (int) (h * 0.12f + fly * h * 0.45f);
            matrices.push();
            matrices.translate(0, 0, 1500); // in front of the player model
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.setShaderTexture(0, HEART);
            DrawableHelper.drawTexture(matrices, (w - size) / 2, cy - size / 2, size, size, 0, 0, 128, 128, 128, 128);
            matrices.pop();
        }
        matrices.push();
        matrices.translate(0, 0, 1600);
        if (t >= 54 && t < 66) { // one soft burst of red light
            DrawableHelper.fill(matrices, 0, 0, w, h, (int) (200 * (1 - (t - 54) / 12)) << 24 | 0xFF1030);
        }
        frame(client, matrices, w, h, t, 70, "СЕРДЦЕ СОВЫ");
        matrices.pop();
    }
}
