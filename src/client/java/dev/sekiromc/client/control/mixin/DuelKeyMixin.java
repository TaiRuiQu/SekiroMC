package dev.sekiromc.client.control.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.sekiromc.client.control.DuelControls;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
abstract class DuelKeyMixin {
    // Both keyboard and mouse dispatch set before click. Recording edges here catches
    // a complete press/release pair even when no game tick occurred between them.
    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void sekiromc$edge(InputConstants.Key key, boolean down, CallbackInfo ci) {
        var button = DuelControls.binding(key);
        if (button == null) return;
        DuelControls.edge(button, down);
        // Let releases through in case the key was down before the blade was equipped.
        if (down) ci.cancel();
    }

    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void sekiromc$skipVanillaAction(InputConstants.Key key, CallbackInfo ci) {
        if (DuelControls.binding(key) != null) ci.cancel();
    }

    @Inject(method = "releaseAll", at = @At("HEAD"))
    private static void sekiromc$focusLost(CallbackInfo ci) {
        DuelControls.releaseButtons();
    }
}
