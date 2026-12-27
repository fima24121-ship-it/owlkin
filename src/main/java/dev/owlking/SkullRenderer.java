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
import net.minecraft.entity.player.PlayerEntity;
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
        root.getChild("hood").render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        boolean heart = entity instanceof PlayerEntity player && OwlKing.hasHeart(player);
        float horn = heart ? 2f : 1f; // the heart doubles the horns
        for (int side = -1; side <= 1; side += 2) {
            matrices.push();
            matrices.translate(side * 3.8f / 16, -9.5f / 16, -1f / 16);
            matrices.scale(horn, horn, horn);
            root.getChild(side < 0 ? "horn_right" : "horn_left").render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }
        matrices.pop();

        matrices.push();
        model.body.rotate(matrices);
        float flap = MathHelper.sin((entity.age) * 0.09f) * 0.18f;
        ModelPart right = root.getChild("right_wing"), left = root.getChild("left_wing");
        if (heart) { // bigger wings that beat while flying
            boolean air = !entity.isOnGround();
            double moving = Math.hypot(entity.getX() - entity.prevX, entity.getZ() - entity.prevZ);
            flap = air ? MathHelper.sin(entity.age * (moving > 0.1 ? 0.55f : 0.25f)) * 0.55f : flap;
        }
        right.yaw = 0.45f + flap;
        left.yaw = -0.45f - flap;
        float size = heart ? 1.5f : 1f;
        vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        root.getChild("plumage").render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        matrices.push();
        matrices.scale(size, size, 1);
        right.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        left.render(matrices, vc, light, OverlayTexture.DEFAULT_UV);
        matrices.pop();
        matrices.pop();
    }

    private static TexturedModelData build() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        ModelPartBuilder skull = ModelPartBuilder.create()
            .uv(0, 0).cuboid(-4.8f, -10, -4.8f, 9.6f, 3, 9.6f)      // dome
            .uv(0, 0).cuboid(-3, -11, -3, 6, 1, 6)
            .uv(0, 0).cuboid(-4.8f, -7, 2.5f, 9.6f, 6, 2.3f)        // back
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
            // cheek bone, heavy brow and a fang
            skull.uv(0, 0).cuboid(x - 2.2f, -2.6f, -5.6f, 4.4f, 1, 1.6f).uv(0, 0).cuboid(x + side * 1.4f - 0.7f, -3.4f, -5.2f, 1.4f, 2.4f, 1.6f)
                .uv(0, 0).cuboid(x - 2.6f, -9.3f, -6.3f, 5.2f, 1, 1.4f).uv(0, 0).cuboid(x - side * 1.8f - 0.6f, -8.9f, -6.6f, 1.2f, 1, 1)
                .uv(64, 0).cuboid(side * 1.2f - 0.3f, -2, -6.6f, 0.6f, 1.6f, 0.6f);
            // round eye: rings of different width
            eyes.uv(0, 32).cuboid(x - 0.7f, -7.5f, -5.5f, 1.4f, 0.5f, 1).uv(0, 32).cuboid(x - 1.3f, -7, -5.7f, 2.6f, 0.7f, 1)
                .uv(0, 32).cuboid(x - 1.6f, -6.3f, -5.9f, 3.2f, 1.6f, 1).uv(0, 32).cuboid(x - 1.3f, -4.7f, -5.7f, 2.6f, 0.7f, 1)
                .uv(0, 32).cuboid(x - 0.7f, -4, -5.5f, 1.4f, 0.5f, 1);
            pupils.uv(64, 0).cuboid(x - 0.3f, -6.6f, -6.1f, 0.6f, 2.2f, 0.2f);
            lids.uv(0, 0).cuboid(x - 1.5f, -7.5f, -5.8f, 3, 4, 1);
            addWing(root, side < 0 ? "right_wing" : "left_wing", side);
        }
        // Ridged black horns, swept back with the tips curving up. Built around their own base.
        float[][] curve = {{0, -1, 2.3f, 2}, {-0.9f, 0.6f, 2f, 2}, {-1.6f, 2.3f, 1.9f, 1.6f}, {-2, 3.7f, 1.6f, 2},
            {-2.2f, 5.4f, 1.5f, 1.4f}, {-2.5f, 6.6f, 1.2f, 2}, {-3.3f, 8.2f, 1.1f, 1.4f}, {-4.5f, 9.2f, 0.9f, 1.1f},
            {-5.9f, 9.7f, 0.7f, 0.9f}, {-7.2f, 9.7f, 0.45f, 0.6f}};
        for (int side = -1; side <= 1; side += 2) {
            ModelPartBuilder horn = ModelPartBuilder.create().uv(64, 0);
            for (int i = 0; i < curve.length; i++) {
                float[] c = curve[i];
                float x = side * i * 0.18f;
                horn.cuboid(x - c[2] / 2, c[0] - c[2] / 2, c[1], c[2], c[2] + 0.3f, c[3]);
                if (i < 7) horn.cuboid(x - c[2] / 2 - 0.2f, c[0] - c[2] / 2 - 0.2f, c[1] + 0.2f, c[2] + 0.4f, c[2] + 0.7f, 0.4f);
            }
            root.addChild(side < 0 ? "horn_right" : "horn_left", horn, ModelTransform.NONE);
        }
        // Black head, so that the player's skin does not show through the eyes.
        root.addChild("hood", ModelPartBuilder.create().uv(64, 0).cuboid(-4, -8, -4, 8, 8, 8, new Dilation(0.53f)),
            ModelTransform.NONE);
        // Feathers flowing from the head onto the shoulders and chest.
        ModelPartData plumage = root.addChild("plumage", ModelPartBuilder.create(), ModelTransform.NONE);
        int n = 0;
        for (int row = 0; row < 3; row++) {
            for (int i = -3; i <= 3; i++) {
                float length = 4.5f - Math.abs(i) * 0.5f - row * 0.5f;
                plumage.addChild("chest" + n++, ModelPartBuilder.create().uv(64, 32).cuboid(-0.7f, 0, 0, 1.4f, length, 0.3f),
                    ModelTransform.of(i * 1.2f, row * 1.8f - 0.5f, -2.4f - (2 - row) * 0.2f, 0, 0, i * -0.12f));
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 6; i++) {
                plumage.addChild("shoulder" + n++, ModelPartBuilder.create().uv(64, 32).cuboid(-0.8f, 0, -0.2f, 1.6f, 4, 0.4f),
                    ModelTransform.of(side * (2 + i * 0.9f), -0.6f, (i % 3 - 1) * 1.6f, 0, 0, side * -(0.6f + i * 0.13f)));
            }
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
