package dev.sekiromc.combat;

import dev.sekiromc.entity.Soldier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.sekiromc.combat.Action.*;
import static dev.sekiromc.combat.DuelGeometry.supported;

/** One instance per archer. Fighter owns the clock and Duels resolves each contact. */
public final class BossBrain {
    private static final double REACH = DuelGeometry.ENGAGE;
    private static final double ROLL_MIN = 3.8;
    private static final double ROLL_MAX = 7.4;
    private static final Action[] SPECIALS = {FLURRY, LEAP_CUT, BOW_POWER, BOW_VOLLEY};
    private int target = -1;
    private int observed = -1, ends;
    private Action previous;
    private boolean springBack;
    private Action lastCut, lastBow, lastPeril;
    private boolean normalTurn;
    private int remaining;
    private int airborne = -1;
    private double ground;

    public void deflected(Action previous) {
        springBack = previous == BOSS_LEFT || previous == BOSS_RIGHT || previous == ROLL_CUT;
    }

    public void decide(Soldier mob, ServerLevel level) {
        Fighter f = mob.fighter;
        if (mob.isNoAi()) return;
        if (f.broken() || f.action == CAUGHT || f.action == PINNED || f.action == CRUSHED) {
            cancel();
            mob.getNavigation().stop();
            return;
        }
        ServerPlayer player = level.getEntity(f.opponent) instanceof ServerPlayer p && Duels.ready(p)
                && mob.distanceToSqr(p) <= 15 * 15 && mob.hasLineOfSight(p) ? p : null;
        if (player == null) {
            player = (ServerPlayer) level.getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), 11,
                    candidate -> candidate instanceof ServerPlayer p && Duels.ready(p) && mob.hasLineOfSight(p));
        }
        if (player == null || target != player.getId()) {
            cancel();
            if (target != -1 && (f.action.strikes() || f.action.bow() || f.action == GUARD
                    || f.action.deflection())) f.play(IDLE);
            target = player == null ? -1 : player.getId();
            f.opponent = target;
            f.resistance = 0;
            f.nextMove = f.time + 12;
            mob.getNavigation().stop();
            if (player == null) return;
        }
        f.contact(target);
        Vec3 to = player.position().subtract(mob.position());
        double gap = to.horizontalDistance();
        Fighter rival = Duels.state(player);
        int incoming = rival.action.nextImpact(rival.age()) - rival.age();
        boolean windup = rival.action != FINISHER && rival.age() >= 1 && incoming > 0 && incoming <= 4;
        boolean levelGround = Math.abs(to.y) <= 1.25 && mob.onGround() && !mob.isInLiquid();
        Action next = choose(f, levelGround ? gap : Double.POSITIVE_INFINITY, windup,
                f.action == IDLE ? mob.getRandom().nextInt(120) : 0);
        if ((next == LEAP_CUT || next == BOW_VOLLEY)
                && !supported(mob, level, mob.getBoundingBox(), Vec3.ZERO, apex(next))) {
            next = gap <= REACH ? BOSS_RIGHT : BOW_POWER;
        }
        if (next != null) f.play(next);
        boolean bowRange = gap >= ROLL_MIN && gap <= 11 && (gap <= ROLL_MAX || lastBow != BOW_POWER);
        if (f.action == IDLE && (!levelGround || (gap > REACH && !bowRange))) {
            if (mob.getNavigation().isDone() || f.time % 5 == 0) mob.getNavigation().moveTo(player, 0, 1.1);
        } else mob.getNavigation().stop();

        // Commit each cut before contact. A sidestep can clear the arc even during the flurry.
        if (canTurn(f.action, f.age()) && gap > .1) {
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
            mob.setYHeadRot(yaw);
            mob.getLookControl().setLookAt(player, 45, 20);
        }
        move(mob, level, to.horizontal().normalize(), gap);
    }

    private void cancel() {
        previous = null;
        observed = airborne = -1;
        springBack = false;
    }

    // Fighter.tick has already changed a finished action to IDLE. Only the exact
    // serial and end tick may continue it, so an interrupt cannot leave a stale link.
    private Action completed(Fighter f) {
        if (observed == f.serial) return null;
        Action done = f.action == IDLE && observed + 1 == f.serial && ends == f.time ? previous : null;
        observed = f.serial;
        ends = f.started + f.action.duration();
        previous = f.action == REEL && !springBack ? null : f.action;
        springBack = false;
        return done;
    }

    Action choose(Fighter f, double gap, boolean windup, int roll) {
        Action done = completed(f);
        // AI guards have no key release. A feint or a miss must eventually drop the guard.
        if (f.action == GUARD && f.age() >= 6) return IDLE;
        if (f.action.deflection() && f.age() >= Fighter.RIPOSTE_DELAY && gap <= 2.55) return BOSS_RIGHT;
        if (f.action != IDLE) return null;
        if (done == REEL && gap <= 4.2) return LEAP_CUT;
        if (done == BOW_ROLL && gap <= 2.75) return ROLL_CUT;
        if (done == LEAP_CUT && gap <= 4.1) {
            boolean thrust = gap > 3.65 || lastPeril == RED_SWEEP ||
                    (lastPeril == null && (gap > REACH || roll % 2 == 0));
            lastPeril = thrust ? RED_THRUST : RED_SWEEP;
            return lastPeril;
        }
        if (done != null && (done.strikes() || done.bow())) f.nextMove = f.time + 3 + roll % 5;
        if (f.vulnerable()) return null;
        if (windup && gap < 2.55) return GUARD;
        if (f.time < f.nextMove || gap > 11) return null;
        if (gap >= ROLL_MIN) {
            if (gap > ROLL_MAX && lastBow == BOW_POWER) return null;
            boolean rollIn = gap <= ROLL_MAX && (lastBow == BOW_POWER || (lastBow == null && roll % 2 == 0));
            lastBow = rollIn ? BOW_ROLL : BOW_POWER;
            return lastBow;
        }
        if (gap > REACH) return null;
        // Alternate short pressure with a shuffled set of longer commitments.
        normalTurn = !normalTurn;
        if (normalTurn) {
            boolean left = lastCut == BOSS_RIGHT || (lastCut == null && roll % 2 == 0);
            lastCut = left ? BOSS_LEFT : BOSS_RIGHT;
            return lastCut;
        }
        if (remaining == 0) remaining = (1 << SPECIALS.length) - 1;
        int choices = remaining;
        for (int n = roll % Integer.bitCount(choices); n > 0; n--) choices &= choices - 1;
        int bit = Integer.lowestOneBit(choices);
        remaining ^= bit;
        Action special = SPECIALS[Integer.numberOfTrailingZeros(bit)];
        if (special == BOW_POWER) lastBow = BOW_POWER;
        return special;
    }

    private static boolean canTurn(Action action, int age) {
        if (!action.strikes()) return action != HIT;
        int lead = action == FLURRY ? 2 : 4;
        for (int i = 0; i < action.hitCount(); i++) {
            int ticks = action.impactAt(i) - age;
            if (ticks >= 0) return ticks > lead;
        }
        return false;
    }

    private void move(Soldier mob, ServerLevel level, Vec3 direction, double gap) {
        Fighter f = mob.fighter;
        int age = f.age();
        if (f.action == LEAP_CUT || f.action == BOW_VOLLEY) {
            jump(mob, level, direction, gap, f.action == BOW_VOLLEY);
            return;
        }
        if (!mob.onGround() || mob.isInLiquid()) return;
        double step = stride(f.action, age, gap);
        if (step == 0) return;
        Vec3 delta = direction.scale(step);
        if (supported(mob, level, mob.getBoundingBox(), delta, 0)) mob.move(MoverType.SELF, delta);
    }

    static double stride(Action action, int age, double gap) {
        double approach = Math.max(0, gap - DuelGeometry.GAP);
        return switch (action) {
            case REEL -> age >= 1 && age <= 8 ? -Math.clamp(DuelGeometry.FOLLOW - gap, 0, .095) : 0;
            case BOW_POWER -> age >= 2 && age <= 9 ? -Math.clamp(12 - gap, 0, .135) : 0;
            case BOW_ROLL -> age >= 13 && age <= 23 ? Math.min(approach, age < 16 ? .24 : .65) : 0;
            case BOSS_LEFT, BOSS_RIGHT, ROLL_CUT ->
                    age >= 1 && age <= action.impact() - 4 ? Math.min(approach, .17) : 0;
            case RED_THRUST -> age >= 7 && age <= 11 ? Math.min(approach, .52) : 0;
            case RED_SWEEP -> age >= 4 && age <= 12 ? Math.min(approach, .24) : 0;
            case FLURRY -> {
                int ticks = action.nextImpact(age) - age;
                yield ticks >= 3 && ticks <= 7 && action.hitIndex(age) < 0 ? Math.min(approach, .14) : 0;
            }
            default -> 0;
        };
    }

    private static double apex(Action action) {
        return action == BOW_VOLLEY ? 2.35 : 1.65;
    }

    // The next vanilla travel tick consumes this velocity. Keep gravity enabled so
    // an interruption, a removed floor or a changed ceiling ends in an ordinary fall.
    private void jump(Soldier mob, ServerLevel level, Vec3 direction, double gap, boolean bow) {
        Fighter f = mob.fighter;
        int takeoff = bow ? 8 : 5, landing = bow ? 35 : 18;
        int age = f.age();
        double height = apex(f.action);
        if (age == takeoff && mob.onGround() && !mob.isInLiquid()) {
            airborne = f.serial;
            ground = mob.getY();
        }
        if (airborne != f.serial || age < takeoff || age >= landing) return;
        double step = bow ? -Math.clamp(8 - gap, 0, .115)
                : age < 15 ? Math.clamp((gap - DuelGeometry.GAP) / (15 - age), 0, .32) : 0;
        Vec3 delta = direction.scale(step);
        AABB base = mob.getBoundingBox().move(0, ground - mob.getY(), 0);
        if (!supported(mob, level, base, delta, height)) {
            if (!supported(mob, level, base, Vec3.ZERO, height)) {
                airborne = -1;
                return;
            }
            delta = Vec3.ZERO;
        }
        double t = (age + 1.0 - takeoff) / (landing - takeoff);
        double dy = ground + 4 * height * t * (1 - t) - mob.getY();
        if (age + 1 == landing) dy -= .06;
        mob.setDeltaMovement(delta.x, dy, delta.z);
    }

}
