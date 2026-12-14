package dev.sekiromc.client.control.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.client.control.DuelCameraMotion;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.combat.Action;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class DuelCameraMixin {
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Unique private Vec3 sekiromc$focus;
    @Unique private int sekiromc$side;

    // Guard, stagger and dash all change movement speed. Keep those rapid changes
    // out of the lens while locked; vanilla continues to ease its FOV multiplier.
    @ModifyExpressionValue(method = "tickFov", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/AbstractClientPlayer;getFieldOfViewModifier(ZF)F"))
    private float sekiromc$stableLens(float original) {
        return DuelControls.target() == null && !DuelControls.finishing() ? original : 1f;
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/entity/ClientAvatarState;getInterpolatedBob(F)F"))
    private float sekiromc$steadySteps(float original) {
        Camera camera = (Camera) (Object) this;
        if (camera.entity() != Minecraft.getInstance().player || !camera.isDetached()) return original;
        return DuelControls.target() != null || DuelControls.finishing() ? 0 : original;
    }

    // Orient and size the boom before vanilla traces its eight camera collision rays.
    @WrapOperation(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float sekiromc$overhead(Camera camera, float distance, Operation<Float> original, float partial) {
        float blend = DuelControls.cameraBlend(partial);
        Minecraft mc = Minecraft.getInstance();
        var motion = DuelControls.CAMERA;
        boolean finishing = DuelControls.finishing();
        if (!finishing) sekiromc$side = 0;
        if ((blend <= 0 && !finishing) || mc.player == null || camera.entity() != mc.player
                || mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
            motion.reset();
            sekiromc$side = 0;
            return original.call(camera, distance);
        }

        Vec3 eye = camera.position();
        float vanillaYaw = camera.yRot(), vanillaPitch = camera.xRot();
        var target = DuelControls.target();
        boolean tracking = target != null && target.isAlive();
        Vec3 to = tracking ? target.getPosition(partial).add(0, target.getBbHeight() * .56, 0).subtract(eye) : Vec3.ZERO;
        motion.frame((double) mc.player.tickCount + partial, vanillaYaw, tracking ? to.horizontalDistance() : -1,
                to.y, Math.toDegrees(Math.atan2(-to.x, to.z)));
        double range = motion.range();
        float yaw = (float) motion.yaw(vanillaYaw, blend);
        float pitch = Mth.lerp(blend, vanillaPitch, (float) motion.elevation());

        double lead = range > .01 ? 4 * Math.tanh(.65 * range / 4) / range : .65;
        Vec3 aim = Vec3.directionFromRotation(0, yaw).scale(range * lead).add(0, motion.height() * lead, 0);
        Vec3 straight = Vec3.directionFromRotation(vanillaPitch, yaw).scale(aim.length());
        Vec3 focus = straight.lerp(aim, blend);
        float near = (float) (1 / (1 + Mth.square(Math.max(0, range - 1.35) / 2.8)));
        float lens = (float) (.70 / Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)));
        float framing = (1.28f - .08f * near) * Mth.clamp(lens, .94f, 1.35f);
        float length = distance * Mth.lerp(blend, 1f, framing);

        if (finishing) {
            double age = CombatVisuals.pose(mc.player.getId(), partial).progress() * Action.FINISHER.duration();
            float close = (float) DuelCameraMotion.closeUp(age);
            float lateral = 1.34f * Mth.clamp(lens, .9f, 1.65f);
            float tight = (float) Math.hypot(Math.hypot(lateral, .48), .17);
            float sideAngle = 90 + (float) Math.toDegrees(Math.atan2(.48, lateral));
            float sidePitch = (float) -Math.toDegrees(Math.asin(.17 / tight));
            // Choose a clear side once. Never oscillate between sides while the shot plays.
            if (close > 0 && sekiromc$side == 0) {
                setRotation(vanillaYaw - sideAngle, sidePitch);
                if (original.call(camera, tight) > tight * .9f) sekiromc$side = -1;
                else {
                    setRotation(vanillaYaw + sideAngle, sidePitch);
                    sekiromc$side = original.call(camera, tight) > tight * .9f ? 1 : 2;
                }
            }
            if (Math.abs(sekiromc$side) == 1) {
                // Travel directly to the side of the midpoint instead of orbiting the player.
                Vec3 side = Vec3.directionFromRotation(sidePitch, vanillaYaw + sekiromc$side * sideAngle).scale(tight);
                Vec3 boom = Vec3.directionFromRotation(pitch, yaw).scale(length).lerp(side, close);
                length = (float) boom.length();
                yaw = (float) Math.toDegrees(Math.atan2(-boom.x, boom.z));
                pitch = (float) Math.toDegrees(Math.atan2(-boom.y, boom.horizontalDistance()));
            } else length = Mth.lerp(close, length, Math.max(2.65f, tight));
            Vec3 contact = Vec3.directionFromRotation(0, vanillaYaw).scale(.55).add(0, -.45, 0);
            focus = focus.lerp(contact, close);
        }
        sekiromc$focus = eye.add(focus);
        setRotation(yaw, pitch);
        return motion.limit(length, original.call(camera, length));
    }

    @Inject(method = "alignWithEntity", at = @At("RETURN"))
    private void sekiromc$frameBoth(float partial, CallbackInfo ci) {
        if (sekiromc$focus == null) return;
        Camera camera = (Camera) (Object) this;
        Vec3 look = sekiromc$focus.subtract(camera.position());
        sekiromc$focus = null;
        float yaw = look.horizontalDistanceSqr() < 1e-6 ? camera.yRot()
                : (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        setRotation(yaw, (float) Math.toDegrees(Math.atan2(-look.y, look.horizontalDistance())));
    }
}
