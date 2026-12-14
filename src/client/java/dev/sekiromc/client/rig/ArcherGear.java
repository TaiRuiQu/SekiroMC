package dev.sekiromc.client.rig;

import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.DuelGeometry;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Lanxian's equipment, in the same pixel space as the articulated skin. */
final class ArcherGear {
    private static final int INK = 0x101d34, NAVY = 0x203552;
    private static final int JADE = 0x10877f, TEAL = 0x105362, FOAM = 0x5ce1c9;
    private static final int BRONZE = 0xb8643b, COPPER = 0xf2a85d, SILK = 0xfff5d9;
    private static final int[] SIDES = {-1, 1};
    private final FighterMesh mesh;

    ArcherGear(FighterMesh mesh) {
        this.mesh = mesh;
    }

    void draw(FighterMesh.Skeleton rig, Action action, float tick) {
        float roll = action == Action.BOW_ROLL ? ease(tick, 16, 19) - ease(tick, 20.5f, 22.5f) : 0;
        dress(rig, roll);
        quiver(rig.body(), roll);
        // The rolling shot puts the bow away before the roll, leaving the
        // blade sheathed until the swordsman comes back up on his feet.
        float carry = switch (action) {
            case BOW_POWER -> ease(tick, 0, 7) - ease(tick, 38, 48);
            case BOW_ROLL -> ease(tick, 0, 4) - ease(tick, 14, 16);
            case BOW_VOLLEY -> ease(tick, 0, 6) - ease(tick, 33, 38);
            default -> 0;
        };
        float sheathed = switch (action) {
            case BOW_POWER -> ease(tick, 0, 3) - ease(tick, 46, 52);
            case BOW_ROLL -> ease(tick, 0, 2) - ease(tick, 22, 24);
            case BOW_VOLLEY -> ease(tick, 0, 3) - ease(tick, 37, 39);
            default -> 0;
        };
        blade(rig, sheathed, action == Action.BOW_ROLL ? tick : 0);
        bow(rig, action, tick, carry, roll);
    }

