package dev.sekiromc.client.control;

import com.mojang.blaze3d.platform.InputConstants;
import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.client.SekiroClient;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.Input;
import dev.sekiromc.entity.Soldier;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/** Contextual controls. All state lives on the client thread and expires with the equipped blade. */
public final class DuelControls {
    public static final DuelCameraMotion CAMERA = new DuelCameraMotion();
    private static final int LOCK_RANGE = 14;
    private static final int RELEASE_RANGE = 18;
    private static final int OCCLUDED_TICKS = 8;
    private static final EnumSet<Button> held = EnumSet.noneOf(Button.class);
    private static LocalPlayer owner;
    private static CameraType previousView;
    private static Soldier target;
    private static int obscured;
    private static int stepTicks;
    private static boolean running;
    private static float previousBlend;
    private static float blend;

    private DuelControls() {}

    public static void register() {
        ClientTickEvents.START_CLIENT_TICK.register(DuelControls::tick);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // Vanilla turns the torso towards a strafe. Keep the combat stance facing forwards.
            if (target != null && owner == mc.player && owner != null && !mc.isPaused() && inWorld(mc)) {
                // Let the entity tick save its old rotation before turning, so the body can interpolate.
                if (obscured == 0 && target.isAlive()) face(owner, target);
                owner.setYBodyRot(owner.getYRot());
                owner.setYHeadRot(owner.getYRot());
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> leave(mc));
    }

    public static int targetId() {
        return target == null ? -1 : target.getId();
    }

    public static Soldier target() {
        return target;
    }

    public static boolean finishing() {
        return owner != null && CombatVisuals.finishing(owner.getId());
    }

    public static float cameraBlend(float partial) {
        float t = Mth.lerp(partial, previousBlend, blend);
        return t * t * (3 - 2 * t);
    }

    private static boolean equipped(Minecraft mc) {
        return mc != null && mc.player != null && mc.level != null && mc.getConnection() != null
                && mc.getConnection().isAcceptingMessages() && mc.player.isAlive()
                && !mc.player.isSpectator() && CombatVisuals.active(mc.player.getId());
    }

    private static boolean inWorld(Minecraft mc) {
        return mc.gui.screen() == null && mc.gui.overlay() == null && !mc.isPaused()
                && mc.getCameraEntity() == mc.player && !mc.player.isSleeping()
                && !mc.player.isPassenger() && !mc.player.isFallFlying();
    }

    public enum Button { ATTACK, DEFEND, STEP, LOCK, AIR_STEP }

    /** Resolve the actual binding at event time, including keyboard / mouse rebinds. */
    public static Button binding(InputConstants.Key key) {
        Minecraft mc = Minecraft.getInstance();
        if (!equipped(mc) || !inWorld(mc)) return null;
        Options o = mc.options;
        if (o.keyUse.matches(key)) return Button.DEFEND;
        if (o.keyAttack.matches(key)) return Button.ATTACK;
        if (o.keyPickItem.matches(key)) return Button.LOCK;
        if (o.keyShift.matches(key)) return Button.STEP;
        // Pass the first jump and its key repeats to vanilla. Only a new press can stomp.
        if (o.keyJump.matches(key) && (held.contains(Button.AIR_STEP)
                || !o.keyJump.isDown() && canStomp(mc))) return Button.AIR_STEP;
        return null;
    }

