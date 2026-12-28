package dev.owlking;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;

/** 2.5 seconds: the caster, hands together, inside the owl skull. */
public final class Cutscene {
    private static final Identifier SKULL = new Identifier("owlking", "textures/entity/scene.png");

    public static void draw(MinecraftClient client, MatrixStack matrices, int w, int h) {
        if (HeartFx.transforming) {
            HeartFx.transformation(client, matrices, w, h);
            return;
        }
        DrawableHelper.fill(matrices, 0, 0, w, h, 0xFF0A0002);
        float t = 50 - Effects.sceneTicks + HeartFx.delta;
        int size = (int) (h * (0.75f + 0.3f * HeartFx.ease(t / 50))); // slow zoom in
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.setShaderTexture(0, SKULL);
        DrawableHelper.drawTexture(matrices, (w - size) / 2, (h - size) / 2, size, size, 0, 0, 128, 128, 128, 128);
        Entity caster = client.world == null ? null : client.world.getEntityById(Effects.sceneCaster);
        if (caster instanceof LivingEntity living) {
            InventoryScreen.drawEntity(w / 2, (h + size) / 2 - size / 10, size / 5, 0, 0, living);
        }
        matrices.push();
        matrices.translate(0, 0, 1600); // bars and text in front of the player model
        HeartFx.frame(client, matrices, w, h, t, 50, "РАСШИРЕНИЕ ТЕРРИТОРИИ");
        matrices.pop();
    }
}
