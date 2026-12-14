package dev.sekiromc.client.rig;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.DuelGeometry;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/** A CPU contact sheet of the actual submitted soldier geometry. No game boot or GL context. */
public final class DuelPlate implements VertexConsumer {
    private static final int WIDTH = 2560, HEIGHT = 1480, SCALE = 2;
    private static final Color INK = new Color(0x182638), PAPER = new Color(0xf5f1e7),
            VERMILION = new Color(0xb43828), MUTED = new Color(0x586572), LINE = new Color(0xcfcbbc);
    private static final String FONT = font("Microsoft YaHei", "Noto Sans CJK SC", "PingFang SC", "WenQuanYi Zen Hei");
    private BufferedImage atlas;
    private final BufferedImage sheet = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
    private final Graphics2D canvas = sheet.createGraphics();
    private final float[] depth = new float[sheet.getWidth() * sheet.getHeight()];
    private final PoseStack.Pose identity = new PoseStack.Pose();
    private final Matrix4f view = new Matrix4f().rotateX(.155f).rotateY(-.405f);
    private final Vector3f projected = new Vector3f();
    private final float[] px = new float[4], py = new float[4], pz = new float[4],
            u = new float[4], v = new float[4];
    private int vertex = -1, colour;
    private float left, top;
    private boolean drawing;

    public static void main(String[] args) throws IOException {
        var preview = new DuelPlate();
        preview.validate();
        CameraChecks.verify();
        preview.compose(Path.of("art/preview/soldier.png"));
        preview.finishPlate(Path.of("art/preview/finisher.png"));
        preview.spacingPlate(Path.of("art/preview/spacing.png"));
        preview.archerPlate(Path.of("art/preview/archer.png"));
        preview.canvas.dispose();
    }

