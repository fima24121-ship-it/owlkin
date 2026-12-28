package dev.owlking.mixin;

import dev.owlking.Effects;
import dev.owlking.OwlKing;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While flying forward with the heart, the upper body is dragged backwards. */
@Mixin(PlayerEntityRenderer.class)
public abstract class FlightLeanMixin {
    @Inject(method = "setupTransforms(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/util/math/MatrixStack;FFF)V", at = @At("TAIL"))
    private void owlking$lean(AbstractClientPlayerEntity player, MatrixStack matrices, float age, float bodyYaw,
                              float tickDelta, CallbackInfo ci) {
        if (player.isOnGround() || !OwlKing.hasHeart(player)) return;
        matrices.translate(0, 1, 0);
        matrices.multiply(Vec3f.POSITIVE_X.getDegreesQuaternion(-Effects.lean(player, tickDelta) * 28));
        matrices.translate(0, -1, 0);
    }
}
