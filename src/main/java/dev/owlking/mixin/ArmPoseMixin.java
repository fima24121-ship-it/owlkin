package dev.owlking.mixin;

import dev.owlking.Effects;
import dev.owlking.OwlKing;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.model.ModelPart;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Arm gestures: a throw in the slash direction, or both hands folded together. */
@Mixin(BipedEntityModel.class)
public abstract class ArmPoseMixin {
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;

    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void owlking$pose(LivingEntity entity, float a, float b, float c, float d, float e, CallbackInfo ci) {
        if (a == 0 && b == 0 && c == 0 && d == 0 && e == 0) return; // first-person arm: posed separately
        Effects.Pose pose = Effects.POSES.get(entity.getId());
        // While flying with the heart the limbs stay still, except when cutting.
        if (entity instanceof PlayerEntity player && !player.isOnGround() && OwlKing.hasHeart(player)) {
            BipedEntityModel<?> model = (BipedEntityModel<?>) (Object) this;
            rightArm.pitch = leftArm.pitch = 0;
            rightArm.yaw = leftArm.yaw = 0;
            rightArm.roll = 0.18f;
            leftArm.roll = -0.18f;
            model.rightLeg.pitch = 0.12f;
            model.leftLeg.pitch = 0.22f;
        }
        if (pose == null) return;
        if (pose.type == 1 || pose.type == 3) {
            ModelPart arm = pose.type == 3 ? leftArm : rightArm;
            ModelPart other = pose.type == 3 ? rightArm : leftArm;
            arm.pitch = -1.6f - pose.up;
            float sweep = Math.min(1f, pose.ticks / 6f);
            arm.yaw = pose.side * (1.6f - 2.2f * sweep);
            other.pitch = -0.4f;
            other.yaw = -pose.side * 0.8f;
        } else {
            rightArm.pitch = leftArm.pitch = -1.35f;
            rightArm.yaw = -0.65f;
            leftArm.yaw = 0.65f;
        }
    }
}