    private void dress(FighterMesh.Skeleton rig, float roll) {
        var head = rig.head();
        // A swept chignon and split copper brow crest frame the white headband.
        mesh.solid(head, 0, -8.08f, 1.7f, 3.0f, 1.1f, 3.0f, JADE);
        mesh.solid(head, 0, -8.57f, 1.7f, 3.23f, .42f, 3.18f, COPPER);
        mesh.solid(head, 0, -9.41f, 2.2f, 2.7f, 1.41f, 3.65f, INK);
        mesh.solid(head, 0, -6.32f, 0, 8.51f, 1.3f, 8.56f, TEAL);
        mesh.solid(head, 0, -6.52f, 0, 8.61f, .46f, 8.67f, SILK);
        var crest = new Matrix4f(head).translate(0, -6.44f, -4.47f).rotateZ(.7854f);
        mesh.solid(crest, 0, 0, 0, 1.89f, 1.89f, .51f, COPPER);
        mesh.solid(crest, 0, 0, -.30f, 1.07f, 1.07f, .26f, JADE);
        mesh.solid(crest, 0, 0, -.48f, .64f, .64f, .18f, FOAM);

        var body = rig.body();
        mesh.solid(body, 0, -11.14f, 0, 8.59f, 1.72f, 5.17f, TEAL);
        mesh.solid(body, 0, -1.68f, 0, 8.82f, 1.7f, 4.8f, NAVY);
        mesh.solid(body, 0, -1.58f, 0, 8.94f, .5f, 4.99f, SILK);
        mesh.solid(body, 0, -1.64f, -2.62f, 2.2f, 1.36f, .42f, BRONZE);
        mesh.solid(body, 0, -1.64f, -2.89f, 1.53f, .8f, .22f, COPPER);
        for (int side : SIDES) {
            rod(head, side * .71f, -6.67f, -4.48f, side * 3.07f, -7.72f, -4.44f, .56f, COPPER);
            rod(head, side * 3, -7.71f, -4.44f, side * 3.65f, -8.81f, -4.23f, .38f, COPPER);
            mesh.solid(head, side * 3.61f, -4.58f, -4.09f, .65f, 2.68f, .36f, INK);
            mesh.solid(head, side * 4.13f, -2.07f, -.43f, .45f, 1.6f, .87f, COPPER);
            rod(head, side * .46f, -6.54f, 4.41f - roll, side * 2.79f, -2.91f, 5.21f - roll, .66f, SILK);

            // White ropes cross above the raised copper knot.
            rod(body, side * 3.28f, -11.23f, -2.68f, 0, -8.64f, -2.53f, .59f, SILK);
            var arm = side < 0 ? rig.rightArm() : rig.leftArm();
            var pad = new Matrix4f(arm.upper()).translate(side * 1.14f, -.91f, 0);
            pad.translateLocal(0, -.53f * roll, 0);
            mesh.solid(pad, 0, 0, 0, 5.27f, 2.83f, 5.6f, NAVY);
            mesh.solid(pad, 0, -1.29f, 0, 5.33f, .61f, 5.69f, JADE);
            mesh.solid(pad, 0, -1.59f, 0, 5.35f, .32f, 5.75f, COPPER);
            mesh.solid(pad, 0, .68f, 0, 5.44f, .78f, 5.73f, TEAL);
            mesh.solid(pad, 0, 1.27f, 0, 5.52f, .44f, 5.86f, BRONZE);
            // A stepped cloud scroll across the face of each shoulder plate.
            mesh.solid(pad, side * .45f, -.55f, -2.87f, 1.65f, .44f, .19f, COPPER);
            mesh.solid(pad, side * 1.15f, -.08f, -2.87f, .41f, .75f, .19f, COPPER);
            mesh.solid(pad, side * .33f, .4f, -2.96f, 2.07f, .36f, .19f, COPPER);
            mesh.solid(pad, side * -.94f, .11f, -2.97f, .49f, .78f, .19f, COPPER);
            var crestPin = new Matrix4f(pad).translate(0, 0, 2.87f).rotateZ(.7854f);
            mesh.solid(crestPin, 0, 0, 0, 1.73f, 1.73f, .42f, COPPER);
            mesh.solid(crestPin, 0, 0, .27f, .91f, .91f, .25f, JADE);
            for (int i = -1; i <= 1; i++) {
                var fringe = new Matrix4f(pad).translate(side * 2.54f, 1.23f, 1.57f * i)
                        .rotateZ(-side * (.19f + .045f * i));
                // The cords follow the plate, but the weighted ends hang down.
                Vector3f down = fringe.transformDirection(0, 1, 0, new Vector3f());
                Vector3f hanging = new Vector3f(down).add(side * .22f, .67f, .14f).normalize();
                fringe.rotateLocal(new Quaternionf().rotationTo(down, hanging));
                fringe.setTranslation(pad.transformPosition(side * 2.54f, 1.23f, 1.57f * i, new Vector3f()));
                float h = i == 0 ? 4.44f : 3.57f;
                mesh.solid(fringe, 0, h * .5f, 0, .64f, h, 1.21f, i == 0 ? JADE : TEAL);
                mesh.solid(fringe, 0, h - .5f, 0, .72f, .37f, 1.25f, i == 0 ? SILK : FOAM);
            }
            mesh.solid(arm.lower(), 0, 3.32f, 0, 4.21f, .55f, 4.23f, BRONZE);
            var thigh = (side < 0 ? rig.rightLeg() : rig.leftLeg()).upper();
            mesh.solid(thigh, side * 1.92f, 1.6f, 0, .78f, 4.31f, 4.65f, TEAL);
            mesh.solid(thigh, side * 1.92f, 3.47f, 0, .85f, .41f, 4.78f, COPPER);
        }
        var knot = new Matrix4f(body).translate(0, -8.7f, -2.88f).rotateZ(.7854f);
        mesh.solid(knot, 0, 0, 0, 1.65f, 1.65f, .42f, COPPER);
        mesh.solid(knot, 0, 0, -.26f, .86f, .86f, .24f, TEAL);
    }

