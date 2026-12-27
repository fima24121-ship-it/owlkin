package dev.owlking;

import net.fabricmc.fabric.api.client.rendering.v1.ArmorRenderer;
import net.minecraft.client.model.*;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

/** A cavity in the chest with a beating heart inside. */
public class HeartRenderer implements ArmorRenderer {
    private static final Identifier TEXTURE = new Identifier("owlking", "textures/entity/heart.png");
    private ModelPart root;

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider consumers, ItemStack stack, LivingEntity entity,
                       EquipmentSlot slot, int light, BipedEntityModel<LivingEntity> model) {
        if (root == null) root = build().createModel();
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        matrices.push();
        model.body.rotate(matrices);
        root.getChild("cavity").render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        // two quick beats, then a pause
        int t = entity.age % 16;
        float beat = t < 2 ? 1.3f : t >= 3 && t < 5 ? 1.18f : 1f;
        matrices.translate(0, 4 / 16f, -2.7f / 16f);
        matrices.scale(beat, beat, beat);
        root.getChild("heart").render(matrices, vc, 0xF000F0, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    private static TexturedModelData build() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        // body space: chest front at z = -2, y grows downwards
        root.addChild("cavity", ModelPartBuilder.create()
            .uv(32, 0).cuboid(-3, 1.5f, -2.35f, 6, 5.5f, 0.3f)
            .uv(32, 32).cuboid(-3.6f, 1, -2.8f, 7.2f, 0.7f, 0.8f)
            .uv(32, 32).cuboid(-3.6f, 6.9f, -2.8f, 7.2f, 0.7f, 0.8f)
            .uv(32, 32).cuboid(-3.6f, 1.7f, -2.8f, 0.7f, 5.2f, 0.8f)
            .uv(32, 32).cuboid(2.9f, 1.7f, -2.8f, 0.7f, 5.2f, 0.8f), ModelTransform.NONE);
        root.addChild("heart", ModelPartBuilder.create()   // centred on the pivot
            .uv(0, 0).cuboid(-2.2f, -1.6f, -0.6f, 2.2f, 2, 1.4f)
            .uv(0, 0).cuboid(0, -1.6f, -0.6f, 2.2f, 2, 1.4f)
            .uv(0, 0).cuboid(-1.7f, 0.4f, -0.7f, 3.4f, 0.9f, 1.4f)
            .uv(0, 0).cuboid(-1, 1.3f, -0.6f, 2, 0.8f, 1.2f)
            .uv(0, 0).cuboid(-0.4f, 2.1f, -0.5f, 0.8f, 0.6f, 1)
            .uv(32, 32).cuboid(-0.9f, -2.6f, -0.3f, 0.8f, 1.2f, 0.8f)
            .uv(32, 32).cuboid(0.6f, -2.4f, -0.3f, 0.7f, 1, 0.7f)
            .uv(0, 32).cuboid(-0.2f, -1, -0.8f, 0.3f, 2.6f, 0.2f), ModelTransform.NONE);
        return TexturedModelData.of(data, 64, 64);
    }
}
