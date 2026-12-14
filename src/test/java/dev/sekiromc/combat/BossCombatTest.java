package dev.sekiromc.combat;

import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static dev.sekiromc.combat.Action.*;
import static org.junit.jupiter.api.Assertions.*;

final class BossCombatTest {
    private static void advance(Fighter f, int ticks) {
        for (int n = 0; n < ticks; n++) f.tick(1);
    }

    private static Fighter guarding() {
        Fighter player = new Fighter();
        player.key(Input.GUARD, 0, 0, false);
        advance(player, 5);
        return player;
    }

    @Test void onlyActualReleaseFramesEmitProjectiles() {
        for (Action move : Action.values()) {
            int[] frames = IntStream.range(0, move.duration()).filter(move::releaseArrow).toArray();
            assertArrayEquals(switch (move) {
                case BOW_POWER -> new int[]{29};
                case BOW_ROLL -> new int[]{12};
                case BOW_VOLLEY -> new int[]{14, 18, 22, 31};
                default -> new int[0];
            }, frames);
            assertEquals(move.bow(), frames.length > 0);
        }
    }

    @Test void timingAndArmorCoverAllNineIndependentHits() {
        Fighter boss = new Fighter(true);
        boss.play(FLURRY);
        int[] impacts = {9, 17, 33, 40, 46, 50, 54, 58, 73};
        int index = 0;
        for (int age = 0; age < FLURRY.duration(); age++) {
            assertEquals(FLURRY, boss.action);
            assertEquals(age, boss.age());
            assertEquals(index < impacts.length ? impacts[index] : -1, FLURRY.nextImpact(age - 1));
            if (index < impacts.length && age == impacts[index]) {
                assertEquals(index, FLURRY.hitIndex(age));
                if (index >= 4 && index <= 7) assertEquals(15, BossCombat.parryPressure(FLURRY, index));
                index++;
            } else assertEquals(-1, FLURRY.hitIndex(age));
            if (age < 3) boss.onSoldierHit(SLASH_1, 300);
            assertTrue(boss.committed());
            boss.tick(1);
        }
        assertEquals(9, index);
        assertEquals(100, boss.posturePercent());
        assertTrue(boss.broken());
        advance(boss, STAGGER.duration());
        assertEquals(35, boss.posturePercent());
    }

    @Test void pressureAndRecoveryScaleWithBossHealth() {
        assertEquals(90, BossCombat.PIN_PRESSURE);
        assertEquals(80, BossCombat.STOMP_PRESSURE);
        assertEquals(660, Fighter.BOSS_POSTURE);
        for (float hp : new float[]{1f, .7f, .5f, .3f}) {
            Fighter boss = new Fighter(true);
            boss.posture = 330;
            assertEquals(50, boss.posturePercent());
            for (int i = 0; i < 20; i++) boss.tick(hp);
            assertEquals(hp > .8 ? 60 : hp > .6 ? 30 : hp > .4 ? 10 : 5, 330 - boss.posture);
        }
    }

    @Test void reserveStepOnlyForOneOpponentAndOneThrust() {
        Fighter player = guarding();
        player.armPin(11, 42, 9);
        advance(player, 9);
        assertFalse(player.pinReady(10, 42));
        assertFalse(player.pinReady(11, 43));
        assertTrue(player.pinReady(11, 42));
        advance(player, 2);
        assertFalse(player.pinReady(11, 42));
        player.armPin(11, 45, 4);
        player.play(PIN);
        assertFalse(player.pinReady(11, 45));
        assertFalse(player.canCounterPeril());
    }

    @Test void sweepRequiresARealJumpWithinReach() {
        assertFalse(BossCombat.canStomp(10, 1.1, 0));
        assertTrue(BossCombat.canStomp(10, DuelGeometry.GAP, 1.1));
        assertFalse(BossCombat.canStomp(10, 2.5, 1.1));
        assertFalse(BossCombat.canStomp(10, 1.1, 2.5));
        assertTrue(BossCombat.canStomp(10, 1.25, .6));
        assertTrue(BossCombat.canStomp(RED_SWEEP.impact() + 4, 1.5, .8));
        assertFalse(BossCombat.canStomp(RED_SWEEP.impact() + 5, 1.5, .8));
    }

    @Test void ordinaryGuardFailsAgainstPerilAndOnlyThrustCanBeDeflected() {
        for (Action move : new Action[]{RED_THRUST, RED_SWEEP}) {
            assertEquals(Fighter.Defense.HIT, guarding().defend(true, false, move));
            Fighter fresh = new Fighter();
            fresh.key(Input.GUARD, 0, 0, false);
            assertEquals(move == RED_THRUST ? Fighter.Defense.DEFLECT : Fighter.Defense.HIT,
                    fresh.defend(true, false, move));
        }
    }

    @Test void aChargedArrowPinsTheGuardLongerThanALeap() {
        Fighter held = guarding();
        assertEquals(Fighter.Defense.BLOCK, held.defend(true, false, BOW_POWER));
        assertEquals(HEAVY_BLOCK, held.action);
        held.key(Input.ATTACK, 0, 0, false);
        advance(held, 14);
        assertEquals(HEAVY_BLOCK, held.action);
        advance(held, 2);
        assertEquals(GUARD, held.action);
        assertEquals(45, held.posture);
        Fighter other = guarding();
        assertEquals(Fighter.Defense.BLOCK, other.defend(true, false, LEAP_CUT));
        assertEquals(LEAP_BLOCK, other.action);
        assertTrue(LEAP_BLOCK.duration() < HEAVY_BLOCK.duration());
    }

    @Test void parryingTheFastStringNeverPromisesACounterOrSpendsABufferedAttack() {
        Fighter player = new Fighter();
        for (int i = 0; i < 4; i++) {
            player.key(Input.GUARD, 0, 0, false);
            player.key(Input.ATTACK, 0, 0, false, true);
            player.key(Input.RELEASE_ATTACK, 0, 0, false);
            player.key(Input.RELEASE_GUARD, 0, 0, false);
            assertEquals(Fighter.Defense.DEFLECT, player.defend(true, false, FLURRY));
            assertEquals(0, player.counterTicks());
            advance(player, 4);
            assertFalse(player.action.strikes());
        }
    }
}
