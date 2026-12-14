package dev.sekiromc.combat;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static dev.sekiromc.combat.Action.*;
import static org.junit.jupiter.api.Assertions.*;

final class FighterTest {
    private final Fighter f = new Fighter();

    private void key(Input key) { f.key(key, 0, 0, false); }
    private void waitTicks(int count) { for (int i = 0; i < count; i++) f.tick(1); }
    private void tap() { key(Input.ATTACK); key(Input.RELEASE_ATTACK); }
    private void parry() { key(Input.GUARD); key(Input.RELEASE_GUARD); }

    @Test void quickPressSurvivesEvenWithinOneTick() {
        parry();
        assertEquals(4, f.parryTicks());
        waitTicks(3);
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, true));
        assertEquals(DEFLECT_LEFT, f.action);
        waitTicks(1);
        tap();
        assertEquals(COUNTER, f.action);
    }

    @Test void fourTicksBecomesOrdinaryGuard() {
        key(Input.GUARD);
        waitTicks(4);
        assertEquals(Fighter.Defense.HIT, f.defend(false, true));
        assertEquals(Fighter.Defense.BLOCK, f.defend(true, true));
        assertEquals(29, f.posture);
        waitTicks(7);
        assertEquals(GUARD, f.action);
        assertEquals(0, f.parryTicks());
    }

    @Test void emptyGuardPressesShrinkWindowButGoodTimingResetsIt() {
        for (int width = 4; width > 0; width--) {
            parry();
            assertEquals(width, f.parryTicks());
            if (width > 1) waitTicks(1);
        }
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, false));
        waitTicks(2);
        parry();
        assertEquals(4, f.parryTicks());
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, true));
    }

    @Test void perfectDefenseNeverBreaksAtFullPosture() {
        f.posture = 99;
        key(Input.GUARD);
        f.defend(true, false);
        assertEquals(100, f.posture);
        assertFalse(f.broken());
        waitTicks(8);
        f.defend(true, false);
        assertTrue(f.broken());
        waitTicks(14);
        key(Input.STEP);
        assertEquals(DODGE, f.action);
        assertTrue(f.posture < 100);
    }

    @Test void earlyGuardCancelsAndLateGuardBuffersInsteadOfAnExtraSlash() {
        tap();
        waitTicks(1);
        key(Input.GUARD);
        assertEquals(GUARD, f.action);
        waitTicks(5);
        key(Input.RELEASE_GUARD);
        tap();
        waitTicks(5);
        tap();
        assertEquals(Input.ATTACK.ordinal(), f.buffered());
        key(Input.GUARD);
        assertEquals(SLASH_1, f.action);
        waitTicks(2);
        assertEquals(GUARD, f.action);
        waitTicks(8);
        assertEquals(GUARD, f.action);
    }

    @Test void staleQueueExpires() {
        tap();
        waitTicks(2);
        tap();
        waitTicks(10);
        assertEquals(IDLE, f.action);
    }

    @Test void heldAttackAndGuardBranches() {
        key(Input.GUARD);
        key(Input.ATTACK);
        assertEquals(CHARGE, f.action);
        waitTicks(9);
        assertEquals(CHARGE, f.action);
        waitTicks(1);
        assertEquals(THRUST, f.action);
        waitTicks(18);
        assertEquals(GUARD, f.action);
    }

    @Test void releaseBeforeTenCutsOnceAndTenCommitsToOneThrust() {
        for (boolean guarding : new boolean[]{false, true}) {
            for (int held = 0; held <= 14; held++) {
                Fighter actor = new Fighter();
                if (guarding) actor.key(Input.GUARD, 0, 0, false);
                actor.key(Input.ATTACK, 0, 0, false);
                assertEquals(CHARGE, actor.action);
                Action expected = held >= 10 ? THRUST : guarding ? GUARD_CUT : SLASH_1;
                int contacts = 0;
                for (int t = 0; t <= 26; t++) {
                    if (t == held) actor.key(Input.RELEASE_ATTACK, 0, 0, false);
                    if (t < Math.min(10, held)) assertEquals(CHARGE, actor.action);
                    if (t == Math.min(10, held)) assertEquals(expected, actor.action);
                    if (actor.action.strikes() && actor.age() == actor.action.impact()) {
                        assertEquals(expected, actor.action);
                        assertEquals(held >= 10 ? 13 : Math.max(expected.impact(), held + 3), t);
                        contacts++;
                    }
                    actor.tick(1);
                }
                assertEquals(1, contacts, "Held for " + held);
            }
        }
    }

    @Test void holdingAnyFollowUpIncludingWrapAroundCannotConvertTheCombo() {
        tap();
        waitTicks(10);
        for (Action next : new Action[]{SLASH_2, SLASH_3, SLASH_1, SLASH_2}) {
            key(Input.ATTACK);
            assertEquals(next, f.action);
            waitTicks(next.impact());
            assertEquals(next, f.action);
            waitTicks(12 - next.impact());
            assertEquals(IDLE, f.action);
            key(Input.RELEASE_ATTACK);
        }
        waitTicks(19);
        key(Input.ATTACK);
        waitTicks(10);
        assertEquals(THRUST, f.action);
    }

    @Test void heldBufferedSecondCutStartsAtRecoveryAndIgnoresChargeTimer() {
        tap();
        waitTicks(5);
        key(Input.ATTACK);
        waitTicks(3);
        assertEquals(SLASH_2, f.action);
        waitTicks(5);
        assertEquals(SLASH_2.impact(), f.age());
        waitTicks(9);
        assertEquals(IDLE, f.action);
    }

    @Test void cancelingWindupNeverLeaksAnAttackOnRelease() {
        key(Input.ATTACK);
        waitTicks(8);
        key(Input.GUARD);
        key(Input.RELEASE_ATTACK);
        waitTicks(12);
        assertEquals(GUARD, f.action);
    }

    @Test void repeatedTapsChainOnlyOneHitPerRecovery() {
        tap();
        waitTicks(5);
        tap(); tap(); tap();
        waitTicks(3);
        assertEquals(SLASH_2, f.action);
        waitTicks(6);
        tap();
        waitTicks(2);
        assertEquals(SLASH_3, f.action);
        waitTicks(20);
        tap();
        assertEquals(SLASH_1, f.action);
    }

    @Test void enemyDeflectionClearsTheComboAndNeverQueuesAMashedAttack() {
        tap();
        waitTicks(SLASH_1.impact());
        tap();
        assertEquals(Input.ATTACK.ordinal(), f.buffered());
        f.onRepelled();
        int untilImpact = Fighter.RIPOSTE_DELAY + Fighter.RIPOSTE.impact();
        for (int tick = 0; tick < untilImpact; tick++) {
            tap();
            assertEquals(-1, f.buffered());
            assertFalse(f.action.strikes());
            waitTicks(1);
        }
        assertEquals(IDLE, f.action);
        tap();
        assertEquals(SLASH_1, f.action);
    }

    @Test void deflectedPlayerCanStillDefendAndTakeBackTheTurn() {
        f.onRepelled();
        key(Input.GUARD);
        tap();
        waitTicks(Fighter.RIPOSTE_DELAY);
        assertEquals(GUARD, f.action);
        key(Input.RELEASE_GUARD);
        waitTicks(Fighter.RIPOSTE.impact() - 2);
        parry();
        waitTicks(1);
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, false));
        waitTicks(1);
        tap();
        assertEquals(COUNTER, f.action);
    }

    @Test void deflectionAllowsAnEarlyDodgeButNoAttackCancelOutOfTheDodge() {
        f.onRepelled();
        key(Input.STEP);
        waitTicks(Fighter.RIPOSTE_DELAY);
        assertEquals(DODGE, f.action);
        waitTicks(DODGE.duration() - 1);
        tap();
        assertEquals(DODGE, f.action);
        assertEquals(-1, f.buffered());
    }

    @Test void rightThenLeftJustBeforeContactDoesNotCancelTheParry() {
        parry();
        f.key(Input.ATTACK, 0, 0, false, true);
        key(Input.RELEASE_ATTACK);
        waitTicks(3);
        assertEquals(GUARD, f.action);
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, false));
        waitTicks(1);
        assertEquals(COUNTER, f.action);
        assertEquals(0, f.counterTicks());
        assertEquals(-1, f.buffered());
    }

    @Test void preemptiveCounterBecomesAGuardCutIfTheIncomingBladeMisses() {
        parry();
        f.key(Input.ATTACK, 0, 0, false, true);
        key(Input.RELEASE_ATTACK);
        waitTicks(4);
        assertEquals(GUARD_CUT, f.action);
        assertEquals(0, f.counterTicks());
    }

    @Test void evenTheLastCounterInputLandsBeforeASingleAttackerCanGuardOrAttack() {
        for (Action attack : new Action[]{DIAGONAL, SWEEP}) {
            for (int delay = 1; delay <= Fighter.COUNTER_WINDOW; delay++) {
                Fighter player = new Fighter();
                Fighter enemy = attacking(attack, false, 0);
                player.key(Input.GUARD, 0, 0, false);
                assertEquals(Fighter.Defense.DEFLECT, player.defend(true, attack == DIAGONAL));
                enemy.onGuarded(true);
                assertEquals(REEL, enemy.action);
                for (int i = 1; i <= delay; i++) {
                    if (i > 1) enemy.tick(1);
                    player.tick(1);
                }
                player.key(Input.ATTACK, 0, 0, false);
                assertEquals(COUNTER, player.action);
                for (int i = 0; i < COUNTER.impact(); i++) {
                    enemy.tick(1);
                    player.tick(1);
                    assertTrue(enemy.vulnerable());
                    assertTrue(enemy.nextMove > enemy.time);
                }
                assertEquals(COUNTER.impact(), player.age());
            }
        }
    }

    @Test void counterExpiresOrIsConsumedByADodge() {
        parry();
        f.defend(true, false);
        waitTicks(Fighter.COUNTER_WINDOW + 1);
        tap();
        assertEquals(SLASH_1, f.action);
        waitTicks(SLASH_1.duration());
        parry();
        f.defend(true, false);
        waitTicks(1);
        key(Input.STEP);
        assertEquals(0, f.counterTicks());
    }

    @Test void cleanFirstSlashConfirmsOnlyOneImmediateFollowUp() {
        f.onSoldierHit(SLASH_1, 21);
        waitTicks(SLASH_1.duration() - SLASH_1.impact() + SLASH_2.impact());
        assertTrue(f.vulnerable());
        f.onSoldierHit(SLASH_2, 21);
        waitTicks(HIT.duration());
        assertFalse(f.vulnerable());
        assertEquals(IDLE, f.action);
    }

    @Test void ordinaryWindupCanBeInterruptedUntilTheLastTwoTicks() {
        for (Action attack : new Action[]{DIAGONAL, SWEEP}) {
            Fighter early = attacking(attack, true, 3);
            early.onSoldierHit(SLASH_1, 21);
            assertEquals(HIT, early.action);
            assertFalse(early.followUp);
            for (int remaining : new int[]{1, 2}) {
                Fighter late = attacking(attack, false, remaining);
                late.onSoldierHit(SLASH_1, 21);
                assertEquals(attack, late.action);
                assertEquals(21, late.posture);
                assertFalse(late.vulnerable());
            }
        }
    }

    @Test void linkedSweepResistsInterruptionUntilItsOwnParry() {
        Fighter mob = attacking(DIAGONAL, true, 0);
        mob.onGuarded(true);
        assertTrue(mob.linking());
        assertFalse(mob.vulnerable());
        for (int i = 0; i < Fighter.COMBO_LINK; i++) mob.tick(1);
        mob.play(SWEEP);
        assertTrue(mob.comboThreat());
        mob.onSoldierHit(COUNTER, 21);
        assertEquals(SWEEP, mob.action);
        for (int i = 0; i < SWEEP.impact(); i++) mob.tick(1);
        assertFalse(mob.comboThreat());
        mob.onGuarded(true);
        assertEquals(REEL, mob.action);
        assertTrue(mob.vulnerable());
        assertEquals(99, mob.posture);
    }

    @Test void postureBreakAlwaysStopsACommittedAttackOrCombo() {
        Fighter combo = attacking(DIAGONAL, true, 0);
        combo.posture = 75;
        combo.onGuarded(true);
        assertTrue(combo.broken());
        assertFalse(combo.comboThreat());
        Fighter strike = attacking(SWEEP, false, 1);
        strike.posture = 85;
        strike.onSoldierHit(SLASH_1, 21);
        assertTrue(strike.broken());
    }

    private static Fighter attacking(Action attack, boolean combo, int ticksBeforeImpact) {
        Fighter mob = new Fighter();
        mob.ai = true;
        mob.play(attack);
        mob.followUp = combo && attack == DIAGONAL;
        for (int i = 0; i < attack.impact() - ticksBeforeImpact; i++) mob.tick(1);
        return mob;
    }

    @Test void aBlockedSoldierTakesTwoShortStepsWithoutLeavingCounterRange() {
        for (double initial : new double[]{.7, 1.5, 1.9, 2.05}) {
            Fighter mob = attacking(SWEEP, false, 0);
            mob.onGuarded(false);
            assertEquals(REEL, mob.action);
            assertEquals(0, mob.posture);
            double gap = initial;
            for (int i = 1; i <= REEL.duration(); i++) {
                mob.tick(1);
                gap += mob.retreatStep(gap);
                if (i == 4 && initial == .7) assertEquals(.925, gap, .0001);
            }
            assertEquals(Math.max(initial, Math.min(initial + .45, DuelGeometry.FOLLOW)), gap, .0001);
            assertEquals(IDLE, mob.action);
        }
    }

    @Test void ordinaryBlockDoesNotCancelTheSecondStrikeOfAChain() {
        Fighter mob = attacking(DIAGONAL, true, 0);
        mob.onGuarded(false);
        assertTrue(mob.linking());
        assertEquals(0, mob.retreatStep(1));
    }

    @Test void lowHealthSlowsRecoveryAndHoldingGuardDoublesIt() {
        f.posture = 80;
        waitTicks(10);
        assertEquals(70, f.posture);
        key(Input.GUARD);
        waitTicks(10);
        assertEquals(50, f.posture);
        for (int i = 0; i < 10; i++) f.tick(.2f);
        assertEquals(46, f.posture);
    }

    @Test void openingTakesPriorityOverDefense() {
        f.contact(42);
        key(Input.GUARD);
        f.key(Input.ATTACK, 0, 0, true);
        f.contact(37);
        assertEquals(FINISHER, f.action);
        assertEquals(42, f.finisherTarget);
    }

    @Test void aLastTickFinisherStillHasTimeToConnect() {
        assertFalse(f.capture(42));
        f.strain(100, false);
        waitTicks(STAGGER.duration() - 1);
        assertTrue(f.capture(42));
        assertFalse(f.capture(43));
        assertEquals(42, f.opponent);
        waitTicks(KICK_TICK);
        assertEquals(CAUGHT, f.action);
        assertTrue(FINISHER.impact() < KICK_TICK && KICK_TICK < FINISHER.duration());
        assertTrue(CAUGHT.duration() >= KICK_TICK + 20);
    }

    @Test void aFinisherClearsBufferedAttacksAndCannotRetargetOrRepeat() {
        f.contact(12);
        tap();
        waitTicks(SLASH_1.impact());
        tap();
        assertEquals(Input.ATTACK.ordinal(), f.buffered());
        f.key(Input.ATTACK, 0, 0, true);
        assertEquals(FINISHER, f.action);
        assertEquals(-1, f.buffered());
        key(Input.RELEASE_ATTACK);
        f.contact(15);
        waitTicks(FINISHER.impact());
        f.key(Input.ATTACK, 0, 0, true);
        waitTicks(KICK_TICK - FINISHER.impact());
        assertEquals(KICK_TICK, f.age());
        assertEquals(12, f.finisherTarget);
        waitTicks(FINISHER.duration() - KICK_TICK);
        assertEquals(IDLE, f.action);
        assertEquals(-1, f.finisherTarget);
    }

    @Test void swingLeadsContactAndFinisherUsesOnlyItsOwnCue() {
        for (Action action : Action.values()) {
            if (action.strikes() && action != FINISHER) {
                assertTrue(action.swingCue() > 0 && action.swingCue() < action.impact());
            } else assertEquals(-1, action.swingCue());
        }
        assertEquals(2, DIAGONAL.impact() - DIAGONAL.swingCue());
        assertEquals(2, SWEEP.impact() - SWEEP.swingCue());
        assertTrue(FINISHER.impact() < DRIVE_TICK && DRIVE_TICK < KICK_TICK);
    }

    @Test void finisherContactIsStraightAndAtTorsoHeight() throws Exception {
        var hit = read("arcs").getAsJsonArray("FINISHER").get(4).getAsJsonArray();
        double front = hit.get(2).getAsDouble(), tip = hit.get(5).getAsDouble();
        assertTrue(front < .8 && tip > 1.3);
        double t = (1 - front) / (tip - front);
        double side = (1 - t) * hit.get(0).getAsDouble() + t * hit.get(3).getAsDouble();
        double height = (1 - t) * hit.get(1).getAsDouble() + t * hit.get(4).getAsDouble();
        assertEquals(0, side, .05);
        assertEquals(1.12, height, .08);
    }

    @Test void aSecondParrySurvivesTheEndOfTheFirstAnimation() {
        parry();
        f.defend(true, true);
        waitTicks(6);
        parry();
        waitTicks(3);
        assertEquals(1, f.parryTicks());
        assertEquals(Fighter.Defense.DEFLECT, f.defend(true, false));
    }

    @Test void aSecondClickCannotConvertTheFirstAttackToAThrust() {
        tap();
        waitTicks(2);
        key(Input.ATTACK);
        waitTicks(2);
        assertEquals(SLASH_1, f.action);
    }

    @Test void animationTracksCoverEveryActionAndImpact() throws Exception {
        var motions = read("motions");
        var arcs = read("arcs");
        read("boss_motions").entrySet().forEach(e -> motions.add(e.getKey(), e.getValue()));
        read("boss_arcs").entrySet().forEach(e -> arcs.add(e.getKey(), e.getValue()));
        for (Action move : Action.values()) {
            if (move == REEL || move == CAUGHT) {
                assertFalse(move.strikes());
                assertFalse(motions.has(move.name()));
                continue;
            }
            var keys = motions.getAsJsonArray(move.name());
            assertEquals(0, keys.get(0).getAsJsonObject().get("t").getAsFloat(), .0001);
            assertEquals(1, keys.get(keys.size() - 1).getAsJsonObject().get("t").getAsFloat(), .0001);
            for (int hit = 0; hit < move.hitCount(); hit++) {
                var arc = arcs.getAsJsonArray(move.traceKey(hit));
                assertEquals(9, arc.size());
                for (var sample : arc) assertEquals(6, sample.getAsJsonArray().size());
                double reach = arc.get(4).getAsJsonArray().get(5).getAsDouble();
                assertTrue(reach >= (move == FINISHER ? 1.8 : move.bossClip() ? 2.14 : 2.05), move.traceKey(hit));
            }
        }
        // Positive local X is the attacker's right, the viewer's left.
        var left = arcs.getAsJsonArray("BOSS_LEFT");
        var right = arcs.getAsJsonArray("BOSS_RIGHT");
        assertTrue(left.get(0).getAsJsonArray().get(3).getAsDouble() > 0);
        assertTrue(left.get(8).getAsJsonArray().get(3).getAsDouble() < 0);
        assertTrue(left.get(0).getAsJsonArray().get(4).getAsDouble() > 1.5);
        assertTrue(right.get(0).getAsJsonArray().get(3).getAsDouble() < 0);
        assertTrue(right.get(8).getAsJsonArray().get(3).getAsDouble() > 0);
        assertTrue(arcs.getAsJsonArray("RED_SWEEP").get(4).getAsJsonArray().get(4).getAsDouble() < .55);
        var diagonal = arcs.getAsJsonArray("DIAGONAL");
        var sweep = arcs.getAsJsonArray("SWEEP");
        assertTrue(diagonal.get(0).getAsJsonArray().get(3).getAsFloat() > 0);
        assertTrue(diagonal.get(8).getAsJsonArray().get(3).getAsFloat() < 0);
        assertTrue(diagonal.get(0).getAsJsonArray().get(4).getAsFloat() >
                diagonal.get(8).getAsJsonArray().get(4).getAsFloat());
        assertTrue(sweep.get(0).getAsJsonArray().get(3).getAsFloat() < 0);
        assertTrue(sweep.get(8).getAsJsonArray().get(3).getAsFloat() > 0);
    }

    private com.google.gson.JsonObject read(String name) throws Exception {
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/assets/sekiromc/" + name + ".json"));
             var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
