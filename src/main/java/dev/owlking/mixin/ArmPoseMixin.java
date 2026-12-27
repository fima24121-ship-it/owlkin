package dev.owlking.mixin;

import dev.owlking.Effects;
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
        Effects.Pose pose = Effects.POSES.get(entity.getId());
        if (pose == null) return;
        if (pose.type == 1) {
            ModelPart arm = pose.side < 0 ? leftArm : rightArm;
            ModelPart other = pose.side < 0 ? rightArm : leftArm;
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
