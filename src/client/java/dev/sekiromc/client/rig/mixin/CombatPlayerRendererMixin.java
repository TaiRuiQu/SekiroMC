package dev.sekiromc.client.rig.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.sekiromc.client.rig.CombatRig;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class CombatPlayerRendererMixin extends EntityRenderer<LivingEntity, LivingEntityRenderState> {
    protected CombatPlayerRendererMixin(EntityRendererProvider.Context context) {
        super(context);
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void sekiromc$extract(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        if (entity instanceof Player player && state instanceof AvatarRenderState avatar) {
            CombatRig.extractPlayer(player, avatar, partialTick);
        }
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void sekiromc$submit(LivingEntityRenderState state, PoseStack stack, SubmitNodeCollector collector,
                                 CameraRenderState camera, CallbackInfo ci) {
        if (state instanceof AvatarRenderState avatar && CombatRig.submitPlayer(avatar, stack, collector)) {
            // Preserve vanilla name tags and leashes, bypass the rigid model and its attached layers.
            super.submit(state, stack, collector, camera);
            ci.cancel();
        }
    }
}