    private void quiver(Matrix4f torso, float roll) {
        var back = new Matrix4f(torso).translate(-1.4f, -6.9f, 3.62f - 1.07f * roll)
                .rotateZ(-.51f - .23f * roll).translateLocal(0, -.98f * roll, 0);
        mesh.solid(back, 0, 0, 0, 3.77f, 11.67f, 2.64f, NAVY);
        mesh.solid(back, 0, -4.95f, 0, 4.04f, .96f, 2.93f, COPPER);
        mesh.solid(back, 0, 4.82f, 0, 4.04f, .82f, 2.93f, BRONZE);
        for (int i = -1; i <= 1; i++) {
            var shaft = new Matrix4f(back).translate(i * 1.2f, -5.77f, 0).rotateZ(.063f * i);
            float h = i == 0 ? 8.51f : 7.47f;
            mesh.solid(shaft, 0, -h / 2, 0, .39f, h, .39f, COPPER);
            mesh.solid(shaft, 0, -h + 1.51f, 0, .93f, 2.02f, .83f, SILK);
            mesh.solid(shaft, 0, -h + 2.01f, 0, 1, .54f, .92f, JADE);
        }
    }

    private void blade(FighterMesh.Skeleton rig, float sheathed, float rollTick) {
        // The belt pivots out to the side when the back meets the floor.
        float tuck = ease(rollTick, 14.6f, 16) - ease(rollTick, 21.44f, 22.85f);
        float swing = ease(rollTick, 18.2f, 19.9f) - ease(rollTick, 21.1f, 22.45f);
        var scabbard = new Matrix4f(rig.body()).translate(4.39f, -1.62f, -4.01f + tuck * 2.61f)
                .rotateY(3.25f + swing * 1.48f).rotateX(.21f - .17f * tuck);
        float depth = DuelGeometry.BOSS_BLADE + .09f;
        scabbard = FighterMesh.clearFloor(scabbard, depth + 2.22f, 1.13f);
        mesh.solid(scabbard, 0, 0, -2.07f - depth / 2, 1.16f, 1.59f, depth, INK);
        mesh.solid(scabbard, 0, 0, -2.73f, 1.34f, 1.88f, .83f, COPPER);
        mesh.solid(scabbard, 0, 0, -6.42f, 1.26f, 1.71f, 5.72f, TEAL);
        mesh.solid(scabbard, 0, 0, -9.27f, 1.34f, 1.83f, .55f, COPPER);
        mesh.solid(scabbard, 0, 0, .28f - depth, 1.28f, 1.71f, .5f, JADE);
        mesh.solid(scabbard, 0, 0, -1.52f - depth, 1.34f, 1.77f, 1.39f, BRONZE);
        if (sheathed >= 1) {
            mesh.hilt(scabbard, true);
        } else if (sheathed <= 0) {
            mesh.sword(rig.blade(), true);
        } else {
            var hilt = blend(rig.blade(), scabbard, sheathed);
            // Keep the hilt rigid while the visible length recedes into the sheath.
            mesh.hilt(hilt, true);
            float length = DuelGeometry.BOSS_BLADE * (1 - sheathed);
            if (length > .05f) mesh.solid(hilt, 0, 0, -2 - length / 2, .37f, 1.3f, length, 0xb6dee3);
        }
    }

