package dev.sekiromc.client.control;

import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.DuelGeometry;

/** Camera-only state. Time is measured in fractional client ticks, independent of display FPS. */
public final class DuelCameraMotion {
    private double last = Double.NaN, dt;
    private double heading, range, height, lookX, lookY, hold;
    private double clearance = Double.POSITIVE_INFINITY;

    public void reset() {
        last = Double.NaN;
        lookX = lookY = hold = 0;
        clearance = Double.POSITIVE_INFINITY;
    }

    public void look(double dx, double dy) {
        if (dx == 0 && dy == 0) return;
        lookX = Math.clamp(lookX + dx * .15, -24, 24);
        lookY = Math.clamp(lookY + dy * .15, -12, 12);
        hold = 7;
    }

    public void frame(double now, double playerYaw, double distance, double vertical, double targetYaw) {
        boolean first = !Double.isFinite(last) || now < last || now - last > 12;
        dt = first ? 0 : now - last;
        last = now;
        if (first) {
            heading = playerYaw;
            range = DuelGeometry.GAP;
            height = -.6;
            clearance = Double.POSITIVE_INFINITY;
        }
        double decay = Math.exp(-Math.max(0, dt - hold) / 5);
        hold = Math.max(0, hold - dt);
        lookX *= decay;
        lookY *= decay;
        if (distance < 0) return; // Hold the last composition through release and unlock.

        // A little room around the center lets the opponent sidestep without moving the horizon.
        if (distance > .28) {
            double error = wrap(targetYaw - heading);
            double margin = Math.toDegrees(Math.atan2(.22, Math.max(.8, distance)));
            double beyond = error - Math.clamp(error, -margin, margin);
            double follow = 1 - Math.exp(-dt / 1.1);
            heading += Math.clamp(beyond * follow, -24 * dt, 24 * dt);
        }
        // Keep the boom still throughout a typical block and recoil. Use the same
        // filtered distance for the camera height, zoom and aim point.
        double anchor = mix(distance, DuelGeometry.GAP, smooth(.8, 1.55, distance) * (1 - smooth(2.48, 3.5, distance)));
        range = mix(range, anchor, first ? 1 : 1 - Math.exp(-dt / 3.2));
        height = mix(height, vertical, first ? 1 : 1 - Math.exp(-dt / 3.5));
    }

    public double range() { return range; }
    public double height() { return height; }

    public double yaw(double vanilla, double blend) {
        return vanilla + wrap(heading + lookX - vanilla) * blend;
    }

    public double elevation() {
        double lift = 53 + 14 * (1 - smooth(.55, 1.45, range))
                - 30 * smooth(2.15, 4.8, range) - 5 * smooth(4.8, 10, range);
        double slope = Math.toDegrees(Math.atan2(-height - .6, Math.max(2, range)));
        return Math.clamp(lift + slope * .65 + lookY, 4, 74);
    }

    /** Yield to a wall immediately. Only ease back out, never interpolate through a wall. */
    public float limit(float desired, float safe) {
        if (safe < desired - .001 || clearance < desired) {
            clearance = Math.min(safe, clearance + dt * .48);
            if (clearance < desired - .001) return (float) clearance;
        }
        clearance = Double.POSITIVE_INFINITY;
        return safe;
    }

    public static double closeUp(double age) {
        // Arrive during the draw, before contact. Hold the same view through the second push.
        return smooth(0, Action.FINISHER.impact() - 2, age)
                * (1 - smooth(Action.KICK_TICK, Action.FINISHER.duration(), age));
    }

    public static double wrap(double degrees) {
        return degrees - 360 * Math.floor((degrees + 180) / 360);
    }

    private static double smooth(double start, double end, double x) {
        double t = Math.clamp((x - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static double mix(double from, double to, double t) {
        return from + (to - from) * t;
    }
}
