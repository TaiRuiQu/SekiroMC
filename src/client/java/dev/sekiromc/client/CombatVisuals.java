package dev.sekiromc.client;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.Input;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets;
import dev.sekiromc.network.Packets.State;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

public final class CombatVisuals {
    public record Pose(Action action, float progress) {}
    public record Hud(int posture, int targetId, int targetPosture, int staggerTicks,
                      int targetStaggerTicks, boolean guarding, Action action, int actionTicks,
                      boolean counterReady, boolean comboThreat) {}
    private static final Map<Integer, View> VIEWS = new HashMap<>();
    private static int clock;
    static boolean debug;

    private CombatVisuals() {}

    private record View(State packet, int start) {
        int age() { return clock - start; }
        int remaining() { return Math.max(0, packet.action().duration() - age()); }
        boolean counterReady() { return age() - packet.elapsed() < packet.counterTicks(); }
        int stagger() { return packet.action() == Action.STAGGER ? remaining() : 0; }
        Action action() {
            if (remaining() > 0 || packet.action() == Action.GUARD || packet.action() == Action.CHARGE) return packet.action();
            return packet.guarding() ? Action.GUARD : Action.IDLE;
        }
    }

    static void tick() {
        if (++clock % 80 == 0) VIEWS.entrySet().removeIf(e -> e.getValue().age() > 360);
    }

    static void clear() {
        VIEWS.clear();
        clock = 0;
        debug = false;
    }

    static void receive(State packet) {
        VIEWS.put(packet.id(), new View(packet, clock - packet.elapsed()));
    }

    public static boolean active(int id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.getConnection() == null || mc.player == null) return false;
        if (!(mc.level.getEntity(id) instanceof Player p) || !p.isAlive() || p.isSpectator()
                || p.isPassenger() || p.isSwimming() || p.isFallFlying() || p.isSleeping()
                || !p.getMainHandItem().is(SekiroMC.BLADE)) return false;
        return ClientPlayNetworking.canSend(Packets.Command.TYPE);
    }

    public static Pose pose(int id, float partial) {
        View view = VIEWS.get(id);
        if (view == null || view.action() == Action.IDLE) return new Pose(Action.IDLE, 0);
        return new Pose(view.action(), Math.clamp((view.age() + partial) / view.action().duration(), 0f, 1f));
    }

    public static boolean finishing(int id) {
        View view = VIEWS.get(id);
        return view != null && view.action() == Action.FINISHER;
    }

    /** An attack on a different player must not take over our jump key or show a danger prompt. */
    public static Action incoming(int id, int victim) {
        View view = VIEWS.get(id);
        if (view == null || view.packet.opponent() != victim) return Action.IDLE;
        Action move = view.action();
        if (move.perilous() && view.age() > move.impact() + (move == Action.RED_SWEEP ? 4 : 0))
            return Action.IDLE;
        return move;
    }

    public static String diagnostics() {
        if (!debug) return null;
        var v = VIEWS.get(Minecraft.getInstance().player.getId());
        if (v == null) return null;
        var s = v.packet;
        int parry = Math.max(0, s.parryTicks() - v.age() + s.elapsed());
        String buffered = s.buffered() < 0 ? "–" : Input.values()[s.buffered()].name();
        return "%s  %d/%dt   •   hit %s   •   parry %dt   •   next %s".formatted(v.action(),
                Math.min(v.age(), v.action().duration()), v.action().duration(),
                v.action().strikes() ? v.action().impact() : "–", parry, buffered);
    }

    public static Hud hud() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !active(mc.player.getId())) return null;
        View self = VIEWS.get(mc.player.getId());
        int opponent = DuelControls.targetId();
        if (opponent == -1 && self != null) opponent = self.packet.opponent();
        if (!(mc.level.getEntity(opponent) instanceof Soldier s) || !s.isAlive()) opponent = -1;
        View foe = VIEWS.get(opponent);
        return new Hud(self == null ? 0 : self.packet.posture(), opponent,
                foe == null ? 0 : foe.packet.posture(), self == null ? 0 : self.stagger(),
                foe == null ? 0 : foe.stagger(), self != null && self.packet.guarding(),
                self == null ? Action.IDLE : self.action(), self == null ? 0 : self.remaining(),
                self != null && self.counterReady(), foe != null && foe.packet.comboThreat()
                && foe.packet.opponent() == mc.player.getId() && foe.remaining() > 0);
    }
}
