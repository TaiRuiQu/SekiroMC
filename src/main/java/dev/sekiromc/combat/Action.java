package dev.sekiromc.combat;

public enum Action {
    IDLE(0), SLASH_1(10, 5), SLASH_2(10, 5), SLASH_3(12, 6), GUARD(4),
    DEFLECT(7), DEFLECT_LEFT(7), STAGGER(32), FINISHER(32, 8), BLOCK(6),
    DIAGONAL(22, 14), SWEEP(18, 10), DODGE(8), COUNTER(9, 4),
    GUARD_CUT(9, 4), THRUST(14, 8), CHARGE(4), DASH_CUT(11, 5), HIT(6), REEL(10), CAUGHT(42),
    BOSS_LEFT(18, 10), BOSS_RIGHT(17, 9), LEAP_CUT(38, 19), RED_THRUST(29, 15), RED_SWEEP(30, 16),
    BOW_POWER(54), BOW_ROLL(24), ROLL_CUT(18, 9), BOW_VOLLEY(39),
    FLURRY(82, 9, 17, 33, 40, 46, 50, 54, 58, 73),
    PIN(14), PINNED(19), STOMP(12), CRUSHED(16), HEAVY_BLOCK(16), LEAP_BLOCK(10);

    public static final double DRAW_GAP = 1.85;
    public static final int DRIVE_TICK = 13;
    public static final int KICK_TICK = 19;

    private final int duration;
    private final int[] impacts;

    Action(int duration, int... impacts) {
        this.duration = duration;
        this.impacts = impacts;
    }

    public int impact() { return strikes() ? impacts[0] : -1; }
    public int hitCount() { return impacts.length; }
    public int impactAt(int i) { return impacts[i]; }
    public int hitIndex(int age) {
        for (int i = 0; i < impacts.length; i++) if (impacts[i] == age) return i;
        return -1;
    }
    public int nextImpact(int age) {
        for (int tick : impacts) if (tick > age) return tick;
        return -1;
    }
    public boolean strikes() { return impacts.length != 0; }
    public boolean bossClip() { return ordinal() >= BOSS_LEFT.ordinal(); }
    public boolean perilous() { return this == RED_THRUST || this == RED_SWEEP; }
    public boolean bow() { return this == BOW_POWER || this == BOW_ROLL || this == BOW_VOLLEY; }
    public boolean releaseArrow(int age) {
        return switch (this) {
            case BOW_POWER -> age == 29;
            case BOW_ROLL -> age == 12;
            case BOW_VOLLEY -> age == 14 || age == 18 || age == 22 || age == 31;
            default -> false;
        };
    }
    public String traceKey(int i) { return this == FLURRY ? name() + "_" + i : name(); }
    public int swingCue() {
        // The rush of air peaks 60 ms after playback. Leave space for the contact cue.
        if (!strikes() || this == FINISHER) return -1;
        return this == GUARD_CUT ? 3 : impact() - 2;
    }
    public boolean deflection() { return this == DEFLECT || this == DEFLECT_LEFT; }
    public boolean bracing() { return this == HEAVY_BLOCK || this == LEAP_BLOCK; }

    public boolean allowsFinisher(int elapsed) {
        return switch (this) {
            case IDLE, GUARD, DEFLECT, DEFLECT_LEFT -> true;
            case BLOCK -> elapsed >= 4;
            case HIT, DODGE, HEAVY_BLOCK, LEAP_BLOCK -> elapsed >= duration - 1;
            case PIN, STOMP -> elapsed >= 6;
            case SLASH_1, SLASH_2, SLASH_3, COUNTER, GUARD_CUT, THRUST, DASH_CUT -> elapsed >= impact();
            default -> false;
        };
    }

    public int duration() {
        return duration;
    }
}
