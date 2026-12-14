package dev.sekiromc.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.DuelGeometry;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Model-space units are skin pixels. Adjacent sections of each limb share a ring of vertices. */
final class FighterMesh {
    record Skin(boolean slim, boolean hat, boolean jacket, boolean rightSleeve, boolean leftSleeve,
                boolean rightPants, boolean leftPants) {}

    record Limb(Matrix4f upper, Matrix4f joint, Matrix4f lower) {}
    record Skeleton(Matrix4f body, Matrix4f head, Limb rightArm, Limb leftArm, Limb rightLeg,
                    Limb leftLeg, Matrix4f blade) {}

    private final PoseStack.Pose pose;
    private final VertexConsumer vertices;
    private final int light;
    private final int overlay;
    private final Vector3f normal = new Vector3f();
    private final Vector3f tangent = new Vector3f();
    private final Vector3f[] start = ring();
    private final Vector3f[] bend = ring();
    private final Vector3f[] end = ring();
    private int colour;

    FighterMesh(PoseStack.Pose pose, VertexConsumer vertices, int light, int overlay) {
        this.pose = pose;
        this.vertices = vertices;
        this.light = light;
        this.overlay = overlay;
    }

    void skin(Skeleton rig, Skin skin) {
        int armWidth = skin != null && skin.slim ? 3 : 4;
        colour = -1;
        cuboid(rig.head, 0, -4, 0, 8, 8, 8, 0, 0, 0);
        cuboid(rig.body, 0, -6, 0, 8, 12, 4, 0, 16, 16);
        limb(rig.rightArm, -1, armWidth, 0, 40, 16);
        limb(rig.leftArm, 1, armWidth, 0, 32, 48);
        limb(rig.rightLeg, 0, 4, 0, 0, 16);
        limb(rig.leftLeg, 0, 4, 0, 16, 48);
        if (skin == null) return;
        if (skin.hat) cuboid(rig.head, 0, -4, 0, 8, 8, 8, .5f, 32, 0);
        if (skin.jacket) cuboid(rig.body, 0, -6, 0, 8, 12, 4, .25f, 16, 32);
        if (skin.rightSleeve) limb(rig.rightArm, -1, armWidth, .25f, 40, 32);
        if (skin.leftSleeve) limb(rig.leftArm, 1, armWidth, .25f, 48, 48);
        if (skin.rightPants) limb(rig.rightLeg, 0, 4, .25f, 0, 32);
        if (skin.leftPants) limb(rig.leftLeg, 0, 4, .25f, 0, 48);
    }

    void bossGear(Skeleton rig, Action action, float age) {
        new ArcherGear(this).draw(rig, action, age);
    }

    /** In a low follow-through or stagger, tip the longer prop up around its attachment.
     * The model's feet are at +24. All contact samples already clear this plane. */
    static Matrix4f clearFloor(Matrix4f frame, float reach, float margin) {
        float limit = 24 - margin;
        if (frame.m31() - reach * frame.m21() <= limit) return frame;
        var axis = frame.transformDirection(0, 0, -1, new Vector3f());
        float down = Math.clamp((limit - frame.m31()) / reach, -1, 1);
        var flat = new Vector3f(axis.x, 0, axis.z);
        if (flat.lengthSquared() < 1e-6f) flat.set(0, 0, -1);
        flat.normalize((float) Math.sqrt(1 - down * down));
        flat.y = down;
        return new Matrix4f(frame).rotateLocal(new Quaternionf().rotationTo(axis, flat))
                .setTranslation(frame.m30(), frame.m31(), frame.m32());
    }

    void sword(Matrix4f grip, boolean archer) {
        // Extend the blade from the guard, leaving the right-hand grip in place.
        float length = archer ? DuelGeometry.BOSS_BLADE : DuelGeometry.BLADE;
        grip = clearFloor(grip, length + 2, .7f);
        Matrix4f sword = new Matrix4f(grip).translate(0, 0, -2)
                .scale(1, 1, length / 17f).translate(0, 0, 2);
        // Stepped tip, silver edge, blued spine and a row of bindings on the grip.
        solid(sword, 0, 0, -9.7f, .34f, 1.16f, 15.5f, 0x7fa3b6);
        solid(sword, 0, .52f, -10, .38f, .34f, 15.9f, 0xedfaff);
        solid(sword, 0, -.53f, -10.2f, .38f, .22f, 16.3f, 0x42566b);
        solid(sword, 0, -.19f, -17.93f, .3f, .75f, 1.2f, 0xc7e5ef);
        solid(sword, 0, -.37f, -18.72f, .25f, .36f, .56f, 0xedfaff);
        hilt(grip, archer);
    }

    void hilt(Matrix4f sword, boolean archer) {
        solid(sword, 0, 0, -2.5f, .77f, 1.56f, .82f, 0xe0a64b);
        solid(sword, 0, 0, .95f, .94f, .94f, 6.55f, 0x162433);
        for (int i = 0; i < 7; i++) {
            solid(sword, 0, 0, -1.46f + .83f * i, 1.02f, 1.02f, .35f, archer ? 0x35c3b2 : 0xb94337);
        }
        solid(sword, 0, 0, 4.33f, 1.2f, 1.22f, .58f, 0xe0a64b);
        solid(sword, 0, 0, -2, 3.54f, 3.54f, .52f, 0x46323b);
        solid(sword, 0, 0, -2.20f, 3.72f, 3.72f, .28f, 0xe0a64b);
    }

