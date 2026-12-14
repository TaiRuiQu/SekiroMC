package dev.sekiromc.client.control.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.sekiromc.client.control.DuelControls;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
abstract class DuelMouseMixin {
    // Preserve sensitivity, smoothing and invert settings. Manual look never steers combat inputs.
    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void sekiromc$look(LocalPlayer player, double dx, double dy, Operation<Void> turn) {
        if (DuelControls.finishing()) return;
        if (DuelControls.target() != null) DuelControls.CAMERA.look(dx, dy);
        else turn.call(player, dx, dy);
    }
}
