package dev.sekiromc.client.rig;

import dev.sekiromc.client.control.DuelCameraMotion;
import dev.sekiromc.combat.Action;
import dev.sekiromc.combat.DuelGeometry;

/** Replay the same motion with different numbers of frames between client ticks. */
final class CameraChecks {
    static void verify() {
        for (int fps : new int[]{30, 60, 144, 240}) {
            var shot = new DuelCameraMotion();
            shot.frame(0, 0, DuelGeometry.GAP, -.6, 0);
            for (int frame = 1; frame <= fps; frame++) {
                double t = frame * 20.0 / fps;
                double yaw = Math.sin(t) * 5;
                shot.frame(t, yaw, DuelGeometry.GAP + .35 * Math.sin(t), -.6, yaw);
                if (Math.abs(shot.yaw(yaw, 1)) > .001 || Math.abs(shot.range() - DuelGeometry.GAP) > .001
                        || Math.abs(shot.elevation() - 53) > .001)
                    throw new AssertionError("Camera moved inside the quiet area at " + fps + " Hz");
            }
            double prev = 0;
            for (int frame = 1; frame <= fps * 2; frame++) {
                double t = frame * 20.0 / fps;
                double target = t * 6;
                double player = Math.floor(t) * 6;
                shot.frame(20 + t, player, DuelGeometry.GAP, -.6, DuelCameraMotion.wrap(target));
                double yaw = shot.yaw(player, 1);
                if (yaw < prev - .001 || yaw - prev > 120.1 / fps || target - yaw > 15)
                    throw new AssertionError("Bad orbit at " + fps + " Hz, target " + target + " / camera " + yaw);
                prev = yaw;
            }
            shot.look(1000, -1000);
            if (Math.abs(shot.yaw(240, 1) - prev - 24) > .001 || shot.elevation() != 41)
                throw new AssertionError("Mouse trim escaped its bounds");
            if (shot.limit(5, 1.25f) != 1.25f) throw new AssertionError("Unsafe camera clearance");
            shot.frame(60.5, 240, -1, 0, 0);
            if (shot.limit(5, 5) > 1.5) throw new AssertionError("Abrupt wall release");
            for (int i = 1; i <= 40; i++) shot.frame(60.5 + i, 240, -1, 0, 0);
            if (Math.abs(shot.yaw(240, 1) - prev) > .1) throw new AssertionError("Mouse trim did not return");
        }
        if (DuelCameraMotion.closeUp(0) != 0 || DuelCameraMotion.closeUp(3) < .4
                || DuelCameraMotion.closeUp(Action.FINISHER.impact() - 2) != 1
                || DuelCameraMotion.closeUp(Action.DRIVE_TICK) != 1 || DuelCameraMotion.closeUp(Action.KICK_TICK) != 1
                || DuelCameraMotion.closeUp(Action.FINISHER.duration()) != 0)
            throw new AssertionError("Close-up timing no longer matches the paired animation");
        System.out.println("Verified soft lock, orbit, wall release and manual look at 30/60/144/240 FPS.");
    }
}