    private static boolean canStomp(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player.onGround() || player.getAbilities().flying) return false;
        return !mc.level.getEntitiesOfClass(Soldier.class, player.getBoundingBox().inflate(2.3),
                s -> s.isBoss() && s.isAlive() && (target == null || target == s)
                        && CombatVisuals.incoming(s.getId(), player.getId()) == Action.RED_SWEEP).isEmpty();
    }

    public static void edge(Button button, boolean down) {
        if (!(down ? held.add(button) : held.remove(button))) return;
        Minecraft mc = Minecraft.getInstance();
        switch (button) {
            case ATTACK -> send(down ? Input.ATTACK : Input.RELEASE_ATTACK);
            case DEFEND -> send(down ? Input.GUARD : Input.RELEASE_GUARD);
            case AIR_STEP -> { if (down) send(Input.AIR_STEP); }
            case STEP -> {
                stepTicks = 0;
                if (down) {
                    float forward = axis(mc.options.keyUp, mc.options.keyDown);
                    float left = axis(mc.options.keyLeft, mc.options.keyRight);
                    if (forward == 0 && left == 0) forward = 1;
                    SekiroClient.send(Input.STEP, forward, left, targetId());
                } else {
                    setRunning(false);
                }
            }
            case LOCK -> {
                if (down && !finishing()) {
                    select(target == null ? findTarget(mc) : null);
                    if (target == null) mc.player.setXRot(10);
                }
            }
        }
    }

    private static float axis(KeyMapping positive, KeyMapping negative) {
        return (positive.isDown() ? 1 : 0) - (negative.isDown() ? 1 : 0);
    }

    private static void send(Input key) {
        SekiroClient.send(key, 0, 0, targetId());
    }

    private static void setRunning(boolean next) {
        if (running != next) {
            running = next;
            send(next ? Input.RUN : Input.STOP_RUN);
        }
    }

    public static void releaseButtons() {
        if (held.isEmpty()) return;
        if (equipped(Minecraft.getInstance())) {
            for (Button button : held.clone()) edge(button, false);
        }
        held.clear();
        stepTicks = 0;
        running = false;
    }

    private static void setView(Minecraft mc, CameraType view) {
        boolean changed = mc.options.getCameraType().isFirstPerson() != view.isFirstPerson();
        mc.options.setCameraType(view);
        if (changed) mc.gameRenderer.checkEntityPostEffect(view.isFirstPerson() ? mc.getCameraEntity() : null);
    }

    private static void leave(Minecraft mc) {
        if (previousView != null && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK) {
            setView(mc, previousView);
        }
        previousView = null;
        owner = null;
        target = null;
        CAMERA.reset();
        previousBlend = blend = 0;
        held.clear();
        stepTicks = 0;
        running = false;
    }

    private static void tick(Minecraft mc) {
        if (owner != null && (owner != mc.player || !equipped(mc))) leave(mc);
        if (!equipped(mc)) return;
        if (!inWorld(mc)) {
            releaseButtons();
            if (target != null && !mc.isPaused()) select(null);
            return;
        }
        if (owner == null) {
            owner = mc.player;
            previousView = mc.options.getCameraType();
            setView(mc, CameraType.THIRD_PERSON_BACK);
            // Inputs held while changing hotbar slots belong to the previous item.
            mc.options.keyUse.setDown(false);
            mc.options.keyAttack.setDown(false);
        }
        if (mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
            // Respect a manual F5 override until this weapon is put away.
            previousView = null;
            if (target != null) select(null);
        }
        if (held.contains(Button.STEP)) {
            boolean moving = axis(mc.options.keyUp, mc.options.keyDown) != 0
                    || axis(mc.options.keyLeft, mc.options.keyRight) != 0;
            setRunning(++stepTicks >= Action.DODGE.duration() && moving);
        }
        if (target != null) {
            if (target.isRemoved() || target.level() != mc.level
                    || owner.distanceToSqr(target) > RELEASE_RANGE * RELEASE_RANGE || target.isInvisibleTo(owner)) {
                select(null);
            } else if (!target.isAlive()) {
                // Keep the last framing until the blade is clear. Never follow the falling body.
                if (!finishing()) select(null);
            } else if (owner.hasLineOfSight(target)) {
                obscured = 0;
            } else if (++obscured >= OCCLUDED_TICKS) {
                select(null);
            }
        }
        previousBlend = blend;
        blend = Mth.approach(blend, target == null ? 0 : 1, 1f / 7);
    }

    private static void select(Soldier next) {
        if (target == next) return;
        target = next;
        obscured = 0;
        send(Input.LOCK);
    }

    private static Soldier findTarget(Minecraft mc) {
        var player = mc.player;
        Vec3 forward = player.getLookAngle();
        Soldier best = null;
        double bestScore = -Double.MAX_VALUE;
        var box = player.getBoundingBox().inflate(LOCK_RANGE);
        for (Soldier candidate : mc.level.getEntitiesOfClass(Soldier.class, box)) {
            if (!candidate.isAlive() || candidate.isInvisibleTo(player)) continue;
            var to = candidate.getBoundingBox().getCenter().subtract(player.getEyePosition());
            double alignment = forward.dot(to.normalize());
            double score = alignment - to.length() * 0.014;
            if (alignment < 0.55 || to.lengthSqr() > LOCK_RANGE * LOCK_RANGE || score <= bestScore) continue;
            if (!player.hasLineOfSight(candidate)) continue;
            best = candidate;
            bestScore = score;
        }
        return best;
    }

    private static void face(LocalPlayer player, Soldier foe) {
        Vec3 delta = foe.position().subtract(player.position());
        if (delta.horizontalDistanceSqr() < 0.01) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) Math.toDegrees(Math.atan2(player.getEyeY() - foe.getY(0.68), delta.horizontalDistance()));
        player.setYRot(Mth.approachDegrees(player.getYRot(), yaw, 35f));
        player.setXRot(Mth.approachDegrees(player.getXRot(), pitch, 20f));
        player.setYHeadRot(player.getYRot());
        player.setYBodyRot(player.getYRot());
    }
}
