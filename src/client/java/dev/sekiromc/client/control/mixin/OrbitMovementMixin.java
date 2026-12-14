package dev.sekiromc.client.control.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.combat.DuelGeometry;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
abstract class OrbitMovementMixin {
    @ModifyReturnValue(method = "modifyInput", at = @At("RETURN"))
    private Vec2 sekiromc$orbit(Vec2 input) {
        var target = DuelControls.target();
        if (target == null || input.y < 0 || input.x == 0 && input.y == 0) return input;
        LocalPlayer self = (LocalPlayer) (Object) this;
        if (!self.onGround() || self.isInWater() || self.horizontalCollision) return input;
        Vec3 delta = target.position().subtract(self.position()).horizontal();
        double radius = delta.horizontalDistance();
        // Don't turn holding W into a shove. The first jump, dodges and deliberate
        // paired actions use their own movement, independent of walk input.
        if (input.y > 0) {
            float factor = DuelGeometry.advanceFactor(radius);
            return factor == 1 ? input : new Vec2(input.x, input.y * factor);
        }
        if (radius < 0.8) return input;
        Vec3 forward = delta.normalize();
        Vec3 momentum = self.getDeltaMovement();
        double speed = self.getSpeed();
        if (speed < 0.001 || momentum.horizontalDistance() > 0.25) return input;
        // A straight tangent would spiral away from the target. Account for momentum and
        // the inward component of the next chord while preserving input magnitude.
        double tangent = momentum.x * forward.z - momentum.z * forward.x + input.x * speed;
        double inward = radius - Math.sqrt(Math.max(0, radius * radius - tangent * tangent));
        float ratio = (float) Mth.clamp((inward - momentum.dot(forward)) / speed, -0.3, 0.35);
        return new Vec2(input.x, ratio).normalized().scale(input.length());
    }
}