    private DuelPlate() throws IOException {
        try (var input = getClass().getResourceAsStream("/assets/sekiromc/textures/entity/soldier.png")) {
            atlas = ImageIO.read(input);
        }
        canvas.scale(SCALE, SCALE);
        canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        canvas.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    private void validate() throws IOException {
        for (Action action : Action.values()) {
            for (int i = 0; i <= 100; i++) {
                var rig = MotionClips.preview(action, i / 100f);
                var mesh = new FighterMesh(identity, this, 0, 0);
                mesh.skin(rig, null);
                mesh.gear(rig, true);
                mesh.bossGear(rig, action, i * action.duration() / 100f);
                for (boolean slim : new boolean[]{true, false}) {
                    mesh.skin(rig, new FighterMesh.Skin(slim, true, true, true, true, true, true));
                }
                if (vertex != -1) throw new AssertionError("Incomplete quad in " + action);
            }
        }
        var high = tip(Action.DIAGONAL, 11);
        var low = tip(Action.DIAGONAL, 17);
        var l = tip(Action.SWEEP, 7);
        var r = tip(Action.SWEEP, 12);
        if (!(high.x < 0 && high.y < 0 && low.x > 0 && low.y > 12 && l.x > 0 && r.x < 0
                && Math.abs(l.y - r.y) < 5)) throw new AssertionError("Attack directions changed");
        System.out.println("Validated " + Action.values().length + " motions at 101 times on 3 skins.");
        verifyHitSamples();
        verifyReadyPose();
        verifyFinisher();
    }

    private static void verifyReadyPose() {
        for (int i = 0; i <= 100; i++) {
            Matrix4f blade = MotionClips.preview(Action.IDLE, i / 100f).blade();
            for (float scale : new float[]{1, DuelGeometry.BOSS_SCALE}) {
                float length = scale == 1 ? DuelGeometry.BLADE : DuelGeometry.BOSS_BLADE;
                for (int j = 0; j <= 30; j++) {
                    Vector3f pos = blade.transformPosition(0, 0, -2 - length * j / 30f, new Vector3f());
                    pos.mul(scale * .9375f / 16);
                    if (-pos.z > 2 - .45 && Math.abs(pos.x) < .42)
                        throw new AssertionError("Idle sword clips the other combatant");
                }
            }
        }
        System.out.println("Verified ready poses at two blocks with both blade lengths.");
    }

    /** Express the player's blade and foot in the facing partner's torso coordinates. */
    private static void verifyFinisher() {
        if (-tip(Action.FINISHER, Action.FINISHER.impact() - 2).z * .9375f / 16 > Action.DRAW_GAP - .15)
            throw new AssertionError("Blade reaches the target before the camera settles");
        float initial = tip(Action.FINISHER, Action.FINISHER.impact()).z;
        float driven = tip(Action.FINISHER, Action.DRIVE_TICK + 1).z;
        if ((initial - driven) * .9375f / 16 < .15f)
            throw new AssertionError("Second drive lost its forward motion");
        for (int tick = Action.FINISHER.impact(); tick <= Action.KICK_TICK; tick++) {
            var player = MotionClips.preview(Action.FINISHER, (float) tick / Action.FINISHER.duration());
            var partner = MotionClips.preview(Action.CAUGHT, (float) tick / Action.CAUGHT.duration());
            Matrix4f local = new Matrix4f().translate(0, 0, -16 / .9375f).rotateY((float) Math.PI)
                    .mul(partner.body()).invert();
            var blade = new Matrix4f(local).mul(player.blade());
            Vector3f base = blade.transformPosition(0, 0, -2, new Vector3f());
            Vector3f end = blade.transformPosition(0, 0, -2 - DuelGeometry.BLADE, new Vector3f());
            Vector3f middle = base.lerp(end, -base.z / (end.z - base.z), new Vector3f());
            if (!(base.z < -2 && end.z > 2 && Math.abs(middle.x) < 3 && middle.y < -6 && middle.y > -12))
                throw new AssertionError("Lost finisher contact at tick " + tick);
            if (tick == Action.KICK_TICK) {
                Vector3f foot = new Matrix4f(local).mul(player.rightLeg().lower()).transformPosition(0, 6, 0, new Vector3f());
                if (!(Math.abs(foot.x) < 4 && foot.y < 0 && foot.y > -8 && Math.abs(foot.z + 2) < 1.5f))
                    throw new AssertionError("Kick misses the front of the torso");
            }
        }
        System.out.println("Verified paired finisher contact through release at one block.");
    }

    /** Catch a stale server-side trace when a clip or its impact time has been edited. */
    private static void verifyHitSamples() throws IOException {
        int count = 0;
        for (String name : new String[]{"arcs", "boss_arcs"}) {
            try (var stream = DuelPlate.class.getResourceAsStream("/assets/sekiromc/" + name + ".json");
             var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                var arcs = JsonParser.parseReader(reader).getAsJsonObject();
                for (Action action : Action.values()) {
                    if (action.bossClip() != name.equals("boss_arcs")) continue;
                    for (int hit = 0; hit < action.hitCount(); hit++) {
                        var samples = arcs.getAsJsonArray(action.traceKey(hit));
                        verifySwing(action, hit, samples);
                        count += samples.size();
                    }
                }
            }
        }
        System.out.println("Verified " + count + " server hit segments against the client rig.");
    }

    private static void verifySwing(Action action, int hit, com.google.gson.JsonArray samples) {
        if (samples.size() != 9) throw new AssertionError("Missing samples for " + action);
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i).getAsJsonArray();
            float t = (action.impactAt(hit) + (i - 4) / 4f) / action.duration();
            float reach = 2 + (action.bossClip() ? DuelGeometry.BOSS_BLADE : DuelGeometry.BLADE);
            var blade = FighterMesh.clearFloor(MotionClips.preview(action, t).blade(), reach, .7f);
            for (int j : new int[] {0, 3}) {
                var pos = blade.transformPosition(0, 0, j == 0 ? -2 : -reach, new Vector3f());
                pos.sub(0, 24, 0).mul(-.9375f / 16);
                float error = pos.distance(sample.get(j).getAsFloat(), sample.get(j + 1).getAsFloat(),
                        sample.get(j + 2).getAsFloat());
                if (!(error < .0001f)) throw new AssertionError("Mismatched trace " + action + " at " + t);
            }
        }
    }

    private static Vector3f tip(Action action, int tick) {
        float reach = 2 + (action.bossClip() ? DuelGeometry.BOSS_BLADE : DuelGeometry.BLADE);
        return MotionClips.preview(action, (float) tick / action.duration()).blade().transformPosition(0, 0, -reach, new Vector3f());
    }

    private static String font(String... candidates) {
        for (var name : candidates) {
            if (new Font(name, Font.PLAIN, 14).canDisplay('折')) return name;
        }
        return Font.SANS_SERIF;
    }

    private void compose(Path output) throws IOException {
        drawing = true;
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        canvas.setColor(PAPER);
        canvas.fillRect(0, 0, WIDTH, HEIGHT);
        canvas.setColor(INK);
        canvas.fillRect(0, 0, WIDTH, 189);
        diamond(132, 95, 52, new Color(0xe2ae62));
        diamond(132, 95, 26, new Color(0x9f3429));
        text("折锋", 212, 92, 51, true, PAPER, 0);
        text("SEKIROMC", 214, 132, 22, true, new Color(0xe2ae62), 0);
        canvas.setColor(new Color(0x536070));
        canvas.fillRect(390, 48, 2, 94);
        text("持刀小兵", 446, 118, 66, true, PAPER, 0);
        text("两式攻击动作分解", 790, 116, 34, false, new Color(0xd4d8d7), 0);
        text("面向小兵观察", 2470, 82, 30, true, PAPER, 1);
        text("左右方向以小兵自身为准", 2470, 133, 27, false, new Color(0xd4d8d7), 1);

        strip(Action.DIAGONAL, 208, "01", "斜斩", "从右上劈向左下", 0, 4, 11, Action.DIAGONAL.impact(), 17, Action.DIAGONAL.duration());
        canvas.setColor(LINE);
        canvas.fillRect(80, 816, 2400, 2);
        strip(Action.SWEEP, 834, "02", "横扫", "从左向右横扫", 0, 3, 7, Action.SWEEP.impact(), 12, Action.SWEEP.duration());
        save(output, HEIGHT);
    }

    private void save(Path output, int height) throws IOException {
        var out = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
        var g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(sheet, 0, 0, WIDTH, height, 0, 0, WIDTH * SCALE, height * SCALE, null);
        g.dispose();
        Files.createDirectories(output.getParent());
        ImageIO.write(out, "png", output.toFile());
        System.out.println(output.toAbsolutePath());
    }

    /** Side view, with the game rigs on flat ground. The last frame illustrates post-kick travel. */
    private void finishPlate(Path output) throws IOException {
        int height = 674;
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        canvas.setColor(PAPER);
        canvas.fillRect(0, 0, WIDTH, height);
        canvas.setColor(INK);
        canvas.fillRect(0, 0, WIDTH, 135);
        diamond(100, 67, 35, new Color(0xe2ae62));
        diamond(100, 67, 18, VERMILION);
        text("折锋    /    处决", 168, 86, 49, true, PAPER, 0);
        text("双人骨架预览", WIDTH - 76, 84, 32, true, PAPER, 1);
        int[] ticks = {Action.FINISHER.impact() - 2, Action.FINISHER.impact(),
                Action.DRIVE_TICK + 1, Action.KICK_TICK, Action.KICK_TICK + 4};
        String[] names = {"蓄力", "刺入", "双手前推", "蹬开", "拔刀"};
        var mesh = new FighterMesh(identity, this, 0, 0);
        for (int i = 0; i < ticks.length; i++) {
            int tick = ticks[i], center = 252 + i * 482;
            boolean release = tick > Action.KICK_TICK;
            float gap = (float) (release ? 2.12 : tick < Action.FINISHER.impact() ? Action.DRAW_GAP : 1) * 16 / .9375f;
            float fall = release ? (float) Math.PI / 6 : 0;
            if (release) center += 52;
            left = center - (release ? 180 : 74);
            top = 295;
            for (float x : new float[]{left, left + gap * 8.15f}) {
                for (int r = 94; r > 30; r -= 4) {
                    canvas.setColor(new Color(48, 40, 24, 5));
                    canvas.fillOval(Math.round(x) - r, 493 - r / 7, 2 * r, 2 * r / 7);
                }
            }
            view.rotationX(.1f).rotateY(-1.37f).scale(.91f);
            var actor = MotionClips.preview(Action.FINISHER, (float) tick / Action.FINISHER.duration());
            mesh.skin(actor, null);
            mesh.gear(actor, false);
            view.translate(0, 24, -gap).rotateY((float) Math.PI).rotateX(-fall).translate(0, -24, 0);
            var soldier = MotionClips.preview(Action.CAUGHT, (float) tick / Action.CAUGHT.duration());
            mesh.skin(soldier, null);
            mesh.gear(soldier, true);
            canvas.setColor(LINE);
            canvas.fillRect(center - 205, 552, 410, 2);
            diamond(center, 553, 10, VERMILION);
            text(names[i], center - 17, 619, 32, true, INK, 1);
            text(seconds(tick), center + 17, 617, 30, false, MUTED, 0);
        }
        save(output, height);
    }

    /** Compare the two actual models, using the sentinel skin as the stand-in player. */
    private void spacingPlate(Path output) throws IOException {
        BufferedImage player = atlas, boss;
        try (var in = getClass().getResourceAsStream("/assets/sekiromc/textures/entity/archer.png")) {
            boss = ImageIO.read(in);
        }
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        Color jade = new Color(0x115354);
        canvas.setColor(PAPER);
        canvas.fillRect(0, 0, WIDTH, 1060);
        canvas.setColor(INK);
        canvas.fillRect(0, 0, WIDTH, 136);
        diamond(100, 68, 35, new Color(0xe2ae62));
        diamond(100, 68, 18, VERMILION);
        text("折锋    /    交锋距离", 170, 88, 49, true, PAPER, 0);
        text("玩家   ×   岚弦", WIDTH - 78, 85, 36, true, new Color(0xefd196), 1);
        canvas.setColor(LINE);
        canvas.fillRect(WIDTH / 2, 218, 2, 755);
        var mesh = new FighterMesh(identity, this, 0, 0);
        for (int i = 0; i < 2; i++) {
            int center = 653 + i * 1254;
            float unit = 14.65f, swivel = i == 0 ? -.36f : .3f, tilt = i == 0 ? .23f : .32f;
            float offset = (float) DuelGeometry.GAP * 8 / .9375f;
            int half = Math.round(offset * unit * (float) Math.cos(swivel));
            left = center - 66;
            top = 790;
            for (int sign : new int[]{-1, 1}) {
                view.rotationX(tilt).rotateY(swivel).scale(unit / 9.14f).translate(sign * offset, 0, 0);
                int floor = Math.round(top + 9.14f * view.m31());
                for (int r = 198; r > 42; r -= 7) {
                    canvas.setColor(new Color(48, 40, 24, 4));
                    canvas.fillOval(Math.round(left) + sign * half - r, floor - r / 7, r * 2, r * 2 / 7);
                }
                boolean archer = sign > 0;
                float size = archer ? DuelGeometry.BOSS_SCALE : 1;
                view.rotateY(sign * (float) Math.PI / 2).scale(size).translate(0, -24, 0);
                Action action = i == 0 ? Action.IDLE : archer ? Action.BOSS_LEFT : Action.SLASH_1;
                float tick = archer ? 9.35f : 4.4f;
                var rig = MotionClips.preview(action, i == 0 ? 0 : tick / action.duration());
                atlas = archer ? boss : player;
                mesh.skin(rig, null);
                if (archer) mesh.bossGear(rig, action, tick);
                else mesh.gear(rig, false);
            }
            canvas.setColor(LINE);
            text(i == 0 ? "待战" : "交锋", center, 219, 40, true, INK, .5f);
            center = Math.round(left);
            canvas.setColor(LINE);
            canvas.fillRect(center - half, 900, half * 2, 3);
            diamond(center - half, 901, 11, VERMILION);
            diamond(center + half, 901, 11, jade);
            text("玩家", center - half, 976, 32, true, VERMILION, .5f);
            text(String.format(Locale.ROOT, "%.1f 格", DuelGeometry.GAP), center, 976, 36, true, INK, .5f);
            text("岚弦", center + half, 976, 32, true, jade, .5f);
        }
        save(output, 1060);
    }

    /** Inspect the same textured mesh, equipment and hand attachments as CombatRig. */
    private void archerPlate(Path output) throws IOException {
        try (var in = getClass().getResourceAsStream("/assets/sekiromc/textures/entity/archer.png")) {
            atlas = ImageIO.read(in);
        }
        Arrays.fill(depth, Float.POSITIVE_INFINITY);
        Color jade = new Color(0x115354), gold = new Color(0xefd196);
        canvas.setColor(PAPER);
        canvas.fillRect(0, 0, WIDTH, HEIGHT);
        canvas.setColor(jade);
        canvas.fillRect(0, 0, WIDTH, 148);
        diamond(104, 74, 39, gold);
        diamond(104, 74, 20, VERMILION);
        text("折锋    /    岚弦", 172, 94, 54, true, PAPER, 0);
        text("招式与反制", 2474, 86, 38, true, PAPER, 1);
        text("长刀   ×   弓", 605, 92, 32, false, gold, 0);
        var moves = new Action[]{Action.BOSS_LEFT, Action.BOSS_RIGHT, Action.LEAP_CUT, Action.FLURRY,
                Action.BOW_POWER, Action.BOW_VOLLEY, Action.RED_THRUST, Action.RED_SWEEP};
        int[] ticks = {7, 7, 16, 71, 27, 21, 11, 15};
        float[] yaw = {-.25f, .25f, -.9f, -.82f, -.92f, .75f, -1.15f, .62f};
        String[] names = {"左上斜斩", "右起横斩", "跳劈", "九连斩", "蓄力射击", "空中连射", "突刺危", "下段危"};
        String[] details = {"弹反后逼退一步", "注意退步后的跳劈", "落地后可能接危招", "两刀停顿，再接两刀、四刀和收尾",
                "格挡后会被震退", "先挡三箭，稍等再挡第四箭", "迎面按 Shift 识破", "跳起后近身再按一次跳跃"};
        var mesh = new FighterMesh(identity, this, 0, 0);
        for (int i = 0; i < moves.length; i++) {
            int center = 365 + i % 4 * 610, floor = 604 + i / 4 * 633;
            boolean air = i == 2 || i == 5;
            for (int r = 133; r > 30; r -= 6) {
                canvas.setColor(new Color(48, 40, 24, air ? 3 : 5));
                canvas.fillOval(center - r, floor - r / 7, 2 * r, 2 * r / 7);
            }
            float zoom = i == 2 ? .84f : i == 3 ? .96f : 1.04f;
            view.rotationX(.105f).rotateY(yaw[i]).scale(zoom);
            left = center + (i == 6 ? -85 : i == 4 ? -45 : i == 7 ? 65 : 0);
            top = floor - 219 * zoom - (i == 2 ? 22 : air ? 48 : 0);
            Action move = moves[i];
            var rig = MotionClips.preview(move, (float) ticks[i] / move.duration());
            mesh.skin(rig, null);
            mesh.bossGear(rig, move, ticks[i]);
            canvas.setColor(LINE);
            canvas.fillRect(center - 255, floor + 53, 510, 2);
            diamond(center, floor + 54, 10, move.perilous() ? VERMILION : jade);
            text(names[i], center, floor + 114, 38, true, move.perilous() ? VERMILION : INK, .5f);
            text(details[i], center, floor + 163, 27, false, MUTED, .5f);
        }
        save(output, HEIGHT);
    }

    private void strip(Action action, int y, String number, String title, String direction, int... ticks) {
        text(number, 83, y + 71, 40, true, VERMILION, 0);
        text(title, 170, y + 73, 48, true, INK, 0);
        text(direction, 319, y + 70, 32, false, MUTED, 0);
        String timing = "命中  " + seconds(action.impact()) + "      /      全长  " + seconds(action.duration());
        text(timing, 2470, y + 70, 30, true, INK, 1);
        canvas.setColor(LINE);
        canvas.fillRect(84, y + 505, 2392, 3);
        for (int col = 0; col < ticks.length; col++) {
            int tick = ticks[col], x = 280 + col * 400;
            boolean contact = tick == action.impact();
            float bladeX = view.transformPosition(tip(action, tick)).x;
            left = x - 7.4f * (bladeX - Math.clamp(bladeX, -13f, 13f));
            top = y + 252;
            int shadowY = y + 471;
            for (int i = 0; i < 12; i++) {
                int radius = 95 - 5 * i;
                canvas.setColor(new Color(48, 40, 24, 5));
                canvas.fillOval(Math.round(left) - radius, shadowY - radius / 5, radius * 2, radius * 2 / 5);
            }
            var rig = MotionClips.preview(action, (float) tick / action.duration());
            var mesh = new FighterMesh(identity, this, 0, 0);
            mesh.skin(rig, null);
            mesh.gear(rig, true);
            diamond(x, y + 506, contact ? 14 : 8, contact ? VERMILION : MUTED);
            text(seconds(tick), x, y + 560, 31, contact, contact ? VERMILION : MUTED, .5f);
        }
    }

    private static String seconds(int tick) {
        return String.format(Locale.ROOT, "%.2f s", tick / 20f);
    }

    private void text(String label, int x, int baseline, int size, boolean bold, Color color, float anchor) {
        canvas.setFont(new Font(FONT, bold ? Font.BOLD : Font.PLAIN, size));
        canvas.setColor(color);
        canvas.drawString(label, x - Math.round(canvas.getFontMetrics().stringWidth(label) * anchor), baseline);
    }

    private void diamond(int x, int y, int radius, Color c) {
        canvas.setColor(c);
        canvas.fillPolygon(new int[]{x, x + radius, x, x - radius}, new int[]{y - radius, y, y + radius, y}, 4);
    }

    @Override public VertexConsumer addVertex(float x, float y, float z) {
        if (!Float.isFinite(x + y + z)) throw new AssertionError("Non-finite position");
        vertex++;
        view.transformPosition(x, y, z, projected);
        px[vertex] = SCALE * (left + 9.14f * projected.x);
        py[vertex] = SCALE * (top + 9.14f * projected.y);
        pz[vertex] = projected.z;
        return this;
    }

    @Override public VertexConsumer setUv(float s, float t) {
        if (!(s >= 0 && s <= 1 && t >= 0 && t <= 1)) throw new AssertionError("Invalid texture coordinate");
        u[vertex] = s;
        v[vertex] = t;
        return this;
    }

    @Override public VertexConsumer setNormal(float x, float y, float z) {
        if (!(Math.abs(1 - x*x - y*y - z*z) < .001f)) throw new AssertionError("Invalid normal");
        if (vertex == 3) {
            vertex = -1;
            if (drawing) {
                float k = .9f - .17f * x - .3f * y - .08f * z;
                triangle(0, 1, 2, k);
                triangle(0, 2, 3, k);
            }
        }
        return this;
    }

    /** Orthographic rasterization with a z buffer and point-sampled skin UVs. */
    private void triangle(int a, int b, int c, float light) {
        float x0 = px[a], dx1 = px[b] - x0, dx2 = px[c] - x0;
        float y0 = py[a], dy1 = py[b] - y0, dy2 = py[c] - y0;
        float area = dx1 * dy2 - dx2 * dy1;
        if (Math.abs(area) < .01f) return;
        int minY = (int) Math.min(y0, Math.min(py[b], py[c])), maxY = (int) Math.max(y0, Math.max(py[b], py[c]));
        int minX = (int) Math.min(x0, Math.min(px[b], px[c])), maxX = (int) Math.max(x0, Math.max(px[b], px[c]));
        minX = Math.max(0, minX);
        minY = Math.max(0, minY);
        maxX = Math.min(sheet.getWidth() - 1, maxX);
        maxY = Math.min(sheet.getHeight() - 1, maxY);
        for (int y = minY; y <= maxY; y++) for (int x = minX; x <= maxX; x++) {
            float bb = ((x + .5f - x0) * dy2 - (y + .5f - y0) * dx2) / area;
            float cc = ((y + .5f - y0) * dx1 - (x + .5f - x0) * dy1) / area;
            float aa = 1 - bb - cc;
            if (aa < 0 || bb < 0 || cc < 0) continue;
            float z = pz[a] * aa + pz[b] * bb + pz[c] * cc;
            int offset = y * sheet.getWidth() + x;
            if (z >= depth[offset]) continue;
            int uu = (int) (64 * (aa * u[a] + bb * u[b] + cc * u[c]));
            int vv = (int) (64 * (aa * v[a] + bb * v[b] + cc * v[c]));
            int base = colour == -1 ? atlas.getRGB(Math.min(63, uu), Math.min(63, vv)) : colour;
            if ((base >>> 24) == 0) continue;
            depth[offset] = z;
            int red = Math.min(255, (int) (light * (base >> 16 & 255)));
            int green = Math.min(255, (int) (light * (base >> 8 & 255)));
            int blue = Math.min(255, (int) (light * (base & 255)));
            sheet.setRGB(x, y, red << 16 | green << 8 | blue);
        }
    }

    @Override public VertexConsumer setColor(int rgb) { colour = rgb; return this; }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a<<24 | r<<16 | g<<8 | b); }
    @Override public VertexConsumer setUv1(int s, int t) { return this; }
    @Override public VertexConsumer setUv2(int s, int t) { return this; }
    @Override public VertexConsumer setUv3(float s, float t) { return this; }
    @Override public VertexConsumer setLineWidth(float width) { return this; }
}
