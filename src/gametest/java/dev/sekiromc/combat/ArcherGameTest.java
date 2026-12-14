package dev.sekiromc.combat;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets.Command;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static dev.sekiromc.combat.Action.*;

/** A real ticking server world, with inputs from a connected in-memory player. */
public final class ArcherGameTest {
    private record Match(ServerPlayer player, Soldier archer) {
        void press(Input key) {
            Duels.input(player, new Command(key, key == Input.STEP ? 1 : 0, 0, archer.getId()));
        }

        void parry() {
            press(Input.GUARD);
            press(Input.RELEASE_GUARD);
        }

        void attack() {
            press(Input.ATTACK);
            press(Input.RELEASE_ATTACK);
        }
    }

    private Match arena(GameTestHelper h) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) h.setBlock(x, 0, z, Blocks.STONE);
        var player = h.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        player.snapTo(h.absoluteVec(new Vec3(3.5, 1, 1.5)), 0, 0);
        player.connection.resetPosition();
        player.getFoodData().setFoodLevel(10);
        player.setOnGround(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(SekiroMC.BLADE));
        var archer = h.spawn(SekiroMC.ARCHER, new Vec3(3.5, 1, 1.5 + DuelGeometry.GAP));
        archer.setYRot(180);
        h.assertTrue(archer.isBoss() && archer.getMaxHealth() == 80, "Wrong archer type or attributes");
        h.assertTrue(Math.abs(archer.getScale() - 1.12) < .001 && archer.getBbHeight() > 2,
                "Archer scale " + archer.getScale() + " / body height " + archer.getBbHeight());
        return new Match(player, archer);
    }

    @GameTest(maxTicks = 50)
    public void releaseOnNineThenHoldTheCombo(GameTestHelper h) {
        Match match = arena(h);
        match.archer.setNoAi(true);
        Fighter player = Duels.state(match.player);
        match.press(Input.ATTACK);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(player.age() == 9, "Shared wind-up did not last nine ticks"))
                .thenExecute(() -> {
                    h.assertTrue(player.action == CHARGE && match.archer.getHealth() == 80, "Premature contact");
                    match.press(Input.RELEASE_ATTACK);
                    h.assertTrue(player.action == SLASH_1, "Ninth-tick release should slash");
                })
                .thenWaitUntil(() -> h.assertTrue(match.archer.getHealth() < 80, "First cut missed"))
                .thenExecute(() -> match.press(Input.ATTACK))
                .thenWaitUntil(() -> h.assertTrue(player.action == SLASH_2, "Buffered hold failed to chain"))
                .thenIdle(14)
                .thenExecute(() -> {
                    match.press(Input.RELEASE_ATTACK);
                    h.assertTrue(Math.abs(match.archer.getHealth() - 75.2f) < .01 && player.action == IDLE,
                            "Holding cut two should cause exactly two normal hits");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 36)
    public void holdTenThrustsOnce(GameTestHelper h) {
        Match match = arena(h);
        match.archer.setNoAi(true);
        Fighter player = Duels.state(match.player);
        int start = player.time;
        match.press(Input.ATTACK);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(player.action == THRUST, "Thrust never committed"))
                .thenExecute(() -> {
                    h.assertTrue(player.time - start == 10 && match.archer.getHealth() == 80,
                            "Hold must commit on tick ten without an extra slash");
                    match.press(Input.RELEASE_ATTACK);
                })
                .thenWaitUntil(() -> h.assertTrue(match.archer.getHealth() < 80, "Thrust missed"))
                .thenExecute(() -> h.assertTrue(player.time - start == 13, "Extra thrust delay"))
                .thenIdle(9)
                .thenExecute(() -> h.assertTrue(Math.abs(match.archer.getHealth() - 76.4f) < .01,
                        "Thrust damage was not delivered exactly once"))
                .thenSucceed();
    }

    @GameTest(maxTicks = 36)
    public void crowdedArcherFindsRoomWithoutMovingPlayer(GameTestHelper h) {
        Match match = arena(h);
        Vec3 start = match.player.position();
        match.archer.snapTo(start.add(0, 0, .86), 180, 0);
        h.runAtTickTime(18, () -> {
            double gap = match.archer.distanceTo(match.player);
            h.assertTrue(gap >= 1.99 && gap <= 2.33, "Failed to open space: " + gap);
            h.assertTrue(match.player.position().distanceToSqr(start) < .0025, "Spacing pushed the player");
            h.succeed();
        });
    }

    @GameTest(maxTicks = 88)
    public void sentinelStopsOutsidePlayerAndStillHits(GameTestHelper h) {
        Match match = arena(h);
        match.archer.discard();
        var sentinel = h.spawn(SekiroMC.SOLDIER, new Vec3(3.5, 1, 6));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(match.player.getHealth() < match.player.getMaxHealth(),
                        "Sentinel stopped beyond reach"))
                .thenExecute(() -> {
                    double gap = sentinel.distanceTo(match.player);
                    h.assertTrue(gap > 1.97 && gap < 2.4, "Sentinel crowded the player: " + gap);
                    h.assertTrue(sentinel.getScale() == 1, "Sentinel inherited boss size");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 36)
    public void bothFightersCanConnectAtSwordDistance(GameTestHelper h) {
        Match match = arena(h);
        match.archer.snapTo(match.player.position().add(0, 0, 2.36), 180, 0);
        h.runAtTickTime(2, () -> {
            for (Action move : Action.values()) {
                if (!move.strikes() || move == FINISHER) continue;
                for (int i = 0; i < move.hitCount(); i++) {
                    boolean hit = move.bossClip() ? Arc.touches(match.archer, match.player, move, i)
                            : Arc.touches(match.player, match.archer, move, i);
                    h.assertTrue(hit, "Trace falls short at 2.36 blocks: " + move.traceKey(i));
                }
            }
            match.archer.snapTo(match.player.position().add(0, 0, 2.77), 180, 0);
            h.assertTrue(!Arc.touches(match.player, match.archer, SLASH_1), "Player can hit beyond blade");
            h.assertTrue(Arc.touches(match.archer, match.player, BOSS_RIGHT), "Boss scale missing from trace");
            match.archer.snapTo(match.player.position().add(0, 0, 3.25), 180, 0);
            h.assertTrue(!Arc.touches(match.archer, match.player, BOSS_RIGHT), "Archer can hit beyond blade");
            h.succeed();
        });
    }

    @GameTest(maxTicks = 80)
    public void drawBladeThenTrade(GameTestHelper h) {
        Match match = arena(h);
        Fighter boss = match.archer.fighter;
        match.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        h.startSequence()
                .thenIdle(24)
                .thenExecute(() -> {
                    h.assertTrue(boss.action == IDLE && boss.opponent == -1, "Unarmed player drew aggression");
                    match.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(SekiroMC.BLADE));
                    match.attack();
                })
                .thenWaitUntil(() -> h.assertTrue(boss.action == BLOCK, "First strike was not guarded"))
                .thenIdle(4)
                .thenExecute(match::attack)
                .thenWaitUntil(() -> h.assertTrue(boss.action.deflection(), "Second strike was not deflected"))
                .thenWaitUntil(() -> h.assertTrue(boss.action == BOSS_RIGHT, "No priority counter"))
                .thenExecute(() -> h.assertTrue(match.archer.getHealth() == match.archer.getMaxHealth(),
                        "A defended attack damaged the archer"))
                .thenSucceed();
    }

    @GameTest(maxTicks = 48)
    public void powerShot(GameTestHelper h) {
        Match match = arena(h);
        var hits = damageTicks(h, match.player);
        match.archer.fighter.play(BOW_POWER);
        h.runAtTickTime(26, () -> {
            h.assertTrue(hits.isEmpty(), "Arrow fired before the draw finished");
            h.assertTrue(match.archer.distanceTo(match.player) > 2.4, "Draw did not retreat");
        });
        h.runAtTickTime(38, () -> {
            h.assertTrue(hits.size() == 1, "Expected one powered arrow, saw hits on " + hits);
            h.succeed();
        });
    }

    @GameTest(maxTicks = 58)
    public void guardChargedShot(GameTestHelper h) {
        checkRecoil(h, BOW_POWER, HEAVY_BLOCK);
    }

    @GameTest(maxTicks = 45)
    public void guardLeap(GameTestHelper h) {
        checkRecoil(h, LEAP_CUT, LEAP_BLOCK);
    }

    private void checkRecoil(GameTestHelper h, Action move, Action reaction) {
        Match match = arena(h);
        match.archer.fighter.play(move);
        match.press(Input.GUARD);
        Fighter player = Duels.state(match.player);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(player.action == reaction, "No recoil after " + move))
                .thenExecute(() -> {
                    h.assertTrue(match.player.getHealth() == match.player.getMaxHealth(), "Guard leaked damage");
                    h.assertTrue(match.player.getDeltaMovement().z < -.5, "Missing backward impulse");
                    h.assertTrue(player.posture == 45, "Heavy block posture mismatch");
                    h.assertTrue(match.archer.fighter.action == move, "Archer skipped recovery");
                })
                .thenIdle(reaction.duration() - 2)
                .thenExecute(() -> h.assertTrue(player.action == reaction, "Recoil ended early"))
                .thenWaitUntil(() -> h.assertTrue(player.action == GUARD, "Held guard was not restored"))
                .thenSucceed();
    }

    private static List<Integer> damageTicks(GameTestHelper h, ServerPlayer player) {
        var hits = new ArrayList<Integer>();
        float[] last = {player.getHealth()};
        h.onEachTick(() -> {
            if (player.getHealth() < last[0]) hits.add((int) h.getTick());
            last[0] = player.getHealth();
        });
        return hits;
    }

    @GameTest(maxTicks = 90)
    public void nineContacts(GameTestHelper h) {
        Match match = arena(h);
        match.player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        match.player.setHealth(80);
        var hits = damageTicks(h, match.player);
        var start = match.player.position();
        match.archer.fighter.play(FLURRY);
        h.runAtTickTime(78, () -> {
            h.assertTrue(hits.size() == 9, "Expected nine individual health drops, got " + hits);
            for (int i = 1; i < hits.size(); i++)
                h.assertTrue(hits.get(i) - hits.get(0) == FLURRY.impactAt(i) - FLURRY.impactAt(0),
                        "Contact spacing did not follow the animation: " + hits);
            h.assertTrue(match.player.position().distanceToSqr(start) < .0025, "Flurry displaced the player");
            h.succeed();
        });
    }

    @GameTest(maxTicks = 48)
    public void rollFromBowRange(GameTestHelper h) {
        Match match = arena(h);
        var hits = damageTicks(h, match.player);
        match.archer.snapTo(match.player.position().add(0, 0, 5.5), 180, 0);
        match.archer.fighter.play(BOW_ROLL);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(match.archer.fighter.action == ROLL_CUT, "Roll never linked"))
                .thenExecute(() -> {
                    h.assertTrue(hits.size() == 1, "Arrow missed before the roll: " + hits);
                    h.assertTrue(Math.abs(match.archer.distanceTo(match.player) - DuelGeometry.GAP) < .07,
                            "Roll should stop at sword distance");
                })
                .thenWaitUntil(() -> h.assertTrue(hits.size() == 2, "Follow-up cut missed: " + hits))
                .thenSucceed();
    }

    @GameTest(maxTicks = 48)
    public void retreatStopsAtLedge(GameTestHelper h) {
        Match match = arena(h);
        for (int x = 0; x < 8; x++) for (int z = 4; z < 8; z++) h.setBlock(x, 0, z, Blocks.AIR);
        match.archer.fighter.play(BOW_VOLLEY);
        h.runAtTickTime(38, () -> {
            double gap = match.archer.distanceTo(match.player);
            h.assertTrue(match.archer.onGround() && gap > 1.8 && gap < 2.5,
                    "Airborne retreat did not stop at the last solid block: " + gap);
            h.succeed();
        });
    }

    @GameTest(maxTicks = 110)
    public void parryIntoLeap(GameTestHelper h) {
        Match match = arena(h);
        Fighter boss = match.archer.fighter;
        double floor = match.player.getY();
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue((boss.action == BOSS_LEFT || boss.action == BOSS_RIGHT)
                        && boss.age() == boss.action.impact() - 2, "Expected a timed opener"))
                .thenExecute(match::parry)
                .thenWaitUntil(() -> h.assertTrue(boss.action == REEL, "Opening parry missed"))
                .thenWaitUntil(() -> h.assertTrue(boss.action == LEAP_CUT && boss.age() == 11, "No jump"))
                .thenExecute(() -> h.assertTrue(match.archer.getY() > floor + 1, "Jump stayed on the ground"))
                .thenWaitUntil(() -> h.assertTrue(boss.age() == LEAP_CUT.impact() - 2, "Jump interrupted"))
                .thenExecute(match::parry)
                .thenWaitUntil(() -> h.assertTrue(boss.action.perilous(), "No peril after landing"))
                .thenExecute(() -> {
                    h.assertTrue(match.archer.onGround(), "Archer did not land");
                    h.assertTrue(match.archer.distanceTo(match.player) > 1.98, "Leap landed on the player");
                    h.assertTrue(boss.posture >= 90, "Two parries should strain the archer");
                    h.assertTrue(match.player.getHealth() == match.player.getMaxHealth(), "Parry lost health");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 35)
    public void pinThrust(GameTestHelper h) {
        Match match = arena(h);
        Fighter boss = match.archer.fighter;
        boss.play(RED_THRUST);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(boss.age() == 10, "No thrust wind-up"))
                .thenExecute(() -> match.press(Input.STEP))
                .thenWaitUntil(() -> h.assertTrue(boss.action == PINNED, "Step did not pin the incoming blade"))
                .thenExecute(() -> {
                    h.assertTrue(Duels.state(match.player).action == PIN, "Missing paired pin action");
                    h.assertTrue(boss.posture == BossCombat.PIN_PRESSURE, "Incorrect pin pressure");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 35)
    public void stompSweep(GameTestHelper h) {
        Match match = arena(h);
        Fighter boss = match.archer.fighter;
        boss.play(RED_SWEEP);
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(boss.age() == 10, "No sweep wind-up"))
                .thenExecute(() -> {
                    // A mock connection supplies no client jump movement.
                    match.player.setPos(match.player.position().add(0, .75, 0));
                    match.player.setOnGround(false);
                    match.press(Input.AIR_STEP);
                    h.assertTrue(boss.action == CRUSHED && Duels.state(match.player).action == STOMP,
                            "Air step did not counter the low sweep");
                    h.assertTrue(boss.posture == BossCombat.STOMP_PRESSURE, "Incorrect stomp pressure");
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 48)
    public void aerialVolley(GameTestHelper h) {
        Match match = arena(h);
        var archer = match.archer;
        var shots = new HashSet<Integer>();
        var hits = damageTicks(h, match.player);
        archer.fighter.play(BOW_VOLLEY);
        h.onEachTick(() -> {
            for (var arrow : h.getLevel().getEntitiesOfClass(Arrow.class, h.getBounds())) {
                if (arrow.getOwner() == archer && shots.add(arrow.getId()))
                    h.assertTrue(archer.getY() > match.player.getY() + .35, "Volley fired from ground");
            }
        });
        h.runAtTickTime(38, () -> {
            h.assertTrue(shots.size() == 4, "Expected four distinct arrows, saw " + shots.size());
            h.assertTrue(archer.onGround() && archer.distanceTo(match.player) > 3, "No backward landing");
            h.assertTrue(hits.size() == 4 && Duels.state(match.player).posture > 0, "Volley hit ticks: " + hits);
            h.succeed();
        });
    }
}
