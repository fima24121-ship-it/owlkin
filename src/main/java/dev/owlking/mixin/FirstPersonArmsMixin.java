package dev.owlking.mixin;

import dev.owlking.Effects;
import dev.owlking.OwlKing;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Moves your own arms in first person while cutting: left, right or both hands together. */
@Mixin(HeldItemRenderer.class)
public abstract class FirstPersonArmsMixin {
    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"), cancellable = true)
    private void owlking$arms(AbstractClientPlayerEntity player, float tickDelta, float pitch, Hand hand,
                              float swingProgress, ItemStack item, float equipProgress, MatrixStack matrices,
                              VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        Effects.Pose pose = Effects.POSES.get(player.getId());
        if (pose == null || player.isInvisible() || !OwlKing.hasPower(player)) return;
        boolean right = hand == Hand.MAIN_HAND;
        float time = MathHelper.clamp((pose.duration - pose.ticks + tickDelta) / Math.max(1, pose.duration), 0, 1);
        boolean both = pose.type == 2;
        boolean acting = both || (pose.type == 1) == right;
        float swing = acting && !both ? time : 0;
        float f = right ? 1 : -1;
        float root = MathHelper.sqrt(swing);
        float wave = MathHelper.sin(swing * (float) Math.PI);

        matrices.push();
        if (both) matrices.translate(-f * 0.34, 0.16, -0.1); // hands brought together
        else if (acting) matrices.translate(pose.side * wave * 0.25, pose.up * wave * 0.3, -wave * 0.2);
        matrices.translate(f * (-0.3f * MathHelper.sin(root * (float) Math.PI) + 0.64f),
            0.4f * MathHelper.sin(root * (float) Math.PI * 2) - 0.6f, -0.4f * wave - 0.72f);
        matrices.multiply(Vec3f.POSITIVE_Y.getDegreesQuaternion(f * 45));
        matrices.multiply(Vec3f.POSITIVE_Y.getDegreesQuaternion(f * MathHelper.sin(root * (float) Math.PI) * 70));
        matrices.multiply(Vec3f.POSITIVE_Z.getDegreesQuaternion(f * MathHelper.sin(swing * swing * (float) Math.PI) * -20));
        matrices.translate(f * -1, 3.6f, 3.5f);
        matrices.multiply(Vec3f.POSITIVE_Z.getDegreesQuaternion(f * 120));
        matrices.multiply(Vec3f.POSITIVE_X.getDegreesQuaternion(200));
        matrices.multiply(Vec3f.POSITIVE_Y.getDegreesQuaternion(f * -135));
        matrices.translate(f * 5.6f, 0, 0);
        PlayerEntityRenderer renderer = (PlayerEntityRenderer) MinecraftClient.getInstance()
            .getEntityRenderDispatcher().<AbstractClientPlayerEntity>getRenderer(player);
        if (right) renderer.renderRightArm(matrices, consumers, light, player);
        else renderer.renderLeftArm(matrices, consumers, light, player);
        matrices.pop();
        ci.cancel();
    }
}