    private void bow(FighterMesh.Skeleton rig, Action action, float tick, float carry, float roll) {
        var back = new Matrix4f(rig.body()).translate(2.06f - .86f * roll, -5.88f + 1.15f * roll, 5.91f - 2.67f * roll)
                .rotateZ(.99f + .60f * roll).rotateY(-1.5708f);
        if (roll > 0) back.m31(Math.min(back.m31(), 22.04f));
        var bow = back;
        var nock = new Vector3f(0, 0, 3.96f);
        float tension = 0;
        if (carry > 0) {
            Vector3f hand = rig.leftArm().lower().transformPosition(0, 4.5f, 0, new Vector3f());
            // Tilt the lower limb out while bringing the bow through a low stance.
            float ready = action == Action.BOW_POWER ? 7 : action == Action.BOW_ROLL ? 4 : 6;
            float tilt = action == Action.BOW_ROLL ? 0 : .42f * (1 - ease(tick, ready + 1, ready + 4));
            var held = new Matrix4f().translation(hand).rotateZ(.18f + tilt);
            bow = blend(back, held, carry);
            // The grip comes round the outside of the left shoulder.
            float arc = 4 * carry * (1 - carry);
            bow.translateLocal(7.74f * arc, -2.1f * arc, 0);

            for (int release = 0; release < action.duration(); release++) {
                if (!action.releaseArrow(release)) continue;
                if (tick < release + .72f) {
                    tension = ease(tick, ready, ready + 1.42f) * (1 - ease(tick, release, release + .72f));
                    Vector3f pull = rig.rightArm().lower().transformPosition(0, 4.5f, 0, new Vector3f());
                    new Matrix4f(bow).invert().transformPosition(pull);
                    nock.lerp(pull, tension);
                    if (tick < release && tension > .08f) arrow(bow, nock);
                    break;
                }
                ready = release + .88f;
            }
        }

        mesh.solid(bow, 0, 0, 0, 1.03f, 5.92f, 1.16f, INK);
        float bend = Math.clamp((nock.z - 3.96f) * .28f, 0, 2.8f);
        for (int side : SIDES) {
            float end = side * (14.9f - .62f * bend);
            float z = 3.96f + bend;
            mesh.solid(bow, 0, side * 2.51f, 0, 1.23f, .68f, 1.32f, COPPER);
            rod(bow, 0, side * 2.82f, 0, 0, side * 6.92f, .29f + bend * .16f, 1.04f, TEAL);
            rod(bow, 0, side * 6.92f, .29f + bend * .16f, 0, side * 10.07f, z * .51f, .92f, JADE);
            rod(bow, 0, side * 10.07f, z * .51f, 0, end - side * 1.64f, z + .56f, .79f, NAVY);
            rod(bow, 0, end - side * 1.64f, z + .56f, 0, end, z, .62f, COPPER);
            mesh.solid(bow, 0, side * 6.92f, .29f + bend * .16f, 1.13f, .55f, 1.21f, SILK);
            rod(bow, 0, end, z, nock.x, nock.y, nock.z, .184f, tension > .5f ? 0xb9fff4 : SILK);
        }
    }

    private void arrow(Matrix4f bow, Vector3f nock) {
        Vector3f aim = new Vector3f(-.73f, 0, 0).sub(nock);
        if (aim.lengthSquared() < .01f) return;
        var shaft = new Matrix4f(bow).translate(nock)
                .rotate(new Quaternionf().rotationTo(0, 0, -1, aim.x, aim.y, aim.z));
        mesh.solid(shaft, 0, 0, -9.2f, .35f, .35f, 18.4f, COPPER);
        mesh.solid(shaft, 0, 0, -2.04f, .55f, 1.19f, 2.21f, SILK);
        mesh.solid(shaft, 0, 0, -18.54f, .72f, 1.01f, 1.21f, FOAM);
        mesh.solid(shaft, 0, 0, -19.48f, .48f, .56f, .77f, SILK);
    }

    private static Matrix4f blend(Matrix4f a, Matrix4f b, float t) {
        Vector3f p = a.getTranslation(new Vector3f()).lerp(b.getTranslation(new Vector3f()), t);
        Quaternionf r = a.getNormalizedRotation(new Quaternionf()).slerp(b.getNormalizedRotation(new Quaternionf()), t);
        return new Matrix4f().translationRotate(p, r);
    }

    private void rod(Matrix4f frame, float ax, float ay, float az, float bx, float by, float bz, float w, int rgb) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < .001f) return;
        var local = new Matrix4f(frame).translate(ax, ay, az)
                .rotate(new Quaternionf().rotationTo(0, 1, 0, dx, dy, dz));
        mesh.solid(local, 0, length * .5f, 0, w, length + .08f, w, rgb);
    }

    private static float ease(float tick, float from, float to) {
        float t = Math.clamp((tick - from) / (to - from), 0f, 1f);
        return t * t * (3 - 2 * t);
    }
}
