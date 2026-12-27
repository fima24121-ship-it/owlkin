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
import net.minecraft.util.math.MathHelper;

/** 3D owl skull with blinking eyes and feathered wings. */
public class SkullRenderer implements ArmorRenderer {
    private static final Identifier TEXTURE = new Identifier("owlking", "textures/entity/skull.png");
    private static final Identifier GLOW = new Identifier("owlking", "textures/entity/glow.png");
    private ModelPart root;

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider consumers, ItemStack stack, LivingEntity entity,
                       EquipmentSlot slot, int light, BipedEntityModel<LivingEntity> model) {
        if (root == null) root = build().createModel();
        ModelPart skull = root.getChild("skull"), lids = root.getChild("lids"), eyes = root.getChild("eyes");
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        boolean blink = entity.age % 70 < 4;

        matrices.push();
        model.head.rotate(matrices);
        skull.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        if (blink) lids.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        else {
            eyes.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
            eyes.render(matrices, consumers.getBuffer(RenderLayer.getEyes(GLOW)), 0xF000F0, OverlayTexture.DEFAULT_UV);
            vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
            root.getChild("pupils").render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        }
        matrices.pop();

        matrices.push();
        model.body.rotate(matrices);
        float flap = MathHelper.sin((entity.age) * 0.09f) * 0.18f;
        ModelPart right = root.getChild("right_wing"), left = root.getChild("left_wing");
        right.yaw = 0.45f + flap;
        left.yaw = -0.45f - flap;
        vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        right.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        left.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    private static TexturedModelData build() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        ModelPartBuilder skull = ModelPartBuilder.create()
            .uv(0, 0).cuboid(-4.5f, -10, -4.5f, 9, 3, 9)      // dome
            .uv(0, 0).cuboid(-3, -11, -3, 6, 1, 6)
            .uv(0, 0).cuboid(-4.5f, -7, 2.5f, 9, 6, 2)        // back
            .uv(0, 0).cuboid(-2, -8, -5.5f, 4, 3, 2)          // bridge
            .uv(0, 0).cuboid(-1.5f, -5, -6, 3, 2, 2)
            .uv(64, 0).cuboid(-1.5f, -4, -7, 3, 2, 2)         // black beak
            .uv(64, 0).cuboid(-1, -2.5f, -7.2f, 2, 2, 1)
            .uv(64, 0).cuboid(-0.5f, -1, -7.4f, 1, 2, 1);
        ModelPartBuilder eyes = ModelPartBuilder.create(), pupils = ModelPartBuilder.create(), lids = ModelPartBuilder.create();
        for (int side = -1; side <= 1; side += 2) {
            float x = side * 3.6f;
            // hollow eye tube
            skull.uv(0, 0).cuboid(x - 2.5f, -8.5f, -6, 5, 1, 2).uv(0, 0).cuboid(x - 2.5f, -3.5f, -6, 5, 1, 2)
                .uv(0, 0).cuboid(x - 2.5f, -7.5f, -6, 1, 4, 2).uv(0, 0).cuboid(x + 1.5f, -7.5f, -6, 1, 4, 2);
            // lens-shaped eye: thick in the middle, thin at the edges
            eyes.uv(0, 32).cuboid(x - 1, -7.2f, -5.6f, 2, 1, 1).uv(0, 32).cuboid(x - 1.5f, -6.2f, -5.9f, 3, 1.4f, 1)
                .uv(0, 32).cuboid(x - 1, -4.8f, -5.6f, 2, 1, 1);
            pupils.uv(64, 0).cuboid(x - 0.3f, -6.6f, -6.1f, 0.6f, 2.2f, 0.2f);
            lids.uv(0, 0).cuboid(x - 1.5f, -7.5f, -5.8f, 3, 4, 1);
            addWing(root, side < 0 ? "right_wing" : "left_wing", side);
        }
        root.addChild("skull", skull, ModelTransform.NONE);
        root.addChild("eyes", eyes, ModelTransform.NONE);
        root.addChild("pupils", pupils, ModelTransform.NONE);
        root.addChild("lids", lids, ModelTransform.NONE);
        return TexturedModelData.of(data, 128, 64);
    }

    private static void addWing(ModelPartData root, String name, int side) {
        ModelPartData wing = root.addChild(name, ModelPartBuilder.create(), ModelTransform.pivot(side * 2, 2, 2.5f));
        wing.addChild("bone", ModelPartBuilder.create().uv(0, 0).cuboid(side < 0 ? -14 : 0, -1, 0, 14, 2, 1),
            ModelTransform.of(0, 0, 0, 0, 0, side * -0.45f));
        for (int i = 0; i < 11; i++) {
            float along = 1.5f + i * 1.3f;
            float length = 7 + i * 0.8f;
            // feather: shaft plus two thinner vanes
            wing.addChild("feather" + i, ModelPartBuilder.create()
                    .uv(64, 32).cuboid(-1, 0, 0, 2, length, 0.4f)
                    .uv(64, 32).cuboid(-0.5f, length, 0, 1, 2, 0.4f)
                    .uv(64, 0).cuboid(-0.15f, 0, 0.4f, 0.3f, length, 0.2f),
                ModelTransform.of(side * along, -along * 0.45f, 0.1f * (i % 3), 0, 0, side * -(0.12f + i * 0.09f)));
        }
    }
}
