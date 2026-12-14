package dev.sekiromc.combat;

import dev.sekiromc.entity.Soldier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Blade lengths in local model pixels. All spacing values are horizontal, in blocks. */
public final class DuelGeometry {
    public static final float BLADE = 24f;
    public static final float BOSS_BLADE = 26f;
    public static final float BOSS_SCALE = 1.12f;
    public static final double GAP = 2.10;
    static final double ENGAGE = 2.32;
    static final double FOLLOW = 2.45;

    private DuelGeometry() {}

    /** Ease off the forward component only. A locked player can still circle or back away. */
    public static float advanceFactor(double distance) {
        return (float) Math.clamp((distance - (GAP - .06)) / .52, 0, 1);
    }

    /** Take small steps out of an overlap. Never push the player or move a paired pose. */
    static void makeRoom(Soldier mob, ServerLevel level) {
        Fighter f = mob.fighter;
        if (mob.isNoAi() || !mob.onGround() || mob.isInLiquid() || f.opponent < 0) return;
        switch (f.action) {
            case IDLE, GUARD, BLOCK, DEFLECT, DEFLECT_LEFT -> {}
            case BOSS_LEFT, BOSS_RIGHT, ROLL_CUT, FLURRY, DIAGONAL, SWEEP -> {
                if (f.action.hitIndex(f.age()) >= 0 || f.action.nextImpact(f.age()) - f.age() <= 2) return;
            }
            default -> { return; }
        }
        if (!(level.getEntity(f.opponent) instanceof ServerPlayer p) || !Duels.ready(p)
                || Math.abs(mob.getY() - p.getY()) > 1.25) return;
        Vec3 away = mob.position().subtract(p.position()).horizontal();
        double gap = away.length();
        if (gap >= GAP - .08 || gap < .01 || !mob.hasLineOfSight(p)) return;
        Vec3 step = away.scale(Math.min(.13, GAP - .08 - gap) / gap);
        if (supported(mob, level, mob.getBoundingBox(), step, 0)) mob.move(MoverType.SELF, step);
    }

    static boolean supported(Soldier mob, ServerLevel level, AABB base, Vec3 step, double height) {
        if (!level.noCollision(mob, base.expandTowards(step.x, height, step.z))) return false;
        // Require solid support underneath the centre of the proposed landing, even in mid-jump.
        AABB feet = base.move(step).deflate(base.getXsize() * .495, 0, base.getZsize() * .495);
        return !level.noBlockCollision(mob, feet.move(0, -.2, 0));
    }
}
