package dev.sekiromc.combat;

import static dev.sekiromc.combat.Action.*;

/**
 * One deterministic action clock per combatant. Inputs may arrive between ticks,
 * including press and release in the same tick. Only one future action is retained.
 */
public final class Fighter {
    public enum Defense { HIT, BLOCK, DEFLECT, EVADE }

    // There are two clocks in a clash. Both use the same deflect-to-sweep timing.
    static final int RIPOSTE_DELAY = 2;
    static final Action RIPOSTE = SWEEP;
    static final int COUNTER_WINDOW = 10;
    static final int COMBO_LINK = 4;
    static final int COMMIT_TICKS = 2;
    static final int BOSS_POSTURE = 660;
    final boolean boss;
    private int recoveryRemainder;
    private int pinTarget = -1, pinSerial, pinUntil;

    public Fighter() { this(false); }
    public Fighter(boolean boss) { this.boss = boss; }

    int posturePercent() {
        return boss ? posture * 100 / BOSS_POSTURE : posture;
    }

    Action action = IDLE;
    int time, started, serial, posture;
    int opponent = -1, lock = -1, lastContact, nextMove, resistance;
    int stepForward = 1, stepLeft;
    boolean run, followUp, ai;
    int movedSerial = -1;
    int finisherTarget = -1;
    double speedFactor;
    int lastSerial = -1, lastPosture, lastOpponent, lastBuffer, lastSync;
    boolean lastGuard, lastCombo;
    private boolean holdingGuard, holdingAttack;
    private int attackPressed;
    private Action releaseCut;
    private boolean comboEnd, waitingForImpact;
    private int counterUntil, vulnerableUntil;
    private int parryUntil, raiseUntil, fatigue, lastRaise = -100, recoverAt;
    private int chainUntil, chain, attackUnlock;
    private int expires;
    private Input pending;

    public int age() { return time - started; }
    public int parryTicks() { return Math.max(0, parryUntil - time); }
    int counterTicks() { return Math.max(0, counterUntil - time); }
    int buffered() { return pending == null ? -1 : pending.ordinal(); }
    public boolean broken() { return action == STAGGER; }
    public boolean guarding() {
        return action == GUARD || action == BLOCK || (action.deflection() && (holdingGuard || time < raiseUntil));
    }
    boolean sprinting() { return run && action == IDLE; }
    boolean repelled() { return time < attackUnlock; }

    void onRepelled() {
        play(HIT);
        attackUnlock = time + RIPOSTE_DELAY + RIPOSTE.impact();
    }

    // A planned second cut only gains priority once the first has reached contact.
    boolean linking() { return action == DIAGONAL && followUp && age() >= DIAGONAL.impact(); }
    boolean comboThreat() {
        return linking() || (comboEnd && age() < SWEEP.impact())
                || action == FLURRY && action.nextImpact(age()) > 0
                || action == BOW_ROLL || action == BOW_VOLLEY && age() < 31;
    }
    boolean vulnerable() { return time < vulnerableUntil; }

    boolean committed() {
        int remaining = action.impact() - age();
        if (action.bow()) return action == BOW_ROLL && age() >= 12 || action == BOW_VOLLEY && age() >= 8 && age() < 35;
        return action == FLURRY || comboThreat() || (action.strikes() && remaining > 0 && remaining <= COMMIT_TICKS);
    }

    void onGuarded(boolean perfect) {
        resistance = 0;
        if (perfect) strain(39, false);
        if (broken() || linking()) return;
        play(REEL);
        if (!perfect) {
            nextMove = Math.max(nextMove, time + REEL.duration() + 2);
            return;
        }
        // The soldier ticks before the player. Cover the last valid input plus the
        // counter's travel time, including the tick on which its damage resolves.
        vulnerableUntil = time + COUNTER_WINDOW + COUNTER.impact() + 1;
        nextMove = vulnerableUntil + 2;
    }

    double retreatStep(double gap) {
        if (action != REEL || age() < 1 || age() > 8) return 0;
        double part = switch ((age() - 1) % 4) {
            case 0 -> .06;
            case 1 -> .14;
            case 2 -> .18;
            default -> .12;
        };
        return Math.min(.45 * part, Math.max(0, DuelGeometry.FOLLOW - gap));
    }

    void onSoldierHit(Action incoming, int pressure) {
        resistance = 0;
        strain(pressure, false);
        if (broken() || committed()) return;
        play(HIT);
        // Only a clean opener confirms the next normal cut. A blocked opener still
        // lets the soldier parry and hitting with cut two cannot renew the opening.
        int secondHit = SLASH_1.duration() - SLASH_1.impact() + SLASH_2.impact();
        vulnerableUntil = time + (incoming == SLASH_1 ? secondHit + 1 : HIT.duration());
        nextMove = time + 12;
    }