    void gear(Skeleton rig, boolean soldier) {
        sword(rig.blade, false);
        if (!soldier) return;

        // A lacquered brim and bronze lozenge give the opponent a clear silhouette.
        Matrix4f helm = rig.head;
        solid(helm, 0, -7.21f, 0, 8.78f, 2.32f, 8.78f, 0x243347);
        solid(helm, 0, -8.54f, .08f, 6.9f, .46f, 6.96f, 0x334b5c);
        solid(helm, 0, -6.01f, -.23f, 10, .62f, 10.68f, 0x182331);
        solid(helm, 0, -5.83f, -5.57f, 9.9f, .23f, .2f, 0xc48949);
        solid(helm, 0, -6.74f, 0, 8.92f, .64f, 8.92f, 0x9d3635);
        Matrix4f emblem = new Matrix4f(helm).translate(0, -7.2f, -4.64f).rotateZ(.7854f);
        solid(emblem, 0, 0, 0, 2.36f, 2.36f, .42f, 0xe4b360);
        solid(emblem, 0, 0, -.25f, 1.07f, 1.07f, .14f, 0x9c3433);
        for (int i = 0; i < 3; i++) {
            solid(helm, 0, -5.1f + 1.25f * i, 4.24f + .18f * i, 9.14f, 1.4f, .65f, 0x28394d + 0x070707 * i);
        }
        solid(rig.body, 0, -1.64f, 0, 8.55f, 1.4f, 4.57f, 0x962c30);
        solid(rig.body, 0, -1.65f, -2.38f, 1.93f, 1.03f, .31f, 0xd4a150);
        for (int side : new int[] {-1, 1}) {
            var arm = (side == -1 ? rig.rightArm : rig.leftArm).upper;
            solid(arm, side * .98f, -.95f, 0, 4.62f, 2.72f, 4.64f, 0x304055);
            solid(arm, side * .98f, .26f, 0, 4.68f, .38f, 4.7f, 0xcc8c46);
            solid(arm, side * 1.62f, -.94f, -2.39f, .57f, .57f, .2f, 0xf3c575);
        }
    }

    void solid(Matrix4f transform, float x, float y, float z, float w, float h, float d, int rgb) {
        colour = 0xff000000 | rgb;
        cuboid(transform, x, y, z, w, h, d, 0, 0, 0);
    }

    private void cuboid(Matrix4f transform, float x, float y, float z, float w, float h, float d,
                        float padding, float u, float v) {
        float hw = w * .5f + padding, hh = h * .5f + padding, hd = d * .5f + padding;
        ring(start, transform, x, y - hh, z, hw, hd);
        ring(end, transform, x, y + hh, z, hw, hd);
        sides(start, end, u, v + d, w, h, d);
        caps(u, v, w, d);
    }

    private void limb(Limb limb, int side, int w, float padding, int u, int v) {
        float hw = w * .5f + padding, hd = 2 + padding;
        float shoulder = side * (w * .5f - 1);
        ring(start, limb.upper, shoulder, (side == 0 ? 0 : -2) - padding, 0, hw, hd);
        ring(bend, limb.joint, shoulder * .5f, 0, 0, hw, hd);
        ring(end, limb.lower, 0, 6 + padding, 0, hw, hd);
        sides(start, bend, u, v + 4, w, 6, 4);
        sides(bend, end, u, v + 10, w, 6, 4);
        caps(u, v, w, 4);
    }

    private static Vector3f[] ring() {
        return new Vector3f[] {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
    }

    private static void ring(Vector3f[] points, Matrix4f transform, float x, float y, float z, float hw, float hd) {
        transform.transformPosition(x - hw, y, z - hd, points[0]);
        transform.transformPosition(x + hw, y, z - hd, points[1]);
        transform.transformPosition(x + hw, y, z + hd, points[2]);
        transform.transformPosition(x - hw, y, z + hd, points[3]);
    }

    private void sides(Vector3f[] a, Vector3f[] b, float u, float v, float w, float h, float d) {
        quad(a[3], b[3], b[0], a[0], u, v, d, h);
        quad(a[0], b[0], b[1], a[1], u + d, v, w, h);
        quad(a[1], b[1], b[2], a[2], u + w + d, v, d, h);
        quad(a[2], b[2], b[3], a[3], u + w + d * 2, v, w, h);
    }

    private void caps(float u, float v, float w, float d) {
        quad(start[3], start[0], start[1], start[2], u + d, v, w, d);
        quad(end[0], end[3], end[2], end[1], u + d + w, v, w, d);
    }

    private void quad(Vector3f a, Vector3f b, Vector3f c, Vector3f d, float u, float v, float w, float h) {
        b.sub(a, normal).cross(d.sub(a, tangent)).normalize();
        if (colour != -1) {
            u = 63.5f;
            v = .5f;
            w = h = 0;
        }
        vertex(a, u, v);
        vertex(b, u, v + h);
        vertex(c, u + w, v + h);
        vertex(d, u + w, v);
    }

    private void vertex(Vector3f at, float u, float v) {
        vertices.addVertex(pose, at).setColor(colour).setUv(u / 64f, v / 64f)
                .setOverlay(overlay).setLight(light).setNormal(pose, normal);
    }
}
