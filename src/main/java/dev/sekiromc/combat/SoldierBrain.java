package dev.sekiromc.combat;

import dev.sekiromc.entity.Soldier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import static dev.sekiromc.combat.Action.*;

/** Wait for a visible wind-up before defending. Respect the same commitment as a player. */
final class SoldierBrain {
    private SoldierBrain() {}

    static void decide(Soldier mob, ServerLevel level) {
        Fighter f = mob.fighter;
        if (mob.isNoAi()) return;
        ServerPlayer player = level.getEntity(f.opponent) instanceof ServerPlayer p && Duels.ready(p)
                && mob.distanceToSqr(p) < 196 ? p : null;
        if (player == null) {
            player = (ServerPlayer) level.getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), 10,
                    candidate -> candidate instanceof ServerPlayer p && Duels.ready(p) && mob.hasLineOfSight(p));
            f.followUp = false;
            if (player == null) {
                mob.getNavigation().stop();
                f.opponent = -1;
                if (f.action == GUARD || f.action.deflection() || f.action.strikes()) f.play(IDLE);
                return;
            }
            f.contact(player.getId());
            f.nextMove = f.time + 20;
        }
        boolean visible = mob.hasLineOfSight(player);
        if (!visible && f.time - f.lastContact > 60) {
            f.opponent = -1;
            mob.getNavigation().stop();
            return;
        }
        if (visible) f.lastContact = f.time;
        Vec3 to = player.position().subtract(mob.position());
        double distance = to.horizontalDistance();
        if (!f.broken() && (!f.action.strikes() || f.age() < f.action.impact() - 4)) {
            // Commit the final heading early enough that a sidestep can evade the blow.
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            mob.setYRot(yaw);
            mob.setYHeadRot(yaw);
            mob.setYBodyRot(yaw);
            mob.getLookControl().setLookAt(player, 45, 20);
        }
        // A successful deflection commits to a reply before the normal guard/attack lottery.
        // Start from the recoil itself, even when the initial cut just reached the guard.
        if (f.action.deflection()) {
            mob.getNavigation().stop();
            if (f.age() >= Fighter.RIPOSTE_DELAY && visible) {
                attack(mob, f, Fighter.RIPOSTE);
            }
            return;
        }
        if (f.linking() && f.age() >= DIAGONAL.impact() + Fighter.COMBO_LINK) {
            if (visible && distance <= DuelGeometry.FOLLOW && Math.abs(to.y) <= 1.25) attack(mob, f, SWEEP);
            else f.followUp = false;
        }
        if (f.vulnerable() || (f.action != IDLE && f.action != GUARD)) {
            mob.getNavigation().stop();
            return;
        }

        Fighter rival = Duels.state(player);
        if (f.time - f.nextMove > 45) f.resistance = 0;
        if (visible && distance < 2.55 && rival.action.strikes() && rival.age() >= 2
                && rival.age() < rival.action.impact() && rival.action != FINISHER
                && f.action == IDLE && !f.followUp && f.time >= f.nextMove - 15) {
            f.play(GUARD);
        }
        if (f.action == GUARD) {
            mob.getNavigation().stop();
            if (f.age() < 8) return;
            f.play(IDLE);
        }
        if (distance > DuelGeometry.ENGAGE || !visible || Math.abs(to.y) > 1.25) {
            if (mob.getNavigation().isDone() || f.time % 5 == 0) mob.getNavigation().moveTo(player, 0, 1.0);
            if (distance > 2.65) f.followUp = false;
            return;
        }
        mob.getNavigation().stop();
        if (f.time < f.nextMove) return;
        boolean sweep = mob.getRandom().nextInt(3) == 0;
        attack(mob, f, sweep ? SWEEP : DIAGONAL);
    }

    private static void attack(Soldier mob, Fighter f, Action action) {
        f.play(action);
        f.followUp = action == DIAGONAL && mob.getRandom().nextBoolean();
        f.nextMove = f.time + f.action.duration() + 10 + mob.getRandom().nextInt(9);
    }
}
