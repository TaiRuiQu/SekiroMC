package dev.sekiromc.client.rig;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.combat.Action;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/** The animation clock is driven by combat state. Render interpolation never moves a hit event. */
final class MotionClips {
    private static final float DEG = (float) Math.PI / 180;
    private static final Map<Action, Key[]> CLIPS = load();
    private static final Map<LivingEntity, Mixer> MIXERS = new WeakHashMap<>();

    private enum Bone {
        ROOT("root"), BODY("body"), HEAD("head"),
        RIGHT_ARM("rightArm"), RIGHT_ELBOW("rightElbow"), LEFT_ARM("leftArm"), LEFT_ELBOW("leftElbow"),
        RIGHT_LEG("rightLeg"), RIGHT_KNEE("rightKnee"), LEFT_LEG("leftLeg"), LEFT_KNEE("leftKnee"), BLADE("blade");

        final String key;
        Bone(String key) { this.key = key; }
    }

    private record Key(float t, Vector3f offset, Quaternionf[] joints) {
        static Key read(JsonObject frame) {
            var joints = new Quaternionf[Bone.values().length];
            for (Bone bone : Bone.values()) {
                var v = vector(frame.getAsJsonArray(bone.key));
                joints[bone.ordinal()] = new Quaternionf().rotationZYX(v.z * DEG, v.y * DEG, v.x * DEG);
            }
            return new Key(frame.get("t").getAsFloat(), vector(frame.getAsJsonArray("offset")), joints);
        }

        private static Vector3f vector(JsonArray a) {
            return a == null ? new Vector3f() :
                    new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
        }

        Key blend(Key to, float amount) {
            var result = new Quaternionf[joints.length];
            for (int i = 0; i < joints.length; i++) {
                result[i] = joints[i].slerp(to.joints[i], amount, new Quaternionf());
            }
            return new Key(0, offset.lerp(to.offset, amount, new Vector3f()), result);
        }

        Quaternionf get(Bone bone) { return joints[bone.ordinal()]; }

        FighterMesh.Skeleton solve() {
            var root = new Matrix4f().translation(offset.x, 12 + offset.y, offset.z).rotate(get(Bone.ROOT));
            var torso = new Matrix4f(root).rotate(get(Bone.BODY));
            var head = new Matrix4f(torso).translate(0, -12, 0).rotate(get(Bone.HEAD));
            var rightArm = limb(torso, -5, -10, 4, Bone.RIGHT_ARM, Bone.RIGHT_ELBOW);
            var leftArm = limb(torso, 5, -10, 4, Bone.LEFT_ARM, Bone.LEFT_ELBOW);
            var rightLeg = limb(root, -2, 0, 6, Bone.RIGHT_LEG, Bone.RIGHT_KNEE);
            var leftLeg = limb(root, 2, 0, 6, Bone.LEFT_LEG, Bone.LEFT_KNEE);
            var blade = new Matrix4f(rightArm.lower()).translate(0, 4.5f, 0).rotate(get(Bone.BLADE));
            return new FighterMesh.Skeleton(torso, head, rightArm, leftArm, rightLeg, leftLeg, blade);
        }

        private FighterMesh.Limb limb(Matrix4f parent, float x, float y, int dy, Bone start, Bone end) {
            var upper = new Matrix4f(parent).translate(x, y, 0).rotate(get(start));
            var joint = new Matrix4f(upper).translate(0, dy, 0);
            var lower = new Matrix4f(joint).rotate(get(end));
            // Both pieces meet the same ring halfway through the joint's rotation.
            joint.rotate(new Quaternionf().slerp(get(end), .5f));
            return new FighterMesh.Limb(upper, joint, lower);
        }
    }

