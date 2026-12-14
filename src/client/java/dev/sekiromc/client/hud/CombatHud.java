package dev.sekiromc.client.hud;

import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.client.rig.CombatRig;
import dev.sekiromc.client.CombatVisuals.Hud;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.Duels;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class CombatHud {
    private static final int GOLD = 0xffffd481;
    private static final int COPPER = 0xffff996d;
    private static final int CRIMSON = 0xffff6257;
    private static final int IVORY = 0xfffff3d7;
    private static final int INK = 0xc0161419;
    private static final int BRASS = 0xffbc9454;
    private static final int LACQUER = 0xff23191a;
    private static final DamageTrail SELF = new DamageTrail();
    private static final DamageTrail FOE = new DamageTrail();

    private CombatHud() {}

    public static void register() {
        HudElementRegistry.replaceElement(VanillaHudElements.HEALTH_BAR, original -> (gui, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.getDebugOverlay().showDebugScreen() || !CombatVisuals.active(mc.player.getId()))
                original.extractRenderState(gui, delta);
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR,
                Identifier.fromNamespaceAndPath("sekiromc", "combat"), CombatHud::draw);
    }

    private static void draw(GuiGraphicsExtractor gui, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()
                || mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen()) return;
        Hud hud = CombatVisuals.hud();
        if (hud == null) return;

        int w = gui.guiWidth(), h = gui.guiHeight(), cx = w / 2;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        int span = Math.clamp(w / 6, 46, 94);
        // On a narrow HUD reuse the vanilla heart row instead of running behind the hotbar.
        boolean compact = w < 394;
        int hpWidth = compact ? 78 : Math.min(132, cx - 120);
        vitality(gui, mc.player, SELF, compact ? cx - 82 : 16, h - (compact ? 37 : 19), hpWidth, partial);
        posture(gui, mc.font, cx, h - 72, span, hud.posture(), hud.staggerTicks(), hud.guarding(), partial);
        LivingEntity target = hud.targetId() >= 0 && mc.level.getEntity(hud.targetId()) instanceof LivingEntity e
                && e.isAlive() ? e : null;
        if (target != null) {
            int width = Math.min(132, cx - span - 34);
            String name = mc.font.plainSubstrByWidth(target.getName().getString(), width);
            brush(gui, 13, 13, mc.font.width(name) + 8, 7);
            gui.text(mc.font, name, 16, 9, IVORY);
            vitality(gui, target, FOE, 16, 23, width, partial);
            posture(gui, mc.font, cx, 25, span, hud.targetPosture(), hud.targetStaggerTicks(), false, partial);
        }
        boolean opening = target != null && hud.targetStaggerTicks() > 0
                && hud.action().allowsFinisher(hud.action().duration() - hud.actionTicks())
                && Duels.canReachOpening(mc.player, target);
        if (target != null && (opening || target == DuelControls.target()) && hud.action() != Action.FINISHER)
            lockDot(gui, mc, target, opening);
        // Leave the center of the close-up clear.
        if (hud.action() != Action.FINISHER) feedback(gui, mc, hud, target, opening);
        String debug = CombatVisuals.diagnostics();
        if (debug != null) {
            gui.fill(6, 48, 12 + mc.font.width(debug), 62, INK);
            gui.text(mc.font, debug, 9, 51, IVORY);
        }
    }

    private static void lockDot(GuiGraphicsExtractor gui, Minecraft mc, LivingEntity target, boolean opening) {
        if (mc.getCameraEntity() != mc.player || target.isInvisibleTo(mc.player)) return;
        Vec3 point = CombatRig.lockPoint(mc.gameRenderer.gameRenderState().levelRenderState, target.getId());
        if (point == null) return;
        var camera = mc.gameRenderer.mainCamera();
        if (camera.forwardVector().dot(point.subtract(camera.position()).toVector3f()) <= 0) return;
        Vec3 ndc = mc.gameRenderer.projectPointToScreen(point);
        if (!(Math.abs(ndc.x) <= 1 && Math.abs(ndc.y) <= 1)) return;
        // Lock survives a brief occlusion, but the marker must not shine through terrain.
        if (mc.level.clip(new ClipContext(camera.position(), point, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.MISS) return;
        float x = (float) ((1 + ndc.x) * .5 * gui.guiWidth());
        float y = (float) ((1 - ndc.y) * .5 * gui.guiHeight());
        var pose = gui.pose();
        pose.pushMatrix();
        pose.translate(x, y).scale(.5f);
        // Half-unit rows keep a small ivory disc round even at high GUI scales.
        if (opening) {
            disc(gui, 14, 0x45ff2711);
            disc(gui, 10, 0xed4e0809);
            disc(gui, 8, 0xffffb084);
            disc(gui, 7, 0xffff2315);
        } else {
            disc(gui, 6, 0xd916100b);
            disc(gui, 4, 0xfffff9e8);
        }
        pose.popMatrix();
    }

    private static void disc(GuiGraphicsExtractor gui, int radius, int color) {
        for (int y = -radius; y < radius; y++) {
            int width = (int) Math.round(Math.sqrt(radius * radius - (y + .5) * (y + .5)));
            gui.fill(-width, y, width, y + 1, color);
        }
    }

    /** Hold the lost portion briefly, then drain it over eight game ticks. */
    private static final class DamageTrail {
        int id = -1;
        float current, from, changed, last;

        float update(int entity, float health, float now) {
            if (id != entity || now < last || now - last > 3 || health > current) {
                id = entity;
                from = current = health;
            } else if (health < current) {
                from = value(now);
                changed = now;
                current = health;
            }
            last = now;
            return value(now);
        }

        private float value(float now) {
            return current + (from - current) * Math.clamp((changed + 12 - now) / 8, 0f, 1f);
        }
    }

    private static void brush(GuiGraphicsExtractor gui, int x, int y, int width, int radius) {
        int end = x + width;
        gui.fill(x - 2, y - radius, end + 2, y + radius, 0x96131010);
        gui.fill(x - 5, y - radius + 2, end + 5, y + radius - 1, 0x8814100f);
        gui.fill(x - 7, y - 1, end + 8, y + 2, 0x6615110f);
        gui.fill(x + 3, y - radius - 1, x + width * 2 / 3, y - radius, 0x6114100f);
        gui.fill(end - width / 3, y + radius, end + 6, y + radius + 1, 0x5614100f);
    }

    private static void vitality(GuiGraphicsExtractor gui, LivingEntity entity, DamageTrail trail,
                                 int x, int y, int width, float partial) {
        float max = Math.max(1, entity.getMaxHealth());
        float hp = Math.clamp(entity.getHealth() / max, 0f, 1f);
        int red = Math.round(width * hp);
        int old = Math.round(width * trail.update(entity.getId(), hp, entity.tickCount + partial));
        brush(gui, x - 2, y + 2, width + 5, 6);
        gui.fill(x - 2, y - 2, x + width + 2, y + 7, LACQUER);
        gui.fill(x - 1, y - 1, x + width + 1, y + 6, 0xffa98d5b);
        gui.fill(x, y, x + width, y + 5, 0xff321717);
        if (old > red) gui.fill(x + red, y, x + old, y + 5, 0xffe8b172);
        if (red > 0) {
            gui.fillGradient(x, y, x + red, y + 5, 0xffe94a33, 0xff86141b);
            gui.fill(x, y, x + red, y + 1, 0xffff8653);
            gui.fill(x + red - 1, y, x + red, y + 5, 0xffffb776);
        }
        int extra = Math.round(width * Math.clamp(entity.getAbsorptionAmount() / max, 0f, 1f));
        if (extra > 0) gui.fill(x, y - 3, x + extra, y - 1, GOLD);
        diamond(gui, x - 5, y + 2, GOLD);
        gui.fill(x - 6, y + 1, x - 4, y + 3, 0xffaf291b);
    }

    /** Pressure expands out from the center. A broken guard drains back toward the crest. */
    private static void posture(GuiGraphicsExtractor gui, Font font, int cx, int y, int half,
                                int pressure, int ticks, boolean guarding, float partial) {
        boolean broken = ticks > 0, danger = broken || pressure >= 80;
        float fraction = broken ? (ticks - partial) / Action.STAGGER.duration() : pressure / 100f;
        int fill = Math.clamp(Math.round(half * fraction), 0, half);
        int edge = danger ? CRIMSON : guarding ? IVORY : BRASS;
        brush(gui, cx - half, y, half * 2, 5);
        gui.fill(cx - half - 1, y - 3, cx + half + 1, y + 4, LACQUER);
        gui.fill(cx - half, y - 2, cx + half, y + 3, 0xff45392a);
        if (fill > 0) {
            gui.fillGradient(cx - fill, y - 2, cx + fill, y + 3,
                    danger ? 0xffffaf50 : 0xffffe69a, danger ? 0xffb92016 : 0xffce761a);
            gui.fill(cx - fill, y - 2, cx - fill + 1, y + 3, IVORY);
            gui.fill(cx + fill - 1, y - 2, cx + fill, y + 3, IVORY);
        }
        for (int side : new int[]{-1, 1}) {
            int tip = cx + side * (half + 2);
            for (int i = 0; i < 4; i++) {
                int x = tip + side * i;
                gui.fill(x, y - 3 + i, x + 1, y + 4 - i, edge);
            }
            int mark = cx + side * half * 4 / 5;
            gui.fill(mark, y - 3, mark + 1, y - 1, BRASS);
            gui.fill(mark, y + 2, mark + 1, y + 4, BRASS);
        }
        diamond(gui, cx, y, edge);
        if (broken) {
            int tenths = (ticks + 1) / 2;
            gui.centeredText(font, tenths / 10 + "." + tenths % 10 + "s", cx, y + 7, IVORY);
        }
    }

    private static void feedback(GuiGraphicsExtractor gui, Minecraft mc, Hud hud, LivingEntity target, boolean opening) {
        int x = gui.guiWidth() / 2;
        int y = gui.guiHeight() / 2 + 24;
        Action action = hud.actionTicks() > 0 ? hud.action() : Action.IDLE;
        Action incoming = target == null ? Action.IDLE : CombatVisuals.incoming(target.getId(), mc.player.getId());
        if (hud.staggerTicks() > 0) {
            prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.stagger"), CRIMSON);
        } else if (target != null && hud.targetStaggerTicks() > 0) {
            Component text = opening
                    ? Component.translatable("hud.sekiromc.opening", mc.options.keyAttack.getTranslatedKeyMessage())
                    : Component.translatable("hud.sekiromc.broken");
            prompt(gui, mc.font, x, y, text, opening ? CRIMSON : COPPER);
        } else if (incoming.perilous() && !target.isInvisibleTo(mc.player) && mc.player.hasLineOfSight(target)) {
            boolean thrust = incoming == Action.RED_THRUST;
            var pose = gui.pose();
            pose.pushMatrix();
            pose.translate(x, gui.guiHeight() / 2f - 33).scale(2.25f);
            gui.centeredText(mc.font, Component.translatable("hud.sekiromc.peril"), 0, -4, 0xffff3120);
            pose.popMatrix();
            Component hint = Component.translatable(thrust ? "hud.sekiromc.thrust" : "hud.sekiromc.sweep",
                    (thrust ? mc.options.keyShift : mc.options.keyJump).getTranslatedKeyMessage());
            prompt(gui, mc.font, x, y, hint, CRIMSON);
        } else if (hud.comboThreat()) {
            String key = switch (incoming) {
                case FLURRY -> "hud.sekiromc.flurry";
                case BOW_VOLLEY -> "hud.sekiromc.volley";
                case BOW_ROLL -> "hud.sekiromc.roll";
                default -> "hud.sekiromc.combo";
            };
            prompt(gui, mc.font, x, y, Component.translatable(key), COPPER);
        } else if (hud.counterReady()) {
            prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.counter_ready",
                    mc.options.keyAttack.getTranslatedKeyMessage()), GOLD);
        } else {
            switch (action) {
                case PIN -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.pin"), GOLD);
                case STOMP -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.stomp"), GOLD);
                case HEAVY_BLOCK, LEAP_BLOCK -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.heavy"), COPPER);
                case DEFLECT, DEFLECT_LEFT -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.deflect"), GOLD);
                case BLOCK -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.block"), IVORY);
                case COUNTER -> prompt(gui, mc.font, x, y, Component.translatable("hud.sekiromc.counter"), GOLD);
                case SLASH_1, SLASH_2, SLASH_3 -> {
                    int combo = action == Action.SLASH_1 ? 1 : action == Action.SLASH_2 ? 2 : 3;
                    for (int i = 0; i < 3; i++) diamond(gui, x + (i - 1) * 9, y + 3, i < combo ? GOLD : 0xff766765);
                }
                default -> {}
            }
        }
    }

    private static void prompt(GuiGraphicsExtractor gui, Font font, int x, int y, Component text, int color) {
        int offset = font.width(text) / 2 + 7;
        gui.fill(x - offset, y - 3, x + offset, y + 11, INK);
        diamond(gui, x - offset, y + 4, color);
        diamond(gui, x + offset, y + 4, color);
        gui.centeredText(font, text, x, y, color);
    }

    private static void diamond(GuiGraphicsExtractor gui, int x, int y, int color) {
        for (int row = -3; row <= 3; row++) {
            int r = 3 - Math.abs(row);
            gui.fill(x - r, y + row, x + r + 1, y + row + 1, INK);
            if (r > 0) gui.fill(x - r + 1, y + row, x + r, y + row + 1, color);
        }
    }
}
