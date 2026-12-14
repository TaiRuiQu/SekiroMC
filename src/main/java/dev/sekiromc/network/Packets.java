package dev.sekiromc.network;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.Duels;
import dev.sekiromc.combat.Input;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class Packets {
    private Packets() {}

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Command.TYPE, Command.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(State.TYPE, State.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(DuelSound.TYPE, DuelSound.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Command.TYPE, (packet, context) ->
                Duels.input(context.player(), packet));
    }

    /** The duelist hears this cue once, relative to their ears. Bystanders use ordinary world audio. */
    public record DuelSound(Identifier sound, float volume, float pitch) implements CustomPacketPayload {
        public static final Type<DuelSound> TYPE = new Type<>(SekiroMC.id("duel_sound"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DuelSound> CODEC =
                StreamCodec.ofMember(DuelSound::write, DuelSound::new);

        private DuelSound(RegistryFriendlyByteBuf buf) {
            this(buf.readIdentifier(), buf.readFloat(), buf.readFloat());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeIdentifier(sound).writeFloat(volume).writeFloat(pitch);
        }

        @Override public Type<DuelSound> type() { return TYPE; }
    }

    // Key transitions only. Aim, movement limits, collisions and damage are resolved on the server.
    public record Command(Input key, float forward, float strafe, int lock) implements CustomPacketPayload {
        public static final Type<Command> TYPE = new Type<>(SekiroMC.id("input"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Command> CODEC =
                StreamCodec.ofMember(Command::write, Command::new);

        private Command(RegistryFriendlyByteBuf buf) {
            this(buf.readEnum(Input.class), buf.readByte(), buf.readByte(), buf.readVarInt());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeEnum(key).writeByte(Math.round(Math.signum(forward))).writeByte(Math.round(Math.signum(strafe)));
            buf.writeVarInt(lock);
        }

        @Override public Type<Command> type() { return TYPE; }
    }

    public record State(int id, int opponent, Action action, int elapsed, int posture, boolean guarding,
                        int serial, int parryTicks, int buffered, int counterTicks, boolean comboThreat) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(SekiroMC.id("state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                StreamCodec.ofMember(State::write, State::new);

        private State(RegistryFriendlyByteBuf buf) {
            this(buf.readVarInt(), buf.readVarInt(), buf.readEnum(Action.class), buf.readUnsignedByte(),
                    buf.readUnsignedByte(), buf.readBoolean(), buf.readVarInt(), buf.readUnsignedByte(), buf.readVarInt(),
                    buf.readUnsignedByte(), buf.readBoolean());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeVarInt(id).writeVarInt(opponent).writeEnum(action).writeByte(elapsed).writeByte(posture);
            buf.writeBoolean(guarding).writeVarInt(serial).writeByte(parryTicks).writeVarInt(buffered)
                    .writeByte(counterTicks).writeBoolean(comboThreat);
        }

        @Override public Type<State> type() { return TYPE; }
    }
}