    private static Map<Action, Key[]> load() {
        var result = new EnumMap<Action, Key[]>(Action.class);
        loadFile(result, "/assets/sekiromc/motions.json");
        loadFile(result, "/assets/sekiromc/boss_motions.json");
        Key idle = Objects.requireNonNull(result.get(Action.IDLE), "Missing IDLE")[0];
        Key[] hit = Objects.requireNonNull(result.get(Action.HIT), "Missing HIT");
        result.put(Action.REEL, reel(idle, interpolate(hit, .35f)));
        result.put(Action.CAUGHT, caught(idle, interpolate(hit, .35f),
                interpolate(result.get(Action.STAGGER), .31f)));
        return result;
    }

    private static void loadFile(Map<Action, Key[]> result, String path) {
        try (var reader = new InputStreamReader(Objects.requireNonNull(MotionClips.class.getResourceAsStream(path),
                path), StandardCharsets.UTF_8)) {
            var clips = JsonParser.parseReader(reader).getAsJsonObject();
            for (Action action : Action.values()) {
                if (!clips.has(action.name())) continue;
                var list = clips.getAsJsonArray(action.name());
                if (list.size() < 2) throw new IllegalArgumentException("Incomplete clip " + action);
                Key[] frames = new Key[list.size()];
                for (int i = 0; i < frames.length; i++) {
                    frames[i] = Key.read(list.get(i).getAsJsonObject());
                    if (i > 0 && frames[i - 1].t >= frames[i].t) {
                        throw new IllegalArgumentException("Non-monotonic clip " + action);
                    }
                }
                result.put(action, frames);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read " + path, e);
        }
    }

    private static Key sample(Action action, float time) {
        return interpolate(CLIPS.getOrDefault(action, CLIPS.get(Action.IDLE)), time);
    }

    private static Key interpolate(Key[] clip, float time) {
        int end = 1;
        while (end < clip.length - 1 && time > clip[end].t) end++;
        Key a = clip[end - 1], b = clip[end];
        return a.blend(b, Math.clamp((time - a.t) / (b.t - a.t), 0f, 1f));
    }

    /** The staggered partner straightens into contact, recoils briefly and folds at release. */
    private static Key[] caught(Key idle, Key flinch, Key kneel) {
        int contact = Action.FINISHER.impact(), kick = Action.KICK_TICK;
        int length = Action.CAUGHT.duration();
        Key[] clip = new Key[length + 1];
        for (int tick = 0; tick <= length; tick++) {
            float rise = Math.clamp(tick / (float) (contact - 2), 0f, 1f);
            float hold = Math.clamp((tick - contact) / (float) (kick - contact), 0f, 1f);
            float recoil = tick < contact ? 0 : tick < kick
                    ? .30f + .23f * (float) Math.exp(-hold * 4)
                    : .40f + .60f * Math.min(1, (tick - kick) / 2f);
            float push = Math.max(0, 1 - Math.abs(tick - Action.DRIVE_TICK) / 3f);
            recoil += .17f * push;
            Key pose = kneel.blend(idle, rise * rise * (3 - 2 * rise)).blend(flinch, recoil);
            // Lower the guard away from the center line and let the arms fall apart.
            float loose = rise * (.75f + .25f * recoil);
            pose.get(Bone.RIGHT_ARM).slerp(new Quaternionf().rotationZYX(.38f, .09f, .12f), loose);
            pose.get(Bone.LEFT_ARM).slerp(new Quaternionf().rotationZYX(-.43f, -.08f, .14f), loose);
            pose.get(Bone.RIGHT_ELBOW).slerp(new Quaternionf().rotationX(-.33f), loose);
            pose.get(Bone.LEFT_ELBOW).slerp(new Quaternionf().rotationX(-.27f), loose);
            // Trail the soldier's sword outside the pair so it cannot read as a second thrust.
            pose.get(Bone.BLADE).slerp(new Quaternionf().rotationZYX(.06f, 2.33f, .79f), rise);
            pose.get(Bone.HEAD).rotateX((.28f - recoil * .4f) * rise + .16f * hold * hold - .07f * push);
            clip[tick] = new Key(tick / (float) length, pose.offset, pose.joints);
        }
        return clip;
    }

    /** Bake the soldier's two recovery steps once. The server moves the entity;
     * this layer only shifts weight and counters that travel with the planted foot. */
    private static Key[] reel(Key idle, Key flinch) {
        // Cumulative fraction of the 0.45-block retreat at each tick.
        float[] travel = {0, .06f, .20f, .38f, .50f, .56f, .70f, .88f, 1, 1, 1};
        Key[] clip = new Key[travel.length];
        for (int tick = 0; tick < clip.length; tick++) {
            float t = tick / (float) (clip.length - 1);
            float hit = switch (tick) {
                case 1 -> .85f;
                case 2 -> 1f;
                case 3 -> .59f;
                case 4 -> .14f;
                default -> 0f;
            };
            Key pose = idle.blend(flinch, hit);
            float sway = tick < 8 ? (float) Math.sin(tick * Math.PI / 4) : 0;
            float settle = switch (tick) {
                case 4 -> .8f;
                case 5, 8 -> 1f;
                case 6, 9 -> .45f;
                default -> 0f;
            };
            pose.get(Bone.BODY).rotateX(.15f * settle).rotateZ(.09f * sway);
            pose.get(Bone.HEAD).rotateX(-.10f * settle).rotateZ(-.06f * sway);
            pose.get(Bone.ROOT).set(idle.get(Bone.ROOT));
            pose.offset.set(idle.offset).add(-.78f * sway, .82f * settle - .30f * Math.abs(sway), 0);
            // Left foot catches the first fall. The right foot then reopens the stance.
            float stride = Math.min(travel[tick], 1 - travel[tick]) * (.45f * 16 / .9375f);
            step(idle, pose, Bone.LEFT_LEG, Bone.LEFT_KNEE, stride, Math.max(0, sway) * 2.15f);
            step(idle, pose, Bone.RIGHT_LEG, Bone.RIGHT_KNEE, -stride, Math.max(0, -sway) * 1.85f);
            clip[tick] = new Key(t, pose.offset, pose.joints);
        }
        return clip;
    }

    /** Two six-pixel links. Solve in the idle thigh's local plane so the knee
     * bends in its original direction even as the pelvis moves sideways. */
    private static void step(Key idle, Key pose, Bone thigh, Bone knee, float back, float lift) {
        Vector3f delta = new Vector3f(idle.offset).sub(pose.offset).add(0, -lift, back);
        idle.get(Bone.ROOT).transformInverse(delta);
        idle.get(thigh).transformInverse(delta);
        Vector3f ankle = new Vector3f(0, 6, 0).rotate(idle.get(knee)).add(0, 6, 0).add(delta);
        float bend = (float) Math.acos(Math.clamp(ankle.length() / 12, 0f, 1f));
        ankle.normalize();
        pose.get(thigh).set(idle.get(thigh)).rotateTo(0, 1, 0, ankle.x, ankle.y, ankle.z).rotateX(-bend);
        pose.get(knee).rotationX(2 * bend);
    }

    /** Also used by the offline contact sheet and mesh checks, without booting a client. */
    static FighterMesh.Skeleton preview(Action action, float time) {
        if (!CLIPS.containsKey(action)) throw new IllegalArgumentException("Missing clip " + action);
        return sample(action, time).solve();
    }

    /** Keep the last rendered pose as the source of an interruptible, short cross-fade. */
    private static final class Mixer {
        Action action;
        Key previous;
        Key last;
        float switched;
        float seen;

        Key play(Action next, Key target, float age) {
            if (next != action || age < seen || age - seen > 3) {
                previous = age >= seen && age - seen <= 3 ? last : null;
                switched = age;
                action = next;
            }
            seen = age;
            float duration = switch (next) {
                case IDLE -> 2.4f;
                case BLOCK, DEFLECT, DEFLECT_LEFT, HIT, REEL, THRUST -> .75f;
                default -> 1.35f;
            };
            float t = (age - switched) / duration;
            last = previous == null || t >= 1 ? target : previous.blend(target, t * t * (3 - 2 * t));
            return last;
        }
    }

    static FighterMesh.Skeleton evaluate(LivingEntity entity, float partial) {
        float age = entity.tickCount + partial;
        var pose = CombatVisuals.pose(entity.getId(), partial);
        Action action = pose.action();
        Key frame = sample(action, action == Action.IDLE ? (age % 44) / 44 : pose.progress());
        if (action == Action.IDLE || action == Action.GUARD || action == Action.CHARGE) {
            locomotion(entity, partial, frame, action == Action.IDLE && entity instanceof Player);
        }
        return MIXERS.computeIfAbsent(entity, ignored -> new Mixer()).play(action, frame, age).solve();
    }

    private static void locomotion(LivingEntity entity, float partial, Key frame, boolean freeHands) {
        if (!entity.onGround()) {
            frame.get(Bone.RIGHT_LEG).rotateX(-.48f);
            frame.get(Bone.RIGHT_KNEE).rotateX(.55f);
            frame.get(Bone.LEFT_KNEE).rotateX(.33f);
            return;
        }
        float speed = Math.clamp(entity.walkAnimation.speed(partial), 0, 1);
        if (speed < .01f) return;
        var travel = entity.position().subtract(entity.oldPosition()).horizontal().normalize();
        float yaw = entity.getYRot(partial) * DEG;
        float fwd = (float) (travel.z * Math.cos(yaw) - travel.x * Math.sin(yaw));
        float left = (float) (travel.x * Math.cos(yaw) + travel.z * Math.sin(yaw));
        float phase = entity.walkAnimation.position(partial) * .72f;
        float stride = (float) Math.cos(phase) * speed;
        float lift = (float) Math.sin(phase) * speed;
        frame.get(Bone.RIGHT_LEG).rotateX(-.60f * stride * fwd).rotateZ(-.39f * stride * left);
        frame.get(Bone.LEFT_LEG).rotateX(.60f * stride * fwd).rotateZ(.39f * stride * left);
        frame.get(Bone.RIGHT_KNEE).rotateX(.46f * Math.max(0, -lift));
        frame.get(Bone.LEFT_KNEE).rotateX(.46f * Math.max(0, lift));
        frame.get(Bone.BODY).rotateY(.08f * stride);
        frame.offset.y += .50f * Math.abs(stride);
        if (freeHands) carry(frame, speed, stride * fwd, lift, entity.isSprinting());
    }

    /** Lower the blade outside the right hip and let the left arm counter the stride.
     * Use the filtered walk speed for both the start and the return to the ready pose.
     * Action clips use their own grips and are never affected by this layer. */
    private static void carry(Key frame, float speed, float stride, float lift, boolean sprinting) {
        float moving = Math.clamp((speed - .02f) / .20f, 0f, 1f);
        moving *= moving * (3 - 2 * moving);
        float run = sprinting ? 1 : Math.clamp((speed - .5f) / .43f, 0f, 1f);
        frame.get(Bone.BODY).rotateX(.16f * run * moving);
        var right = new Quaternionf().rotationZYX(.25f, .09f, .18f + .22f * stride);
        var elbow = new Quaternionf().rotationX(-.50f - .17f * run + .08f * lift);
        var left = new Quaternionf().rotationZYX(-.17f, -.12f, .12f - .85f * stride);
        var freeElbow = new Quaternionf().rotationX(-.33f - .49f * run - .14f * lift);
        // Counter-rotate at the wrist so a fast stride cannot dip the tip into the floor.
        var blade = new Quaternionf(frame.get(Bone.ROOT)).mul(frame.get(Bone.BODY))
                .mul(right).mul(elbow).invert().rotateZYX(.14f, .43f + .09f * run, .34f - .11f * run + .06f * lift);
        frame.get(Bone.RIGHT_ARM).slerp(right, moving);
        frame.get(Bone.RIGHT_ELBOW).slerp(elbow, moving);
        frame.get(Bone.LEFT_ARM).slerp(left, moving);
        frame.get(Bone.LEFT_ELBOW).slerp(freeElbow, moving);
        frame.get(Bone.BLADE).slerp(blade, moving);
    }
}
