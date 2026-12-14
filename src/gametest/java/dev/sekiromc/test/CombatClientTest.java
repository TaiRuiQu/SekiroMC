package dev.sekiromc.test;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.client.CombatVisuals;
import dev.sekiromc.client.control.DuelControls;
import dev.sekiromc.combat.Action;
import dev.sekiromc.entity.Soldier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Exercises real mouse/key edges, the integrated server and the third-person renderer. */
public final class CombatClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        var input = context.getInput();
        try (var world = context.worldBuilder().setUseConsistentSettings(true).create()) {
            var connection = world.getConnection();
            var server = world.getServer();
            connection.waitForChunksRender();
            context.waitFor(mc -> mc.player != null && mc.player.onGround());
            input.lookAt(0, 12);
            CameraType originalView = context.computeOnClient(mc -> mc.options.getCameraType());
            int id = server.computeOnServer(ignored -> {
                var player = connection.getServerPlayer();
                var level = connection.getServerLevel();
                player.setGameMode(GameType.SURVIVAL);
                arena(level, player.blockPosition());
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(SekiroMC.BLADE));
                Soldier mob = new Soldier(SekiroMC.SOLDIER, level);
                mob.setNoAi(true);
                place(connection, mob);
                check(level.addFreshEntity(mob), "Failed to place the soldier");
                return mob.getId();
            });
            context.waitFor(mc -> mc.player.getMainHandItem().is(SekiroMC.BLADE)
                    && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK
                    && mc.level.getEntity(id) instanceof Soldier);
            connection.waitForChunksRender();
            input.pressKey(o -> o.keyPickItem);
            context.waitFor(mc -> DuelControls.targetId() == id, 10);
            context.waitTicks(8);

            // A guard edge in the same tick cancels wind-up. No queued vanilla hit may escape.
            float before = server.computeOnServer(ignored -> soldier(connection, id).getHealth());
            input.holdKey(o -> o.keyAttack);
            input.holdKey(o -> o.keyUse);
            input.releaseKey(o -> o.keyAttack);
            await(context, Action.GUARD);
            context.waitTicks(9);
            server.runOnServer(ignored -> check(soldier(connection, id).getHealth() == before,
                    "Cancelled attack still dealt damage"));
            context.takeScreenshot("guard");

            // Deliberately hold beyond the parry window for the diagonal.
            float initialHP = server.computeOnServer(ignored -> connection.getServerPlayer().getHealth());
            List<SoundInstance> sounds = new ArrayList<>();
            SoundEventListener listener = (sound, event, range) -> {
                if (sound.getIdentifier().getNamespace().equals("sekiromc")) sounds.add(sound);
            };
            context.runOnClient(mc -> mc.getSoundManager().addListener(listener));
            strike(server, connection, id, Action.DIAGONAL);
            server.waitFor(ignored -> soldier(connection, id).fighter.age() >= 8, 20);
            context.takeScreenshot("soldier");
            await(context, Action.BLOCK);
            check(context.computeOnClient(mc -> CombatVisuals.hud().posture()) > 0, "Block cost no posture");
            input.releaseKey(o -> o.keyUse);
            context.waitTicks(12);

            // Tick against the authoritative animation clock. Press and release between ticks.
            strike(server, connection, id, Action.SWEEP);
            server.waitFor(ignored -> soldier(connection, id).fighter.age() >= Action.SWEEP.impact() - 2, 20);
            input.pressKey(o -> o.keyUse);
            context.waitFor(mc -> CombatVisuals.hud() != null && CombatVisuals.hud().action().deflection(), 12);
            context.waitTick();
            check(context.computeOnClient(mc -> CombatVisuals.hud().targetPosture()) > 0, "No deflection pressure");
            server.runOnServer(ignored -> check(connection.getServerPlayer().getHealth() == initialHP,
                    "Guarded attacks caused health loss"));
            context.takeScreenshot("deflect");

            context.waitTicks(15);
            context.runOnClient(mc -> {
                mc.getSoundManager().removeListener(listener);
                var names = sounds.stream().map(SoundInstance::getIdentifier).toList();
                check(names.equals(List.of(SekiroMC.SWING.location(), SekiroMC.CLASH.location(),
                                SekiroMC.SWING.location(), SekiroMC.PARRY.location())),
                        "Missing or doubled combat sounds: " + names);
                check(Math.abs(sounds.get(3).getVolume() - 1f) < .001f
                                && Math.abs(sounds.get(1).getVolume() - .67f) < .001f,
                        "Unexpected perfect deflect or ordinary block volume");
                for (SoundInstance sound : sounds) {
                    check(sound.isRelative() && sound.getAttenuation() == SoundInstance.Attenuation.NONE
                                    && sound.getX() == 0 && sound.getY() == 0 && sound.getZ() == 0
                                    && sound.getSource() == SoundSource.PLAYERS,
                            "Duel sounds should be centered on the listener: " + sound);
                }
            });
            server.runOnServer(ignored -> place(connection, soldier(connection, id)));
            input.pressKey(o -> o.keyAttack);
            await(context, Action.SLASH_1);
            context.waitTicks(3);
            context.takeScreenshot("slash");
            server.waitFor(ignored -> soldier(connection, id).getHealth() < before, 12);

            context.waitTicks(14);
            server.runOnServer(ignored -> place(connection, soldier(connection, id)));
            input.holdKey(o -> o.keyUse);
            await(context, Action.GUARD);
            Vec3 guardPosition = server.computeOnServer(ignored -> soldier(connection, id).position());
            float guardHP = server.computeOnServer(ignored -> soldier(connection, id).getHealth());
            input.pressKey(o -> o.keyAttack);
            await(context, Action.GUARD_CUT);
            input.releaseKey(o -> o.keyUse);

            context.waitTicks(15);
            server.runOnServer(ignored -> {
                var mob = soldier(connection, id);
                check(mob.getHealth() < guardHP, "Guard cut missed");
                check(mob.position().distanceToSqr(guardPosition) < .0025, "Guard cut pushed the soldier");
            });
            server.runOnServer(ignored -> place(connection, soldier(connection, id)));
            input.holdKey(o -> o.keyAttack);
            await(context, Action.THRUST);
            input.releaseKey(o -> o.keyAttack);
            context.waitTicks(18);

            Vec3 origin = context.computeOnClient(mc -> mc.player.position());
            input.holdKey(o -> o.keyLeft);
            input.pressKey(o -> o.keyShift);
            input.releaseKey(o -> o.keyLeft);
            await(context, Action.DODGE);
            context.waitFor(mc -> mc.player.position().subtract(origin).horizontalDistance() > 0.35, 14);
            context.waitTicks(18);

            // No commands or attacks injected during this exchange. The real AI has to close,
            // face the player and deliver one of its two moves.
            server.runOnServer(ignored -> {
                connection.getServerLevel().getServer().setDifficulty(Difficulty.PEACEFUL, true);
                check(connection.getServerLevel().getDifficulty() == Difficulty.PEACEFUL, "Expected Peaceful");
                Soldier mob = soldier(connection, id);
                mob.setNoAi(false);
                mob.snapTo(connection.getServerPlayer().position().add(0, 0, 4.5), 180, 0);
            });
            float hp = server.computeOnServer(ignored -> connection.getServerPlayer().getHealth());
            server.waitFor(ignored -> connection.getServerPlayer().getHealth() < hp, 140);
            await(context, Action.HIT);
            check(context.computeOnClient(mc -> CombatVisuals.hud().posture()) > 0, "Peaceful hit cost no posture");

            // Reposition the two actors for deterministic deflections and a close finisher.
            server.runOnServer(ignored -> soldier(connection, id).setNoAi(true));
            context.waitTicks(20);
            for (int i = 0; i < 3 && !server.computeOnServer(ignored -> soldier(connection, id).fighter.broken()); i++) {
                strike(server, connection, id, Action.DIAGONAL);
                server.waitFor(ignored -> soldier(connection, id).fighter.age() >= Action.DIAGONAL.impact() - 2, 20);
                input.pressKey(o -> o.keyUse);
                await(context, Action.DEFLECT_LEFT);
                context.waitTicks(8);
            }
            context.waitFor(mc -> CombatVisuals.hud().targetStaggerTicks() > 0, 6);
            context.takeScreenshot("opening");
            input.pressKey(o -> o.keyAttack);
            await(context, Action.FINISHER);
            context.waitFor(mc -> CombatVisuals.pose(id, 0).action() == Action.CAUGHT, 4);
            context.waitTicks((Action.FINISHER.impact() + Action.KICK_TICK) / 2);
            context.takeScreenshot("finish-close-up");
            check(context.computeOnClient(mc -> mc.gameRenderer.mainCamera().position()
                    .distanceTo(mc.player.getEyePosition()) < 2.6), "Expected a close-up on open ground");
            server.runOnServer(ignored -> check(soldier(connection, id).isAlive(), "Soldier fell before the kick"));
            server.waitFor(ignored -> !soldier(connection, id).isAlive(), Action.KICK_TICK);
            context.waitTicks(24);
            verifyReply(context, server, connection);
            server.runOnServer(ignored -> connection.getServerPlayer().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
            context.waitFor(mc -> mc.player.getMainHandItem().isEmpty() && DuelControls.targetId() == -1
                    && mc.options.getCameraType() == originalView, 30);
        }
    }

    /** Two real attack presses draw a block and a perfect defense. Keep clicking through the reply. */
    private static void verifyReply(ClientGameTestContext context, TestServerContext server,
                                    TestServerConnection connection) {
        var input = context.getInput();
        input.lookAt(0, 12);
        int id = server.computeOnServer(ignored -> {
            var level = connection.getServerLevel();
            var player = connection.getServerPlayer();
            player.setHealth(player.getMaxHealth());
            Soldier mob = new Soldier(SekiroMC.SOLDIER, level);
            place(connection, mob);
            check(level.addFreshEntity(mob), "Failed to place a fresh guard");
            return mob.getId();
        });
        context.waitFor(mc -> mc.level.getEntity(id) instanceof Soldier, 8);
        context.waitTicks(7);
        input.pressKey(o -> o.keyAttack);
        context.waitFor(mc -> CombatVisuals.pose(id, 0).action() == Action.BLOCK, 10);
        context.waitTick();
        input.pressKey(o -> o.keyAttack);
        await(context, Action.SLASH_2);
        await(context, Action.HIT);
        check(context.computeOnClient(mc -> CombatVisuals.pose(id, 0).action().deflection()),
                "Expected the soldier to deflect the second strike");
        float hp = server.computeOnServer(ignored -> connection.getServerPlayer().getHealth());
        for (int tick = 0; tick < 10; tick++) {
            input.pressKey(o -> o.keyAttack); // Fabric advances one tick per press.
            check(!context.computeOnClient(mc -> CombatVisuals.hud().action().strikes()),
                    "An extra attack interrupted the soldier's reply after " + (tick + 1) + " ticks");
            if (tick == 3) {
                check(context.computeOnClient(mc -> CombatVisuals.pose(id, 0).action()) == Action.SWEEP,
                        "The soldier waited instead of counterattacking");
                context.takeScreenshot("reply");
            }
        }
        server.waitFor(ignored -> connection.getServerPlayer().getHealth() < hp, 8);
        server.runOnServer(ignored -> {
            var mob = soldier(connection, id);
            check(mob.getHealth() == mob.getMaxHealth(), "A hit slipped through the deflection");
            mob.setNoAi(true);
        });
        context.waitTicks(18);
        // Link the cuts without repositioning either fighter between hits. A motion packet
        // from the first hit would carry the idle player out of the second arc.
        Vec3 planted = server.computeOnServer(ignored -> {
            var player = connection.getServerPlayer();
            var mob = soldier(connection, id);
            mob.setDeltaMovement(Vec3.ZERO);
            mob.snapTo(player.position().add(0, 0, .70), 180, 0);
            mob.fighter.contact(player.getId());
            return player.position();
        });
        for (Action move : new Action[]{Action.DIAGONAL, Action.SWEEP}) {
            server.runOnServer(ignored -> {
                var player = connection.getServerPlayer();
                player.setHealth(player.getMaxHealth());
                soldier(connection, id).fighter.play(move);
            });
            if (move == Action.SWEEP) context.waitFor(mc -> CombatVisuals.hud().action() != Action.HIT, 8);
            await(context, Action.HIT);
            server.runOnServer(ignored -> check(connection.getServerPlayer().getHealth() < hp,
                    "No damage from " + move + " at 0.70 blocks on Peaceful"));
            if (move == Action.DIAGONAL)
                server.waitFor(ignored -> soldier(connection, id).fighter.age() >= move.impact() + 4, 10);
            else context.waitTicks(18);
            check(context.computeOnClient(mc -> mc.player.position().distanceToSqr(planted) < .0025),
                    "Client was knocked back by " + move);
            server.runOnServer(ignored -> check(connection.getServerPlayer().position().distanceToSqr(planted) < .0025,
                    "Server player was knocked back by " + move));
        }
        server.runOnServer(ignored -> {
            var player = connection.getServerPlayer();
            player.setGameMode(GameType.CREATIVE);
            player.setHealth(player.getMaxHealth());
        });
        strike(server, connection, id, Action.DIAGONAL);
        await(context, Action.HIT);
        server.runOnServer(ignored -> check(connection.getServerPlayer().getHealth() == hp,
                "Creative practice took damage"));
    }

    private static void strike(TestServerContext server, TestServerConnection connection, int id, Action move) {
        server.runOnServer(ignored -> {
            Soldier mob = soldier(connection, id);
            place(connection, mob);
            mob.fighter.contact(connection.getServerPlayer().getId());
            mob.fighter.play(move);
        });
    }

    private static Soldier soldier(TestServerConnection connection, int id) {
        return (Soldier) connection.getServerLevel().getEntity(id);
    }

    private static void place(TestServerConnection connection, Soldier mob) {
        mob.setDeltaMovement(Vec3.ZERO);
        mob.snapTo(connection.getServerPlayer().position().add(0, 0, 1.5), 180, 0);
        mob.setYHeadRot(180);
        mob.setYBodyRot(180);
    }

    private static void await(ClientGameTestContext context, Action action) {
        context.waitFor(mc -> CombatVisuals.hud() != null && CombatVisuals.hud().action() == action, 24);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    // Only the disposable test world gets this flat arena. A gridded floor exposes motion drift.
    private static void arena(ServerLevel level, BlockPos origin) {
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                var floor = Math.max(Math.abs(x), Math.abs(z)) == 8 ? Blocks.POLISHED_DEEPSLATE
                        : x % 4 == 0 || z % 4 == 0 ? Blocks.DARK_OAK_PLANKS : Blocks.SPRUCE_PLANKS;
                level.setBlockAndUpdate(origin.offset(x, -1, z), floor.defaultBlockState());
            }
            for (int y = 0; y <= 4; y++) {
                var wall = y == 4 || y == 0 ? Blocks.DARK_OAK_PLANKS
                        : x % 4 == 0 ? Blocks.STRIPPED_MANGROVE_LOG : Blocks.SMOOTH_QUARTZ;
                level.setBlockAndUpdate(origin.offset(x, y, 8), wall.defaultBlockState());
            }
            level.setBlockAndUpdate(origin.offset(x, 4, 7), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
            if (x % 4 == 0) {
                level.setBlockAndUpdate(origin.offset(x, 3, 7),
                        Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            }
        }
    }
}