    public void play(Action next) {
        comboEnd = next == SWEEP && linking();
        if (next != DIAGONAL) followUp = false;
        if (next != GUARD && next != IDLE) counterUntil = 0;
        if (next == STAGGER) vulnerableUntil = 0;
        action = next;
        started = time;
        serial++;
        releaseCut = null;
        if (next == FINISHER) {
            finisherTarget = lock >= 0 ? lock : opponent;
            pending = null;
            waitingForImpact = false;
            chain = 0;
        } else finisherTarget = -1;
        if (next != GUARD && !next.deflection()) parryUntil = raiseUntil = 0;
        if (next != IDLE && next != GUARD) pinTarget = -1;
        if (next == HIT || next == REEL || next == STAGGER || next == BLOCK || next.deflection()
                || next == PIN || next == STOMP || next.bracing()) {
            pending = null;
            waitingForImpact = false;
            chain = 0;
            holdingAttack = false;
            attackUnlock = 0;
        }
    }

    private boolean canStart(Input input) {
        return switch (action) {
            case IDLE, GUARD -> true;
            case CHARGE -> input != Input.ATTACK;
            case DEFLECT, DEFLECT_LEFT -> input == Input.GUARD || age() >= 1;
            case BLOCK -> input == Input.GUARD || age() >= 4;
            case STAGGER -> input == Input.STEP && age() >= 14;
            case FINISHER, DIAGONAL, SWEEP, REEL, CAUGHT -> false;
            case PIN, STOMP -> age() >= 6;
            case HEAVY_BLOCK, LEAP_BLOCK -> age() >= action.duration() - 1;
            case HIT -> age() >= (repelled() ? RIPOSTE_DELAY : HIT.duration() - 1);
            case DODGE -> age() >= DODGE.duration() - 1;
            default -> (input != Input.ATTACK && age() < 2)
                    || age() >= action.duration() - (input == Input.ATTACK ? 2 : 3);
        };
    }

    public void key(Input key, int forward, int left, boolean opening) {
        key(key, forward, left, opening, false);
    }

    public void key(Input key, int forward, int left, boolean opening, boolean incoming) {
        switch (key) {
            case LOCK, AIR_STEP -> { return; }
            case RUN -> { run = true; return; }
            case STOP_RUN -> { run = false; return; }
            case RELEASE_ATTACK -> {
                holdingAttack = false;
                if (action == CHARGE && releaseCut != null) {
                    // Credit the shared preparation without skipping the sound or contact.
                    int credit = Math.min(age(), releaseCut.impact() - 3);
                    play(releaseCut);
                    started -= credit;
                    if (chain > 0) chainUntil = started + 18;
                }
                return;
            }
            case RELEASE_GUARD -> {
                holdingGuard = false;
                if (action == GUARD && time >= raiseUntil) play(IDLE);
                return;
            }
            case GUARD -> {
                if (holdingGuard) return;
                holdingGuard = true;
                holdingAttack = false;
            }
            case ATTACK -> {
                // Ignore mashing entirely, including the input buffer. A guard or step
                // during recoil must survive an extra click and may answer the reply.
                if (holdingAttack || repelled()) return;
                holdingAttack = true;
                attackPressed = time;
                // Only a fresh press on an existing opening can trigger the paired move.
                if (opening && action.allowsFinisher(age())) {
                    play(FINISHER);
                    return;
                }
            }
            case STEP -> {
                stepLeft = Integer.signum(left);
                stepForward = forward == 0 && left == 0 ? 1 : Integer.signum(forward);
            }
        }
        pending = key;
        // Right then left can reach the server just before the blade. Keep guarding
        // through that impact, but don't delay a normal guard cut against an idle foe.
        waitingForImpact = key == Input.ATTACK && incoming && guarding() && !opening
                && parryTicks() > 0 && counterTicks() == 0;
        expires = waitingForImpact ? parryUntil : time + (key == Input.ATTACK ? 3 : 2);
        consume();
    }

    private void consume() {
        if (pending == null) return;
        if (time > expires) { pending = null; return; }
        if ((waitingForImpact && time < parryUntil) || !canStart(pending)) return;
        Input key = pending;
        pending = null;
        waitingForImpact = false;
        if (key == Input.GUARD) {
            fatigue = time - lastRaise < 10 ? Math.min(3, fatigue + 1) : 0;
            lastRaise = time;
            int window = (sprinting() ? 8 : 4) - fatigue;
            if (!action.deflection()) play(GUARD);
            parryUntil = raiseUntil = time + window;
            chain = 0;
        } else if (key == Input.STEP) {
            if (broken()) posture = 35;
            play(DODGE);
            chain = 0;
        } else {
            if (counterTicks() > 0) play(COUNTER);
            else if (guarding()) prepareCut(GUARD_CUT);
            else if (sprinting()) play(DASH_CUT);
            else {
                boolean continuing = chain != 0 && time <= chainUntil;
                chain = continuing ? chain % 3 + 1 : 1;
                chainUntil = time + 18;
                Action cut = switch (chain) { case 2 -> SLASH_2; case 3 -> SLASH_3; default -> SLASH_1; };
                // Even the 3 -> 1 wrap is a normal follow-up until the chain expires.
                if (continuing) play(cut);
                else prepareCut(cut);
                return;
            }
            chain = 0;
        }
    }

