package dev.owlking.mixin;

import dev.owlking.OwlKing;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While flying forward with the heart, the body leans back. */
@Mixin(PlayerEntityRenderer.class)
public abstract class FlightLeanMixin {
    @Inject(method = "setupTransforms(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/util/math/MatrixStack;FFF)V", at = @At("TAIL"))
    private void owlking$lean(AbstractClientPlayerEntity player, MatrixStack matrices, float age, float bodyYaw,
                              float tickDelta, CallbackInfo ci) {
        if (player.isOnGround() || !OwlKing.hasHeart(player)) return;
        Vec3d moved = new Vec3d(player.getX() - player.prevX, 0, player.getZ() - player.prevZ);
        float speed = (float) MathHelper.clamp(moved.dotProduct(Vec3d.fromPolar(0, bodyYaw)) * 2.5, -1, 1);
        matrices.translate(0, 1, 0);
        matrices.multiply(Vec3f.POSITIVE_X.getDegreesQuaternion(speed * 25));
        matrices.translate(0, -1, 0);
    }
}
