package dev.owlking;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.model.*;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3f;

/** The white owl skull and the red rocks of the domain. Coordinates: y up, +z forward, 1 unit = 3/16 block. */
public final class DomainModel {
    private static final Identifier TEXTURE = new Identifier("owlking", "textures/entity/domain.png");
    private static ModelPart root;
    private static int count;

    public static void render(WorldRenderContext context, MatrixStack matrices, Vec3d center, float yaw, boolean heart, float rise) {
        if (root == null) root = build().createModel();
        VertexConsumer vc = context.consumers().getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        matrices.push();
        matrices.translate(center.x, center.y, center.z);
        matrices.multiply(Vec3f.POSITIVE_Y.getDegreesQuaternion(-yaw));
        matrices.push();
        matrices.scale(3, 3 * rise, 3);
        root.getChild("skull").render(matrices, vc, 0xC000C0, OverlayTexture.DEFAULT_UV);
        if (heart) root.getChild("eyes").render(matrices, vc, 0xF000F0, OverlayTexture.DEFAULT_UV);
        matrices.pop();
        for (int i = 0; i < 48; i++) { // red rocks around the edge of the territory
            double a = i * Math.PI / 24;
            matrices.push();
            matrices.translate(Math.cos(a) * 38.5, 0, Math.sin(a) * 38.5);
            matrices.multiply(Vec3f.POSITIVE_Y.getDegreesQuaternion(i * 67));
            float size = 3 + (i * 7 % 5) * 0.8f;
            matrices.scale(size, size * rise, size);
            root.getChild("rock").render(matrices, vc, 0xA000A0, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }
        matrices.pop();
    }

    private static void box(ModelPartData parent, int u, int v, float x, float y, float z, float dx, float dy, float dz) {
        parent.addChild("p" + count++, ModelPartBuilder.create().uv(u, v).cuboid(x, y, z, dx, dy, dz), ModelTransform.NONE);
    }

    private static void tilted(ModelPartData parent, int u, int v, float px, float py, float pz,
                               float dx, float dy, float dz, float pitch, float yaw, float roll) {
        parent.addChild("p" + count++, ModelPartBuilder.create().uv(u, v).cuboid(-dx / 2, 0, -dz / 2, dx, dy, dz),
            ModelTransform.of(px, py, pz, pitch, yaw, roll));
    }

    private static TexturedModelData build() {
        ModelData data = new ModelData();
        ModelPartData skull = data.getRoot().addChild("skull", ModelPartBuilder.create(), ModelTransform.NONE);
        ModelPartData rock = data.getRoot().addChild("rock", ModelPartBuilder.create(), ModelTransform.NONE);
        // black eyes with red pupils, only with the heart
        ModelPartData eyes = data.getRoot().addChild("eyes", ModelPartBuilder.create(), ModelTransform.NONE);
        for (int s = -1; s <= 1; s += 2) {
            box(eyes, 128, 0, s * 15 - 5, 18, -9.5f, 10, 10, 2);
            box(eyes, 128, 128, s * 15 - 2, 21, -7.4f, 4, 4, 0.5f);
            box(eyes, 128, 0, s * 15 - 0.5f, 21.5f, -7, 1, 3, 0.3f);
        }
        // cranium and brow
        box(skull, 0, 0, -12, 14, -18, 24, 18, 10);
        box(skull, 0, 0, -10, 32, -17, 20, 3, 9);
        box(skull, 0, 0, -6, 35, -15, 12, 2, 6);
        box(skull, 0, 0, -9, 25, -9, 18, 7, 4);
        box(skull, 0, 0, -9, 10, -16, 18, 4, 8);
        // upper beak with black hook
        box(skull, 0, 0, -7, 24, -5, 14, 4, 6);
        box(skull, 0, 0, -5, 23, 1, 10, 4, 6);
        box(skull, 128, 0, -3.5f, 22, 7, 7, 4, 5);
        box(skull, 128, 0, -2, 19, 10, 4, 5, 4);
        box(skull, 128, 0, -1, 15, 12, 2, 5, 2);
        // lower jaw: the floor on which the caster stands
        box(skull, 0, 0, -9, 8, -10, 18, 3, 10);
        box(skull, 0, 0, -7, 8, 0, 14, 3, 6);
        box(skull, 0, 0, -5, 8, 6, 10, 3, 5);
        box(skull, 128, 0, -3, 8, 11, 6, 3, 4);
        for (int s = -1; s <= 1; s += 2) {
            float x = s * 15;
            // hollow eye tubes with glowing red pupils
            box(skull, 0, 0, x - 6, 27, -12, 12, 3, 9);
            box(skull, 0, 0, x - 6, 16, -12, 12, 3, 9);
            box(skull, 0, 0, x - 7, 19, -12, 3, 8, 9);
            box(skull, 0, 0, x + 4, 19, -12, 3, 8, 9);
            box(skull, 128, 0, x - 4, 19, -11, 8, 8, 1);
            box(skull, 128, 128, x - 1.5f, 21.5f, -10, 3, 3, 1);
            box(skull, 128, 128, x - 0.5f, 20, -9.5f, 1, 6, 0.5f);
            // horns curving up and forward
            tilted(skull, 128, 0, s * 9, 33, -13, 4, 9, 4, 0, 0, s * -0.6f);
            tilted(skull, 128, 0, s * 14, 40, -13, 3, 7, 3, 0.3f, 0, s * -0.2f);
            tilted(skull, 128, 128, s * 15.3f, 46, -11, 1.5f, 5, 1.5f, 0.8f, 0, s * 0.3f);
            // jaw struts, teeth and ribs
            tilted(skull, 0, 0, s * 10, 10, -8, 3, 14, 3, 0, 0, s * -0.3f);
            for (int i = 0; i < 6; i++) {
                float tx = s * (8 - i * 1.1f), tz = -5 + i * 3.3f;
                tilted(skull, 0, 0, tx, 11, tz, 1.2f, 3 + i % 2, 1.2f, 0, 0, 0);
                tilted(skull, 128, 128, tx * 0.7f, 23.5f, tz + 1, 0.8f, 2, 0.8f, (float) Math.PI, 0, 0);
            }
            for (int i = 0; i < 4; i++) {
                float z = -16 - i * 5;
                tilted(skull, 0, 0, s * 9, 0, z, 2.5f, 13 - i, 2.5f, 0, 0, s * -0.55f);
                tilted(skull, 0, 0, s * (15.5f - i * 0.5f), 11 - i, z, 2, 10 - i, 2, 0, 0, s * 0.5f);
            }
        }
        for (int i = 0; i < 7; i++) { // spine with red spikes
            box(skull, 0, 0, -3, 13 - i * 1.6f, -23 - i * 4, 6, 4, 3);
            tilted(skull, 128, 128, 0, 17 - i * 1.6f, -21.5f - i * 4, 1, 5 - i * 0.4f, 1, -0.4f, 0, 0);
        }
        // red stones under the skull
        for (int i = 0; i < 26; i++) {
            double a = i * 2.4, r = 5 + (i % 7) * 2.6;
            float size = 4 + i % 4 * 1.5f;
            tilted(skull, 0, 128, (float) (Math.cos(a) * r), -1, (float) (Math.sin(a) * r - 4),
                size, size * (r < 12 ? 1.5f : 0.9f), size, (i % 3 - 1) * 0.2f, i * 0.7f, (i % 5 - 2) * 0.12f);
        }
        // one rock cluster, used around the rim
        box(rock, 0, 128, -5, 0, -4, 10, 6, 8);
        tilted(rock, 0, 128, -2, 3, 0, 5, 11, 5, 0.15f, 0.6f, 0.2f);
        tilted(rock, 0, 128, 4, 2, 1, 4, 8, 4, -0.2f, 1.2f, -0.35f);
        tilted(rock, 128, 128, -2, 13, 1.5f, 1.2f, 3, 1.2f, 0.15f, 0, 0.2f);
        return TexturedModelData.of(data, 256, 256);
    }
}