    private void prepareCut(Action cut) {
        // A complete press/release can arrive while the previous move is recovering.
        if (!holdingAttack) {
            play(cut);
            return;
        }
        play(CHARGE);
        releaseCut = cut;
        started = attackPressed;
    }

    boolean canCounterPeril() {
        return !repelled() && (action == IDLE || action == GUARD || action.deflection()
                || action == BLOCK && age() >= 4 || action == HIT && age() >= HIT.duration() - 1
                || action.bracing() && age() >= action.duration() - 1);
    }

    // Reserve the step for this particular thrust. Validate distance and contact again on impact.
    void armPin(int id, int serial, int remaining) {
        pinTarget = id;
        pinSerial = serial;
        pinUntil = time + remaining + 1;
        pending = null;
        waitingForImpact = false;
    }

    boolean pinReady(int id, int serial) {
        return pinTarget == id && pinSerial == serial && time <= pinUntil && canCounterPeril();
    }

    public void tick(float healthFraction) {
        time++;
        if (posture > 0 && !broken() && !sprinting() && time >= recoverAt && action != CAUGHT
                && !(action == FLURRY && posture == BOSS_POSTURE)) {
            if (boss) {
                // Wiki base 60/s with 1, 1/2, 1/6 or 1/12 recovery. Accumulate quarter points.
                recoveryRemainder += healthFraction >= .8f ? 12 : healthFraction >= .6f ? 6 : healthFraction >= .4f ? 2 : 1;
                posture = Math.max(0, posture - recoveryRemainder / 4);
                recoveryRemainder %= 4;
            } else {
                int interval = healthFraction <= .25f ? 5 : healthFraction <= .5f ? 3 : healthFraction <= .75f ? 2 : 1;
                if (time % interval == 0) posture = Math.max(0, posture - (action == GUARD ? 2 : 1));
            }
        }
        if (action == CHARGE) {
            if (age() >= CHARGE.duration()) {
                chain = 0;
                play(THRUST);
            }
        } else if (action == GUARD) {
            if (!ai && !holdingGuard && time >= raiseUntil && !waitingForImpact) play(IDLE);
        } else if (action != IDLE && age() >= action.duration()) {
            if (action == FLURRY && posture == BOSS_POSTURE) {
                play(STAGGER);
                return;
            }
            if (broken()) posture = boss ? BOSS_POSTURE * 35 / 100 : 35;
            // The next timed guard may already have begun during the previous recoil.
            play(action.deflection() && (time < raiseUntil || holdingGuard) ? GUARD : IDLE);
        }
        consume();
        // Holding through recovery restores ordinary guard, never another perfect window.
        if (action == IDLE && holdingGuard) play(GUARD);
    }

    public Defense defend(boolean facing, boolean fromLeft) {
        return defend(facing, fromLeft, IDLE);
    }

    Defense defend(boolean facing, boolean fromLeft, Action move) {
        if (move == RED_SWEEP) return Defense.HIT;
        if (action == DODGE && age() < (stepForward > 0 ? 5 : 3)) return Defense.EVADE;
        if (!facing || !guarding() || move == RED_THRUST && time >= parryUntil) return Defense.HIT;
        if (time < parryUntil) {
            lastRaise = -100;
            boolean bufferedCounter = pending == Input.ATTACK && waitingForImpact;
            play(fromLeft ? DEFLECT_LEFT : DEFLECT);
            parryUntil = raiseUntil = time + 2;
            counterUntil = move == FLURRY || move.bow() ? 0 : time + COUNTER_WINDOW + 1;
            if (bufferedCounter && counterUntil > time) {
                pending = Input.ATTACK;
                expires = time + 1;
            }
            strain(move == FLURRY || move == BOW_VOLLEY ? 3 : 6, true);
            return Defense.DEFLECT;
        }
        play(move == BOW_POWER ? HEAVY_BLOCK : move == LEAP_CUT ? LEAP_BLOCK : BLOCK);
        strain(switch (move) {
            case BOW_POWER, LEAP_CUT -> 45;
            case FLURRY -> 16;
            case BOW_VOLLEY -> 14;
            default -> 29;
        }, false);
        return Defense.BLOCK;
    }

    void strain(int amount, boolean perfect) {
        if (broken()) return;
        int limit = boss ? BOSS_POSTURE : 100;
        posture = Math.min(limit, posture + amount);
        recoverAt = time + 36;
        if (posture == limit && !perfect && action != FLURRY) play(STAGGER);
    }

    public void contact(int id) {
        opponent = id;
        lastContact = time;
    }

    boolean capture(int playerId) {
        if (!broken()) return false;
        contact(playerId);
        play(CAUGHT);
        return true;
    }

    void resetInput() {
        pinTarget = -1;
        pending = null;
        waitingForImpact = false;
        counterUntil = 0;
        holdingGuard = holdingAttack = run = false;
        lock = -1;
        if (!broken()) play(IDLE);
    }
}
