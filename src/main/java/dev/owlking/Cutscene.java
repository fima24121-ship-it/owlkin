package dev.owlking;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;

import java.util.Random;

/** 2.5 seconds: the caster, hands together, inside the owl skull. */
public final class Cutscene {
    private static final Identifier SKULL = new Identifier("owlking", "textures/entity/scene.png");

    public static void draw(MinecraftClient client, MatrixStack matrices, int w, int h) {
        if (HeartFx.transforming) {
            HeartFx.transformation(client, matrices, w, h);
            return;
        }
        DrawableHelper.fill(matrices, 0, 0, w, h, 0xFF0A0002);
        Random random = new Random(Effects.sceneTicks / 2);
        for (int i = 0; i < 25; i++) {
            int x = random.nextInt(w), y = random.nextInt(h), length = 20 + random.nextInt(w / 4);
            DrawableHelper.fill(matrices, x, y, x + length, y + 1, i % 3 == 0 ? 0xFFB00010 : 0x99FFFFFF);
        }
        int size = (int) (h * (1.0f - Effects.sceneTicks * 0.002f)); // slow zoom in
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.setShaderTexture(0, SKULL);
        DrawableHelper.drawTexture(matrices, (w - size) / 2, (h - size) / 2, size, size, 0, 0, 128, 128, 128, 128);
        Entity caster = client.world == null ? null : client.world.getEntityById(Effects.sceneCaster);
        if (caster instanceof LivingEntity living) {
            InventoryScreen.drawEntity(w / 2, (h + size) / 2 - size / 12, size / 5, 0, 0, living);
        }
        DrawableHelper.fill(matrices, 0, 0, w, h / 10, 0xFF000000);
        DrawableHelper.fill(matrices, 0, h - h / 10, w, h, 0xFF000000);
    }
}
