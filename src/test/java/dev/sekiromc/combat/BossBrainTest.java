package dev.sekiromc.combat;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static dev.sekiromc.combat.Action.*;
import static org.junit.jupiter.api.Assertions.*;

final class BossBrainTest {
    private final BossBrain brain = new BossBrain();
    private final Fighter boss = new Fighter(true);

    BossBrainTest() {
        boss.ai = true;
    }

    private Action tick(double gap) {
        boss.tick(1);
        Action next = brain.choose(boss, gap, false, 0);
        if (next != null) boss.play(next);
        return boss.action;
    }

    private void hold(Action action, double gap) {
        for (int age = 1; age < action.duration(); age++) {
            assertEquals(action, tick(gap));
            assertEquals(age, boss.age());
        }
    }

    @Test void parriedCutRetreatsThenLandsBeforeEitherPeril() {
        for (Action peril : new Action[]{RED_THRUST, RED_SWEEP}) {
            boss.play(REEL);
            brain.deflected(BOSS_LEFT);
            hold(REEL, 2.1);
            assertEquals(LEAP_CUT, tick(2.1));
            hold(LEAP_CUT, DuelGeometry.GAP);
            // A block displaced the player by 1.2 blocks. Either answer must still reach.
            assertEquals(peril, tick(3.3));
            assertEquals(DuelGeometry.GAP, afterSteps(peril, 3.3), .001);
        }
    }

    @Test void interruptedMovesCannotResumeTheirFollowUps() {
        for (Action move : new Action[]{REEL, LEAP_CUT, BOW_ROLL}) {
            boss.play(move);
            if (move == REEL) brain.deflected(BOSS_RIGHT);
            tick(1.5);
            boss.play(HIT);
            boss.nextMove = boss.time + 60;
            hold(HIT, 1.5);
            for (int i = 0; i < move.duration(); i++) assertEquals(IDLE, tick(1.5));
        }
    }

    @Test void defensePreemptsTheOpenerAndDeflectionForcesTheReply() {
        boss.nextMove = 30;
        assertEquals(GUARD, brain.choose(boss, 1.5, true, 0));
        boss.play(DEFLECT);
        assertEquals(DEFLECT, tick(1.5));
        assertEquals(BOSS_RIGHT, tick(1.5));
    }

    @Test void closePressureUsesBothCutsAndEverySpecialEvenWithConstantRolls() {
        var seen = EnumSet.noneOf(Action.class);
        for (int i = 0; i < 8; i++) {
            Action action = brain.choose(boss, 1.5, false, 0);
            assertEquals(i % 2 == 0, action == BOSS_LEFT || action == BOSS_RIGHT);
            seen.add(action);
        }
        assertEquals(EnumSet.of(BOSS_LEFT, BOSS_RIGHT, LEAP_CUT, FLURRY, BOW_POWER, BOW_VOLLEY), seen);
    }

    @Test void rollRequiresSpaceAndOnlyLinksIfItReachedTheTarget() {
        assertNull(brain.choose(boss, 3, false, 0));
        assertEquals(BOW_POWER, brain.choose(boss, 10, false, 0));
        assertNull(brain.choose(boss, 10, false, 0));
        assertEquals(BOW_ROLL, brain.choose(boss, 7.4, false, 0));
        double gap = afterSteps(BOW_ROLL, 7.4);
        assertEquals(DuelGeometry.GAP, gap, .001);
        boss.play(BOW_ROLL);
        hold(BOW_ROLL, 4);
        assertEquals(ROLL_CUT, tick(gap));
        boss.play(BOW_ROLL);
        hold(BOW_ROLL, 4);
        assertEquals(IDLE, tick(4));
    }

    @Test void footworkStopsAtReachAndNeverCorrectsOnAFlurryContact() {
        assertEquals(DuelGeometry.FOLLOW, afterSteps(REEL, 2.1), .001);
        assertEquals(2.58, afterSteps(BOW_POWER, 1.5), .001);
        assertEquals(DuelGeometry.GAP, afterSteps(FLURRY, 3), .001);
        for (int i = 0; i < FLURRY.hitCount(); i++)
            assertEquals(0, BossBrain.stride(FLURRY, FLURRY.impactAt(i), 2));
    }

    @Test void advanceNeverDrivesBothFightersIntoEachOther() {
        for (Action move : new Action[]{BOW_ROLL, ROLL_CUT, FLURRY, BOSS_LEFT, BOSS_RIGHT, RED_SWEEP, RED_THRUST}) {
            assertEquals(DuelGeometry.GAP, afterSteps(move, 2.82), .001, move.name());
            assertEquals(1.9, afterSteps(move, 1.9), .001, move.name());
        }
        assertEquals(0, DuelGeometry.advanceFactor(2));
        assertEquals(.5, DuelGeometry.advanceFactor(2.3), .001);
        assertEquals(1, DuelGeometry.advanceFactor(2.6));
    }

    private static double afterSteps(Action action, double gap) {
        for (int age = 0; age < action.duration(); age++) gap -= BossBrain.stride(action, age, gap);
        return gap;
    }
}
