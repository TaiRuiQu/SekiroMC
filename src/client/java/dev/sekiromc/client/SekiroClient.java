package dev.sekiromc.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.client.hud.CombatHud;
import dev.sekiromc.client.rig.CombatRig;
import dev.sekiromc.combat.Input;
import dev.sekiromc.network.Packets;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

public final class SekiroClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        CombatRig.register();
        DuelControls.register();
        CombatHud.register();
        var debug = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.sekiromc.debug", InputConstants.KEY_F8, KeyMapping.Category.GAMEPLAY));
        ClientPlayNetworking.registerGlobalReceiver(Packets.State.TYPE, (packet, context) -> CombatVisuals.receive(packet));
        ClientPlayNetworking.registerGlobalReceiver(Packets.DuelSound.TYPE, (packet, context) ->
                context.client().getSoundManager().play(new SimpleSoundInstance(
                        packet.sound(), SoundSource.PLAYERS, packet.volume(), packet.pitch(),
                        SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                        0, 0, 0, true)));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> CombatVisuals.clear());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level != null && !mc.isPaused() && mc.level.tickRateManager().runsNormally()) CombatVisuals.tick();
            while (debug.consumeClick()) CombatVisuals.debug = !CombatVisuals.debug;
        });
    }

    public static void send(Input key, float forward, float strafe, int targetId) {
        if (ClientPlayNetworking.canSend(Packets.Command.TYPE)) {
            ClientPlayNetworking.send(new Packets.Command(key, forward, strafe, targetId));
        }
    }
}
