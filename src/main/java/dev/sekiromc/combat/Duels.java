package dev.sekiromc.combat;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets.Command;
import dev.sekiromc.network.Packets.State;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;

import static dev.sekiromc.combat.Action.*;

public final class Duels {
    private static final Map<ServerPlayer, Fighter> PLAYERS = new IdentityHashMap<>();
    private static final Identifier SPEED = SekiroMC.id("duel_speed");
    private static final ResourceKey<DamageType> DUEL_HIT =
            ResourceKey.create(Registries.DAMAGE_TYPE, SekiroMC.id("duel_hit"));

    private Duels() {}

    /** Keep vanilla damage attribution and scaling. Only a hit resolved by the duel skips
     * the default impulse and the velocity packet that would overwrite the player's movement. */
    private static final class DuelStrike extends DamageSource {
        DuelStrike(ResourceKey<DamageType> type, LivingEntity attacker) {
            super(attacker.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(type), attacker);
        }

        @Override public boolean is(TagKey<DamageType> tag) {
            return tag.equals(DamageTypeTags.NO_KNOCKBACK) || tag.equals(DamageTypeTags.NO_IMPACT) || super.is(tag);
        }
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!server.tickRateManager().runsNormally()) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) tickPlayer(player);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof ServerPlayer player) clear(player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> PLAYERS.clear());
        EntityTrackingEvents.START_TRACKING.register((entity, observer) -> {
            if (entity instanceof Soldier mob) send(observer, snapshot(mob, mob.fighter));
            if (entity instanceof ServerPlayer player && PLAYERS.containsKey(player))
                send(observer, snapshot(player, state(player)));
        });
        AttackEntityCallback.EVENT.register((player, level, hand, target, hit) ->
                player.getMainHandItem().is(SekiroMC.BLADE) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    private static void clear(ServerPlayer player) {
        if (PLAYERS.remove(player) != null) {
            var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(SPEED);
        }
    }

    public static boolean ready(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !p.isSleeping() && !p.isPassenger() && !p.isFallFlying()
                && !p.isSwimming() && p.getMainHandItem().is(SekiroMC.BLADE);
    }

    static Fighter state(ServerPlayer player) {
        return PLAYERS.computeIfAbsent(player, ignored -> new Fighter());
    }

    public static void input(ServerPlayer p, Command command) {
        if (!ready(p)) return;
        Fighter f = state(p);
        if (command.key() == Input.LOCK) {
            f.lock = p.level().getEntity(command.lock()) instanceof Soldier mob && mob.isAlive()
                    && p.distanceToSqr(mob) <= 18 * 18 && p.hasLineOfSight(mob) ? mob.getId() : -1;
        }
        if (command.key() == Input.STEP && !p.onGround()) return;
        if (command.key() == Input.AIR_STEP || command.key() == Input.STEP) {
            boolean used = BossCombat.react(p, f, command);
            if (used || command.key() == Input.AIR_STEP) return;
        }
        if (command.key() == Input.RUN && !p.onGround()) return;
        boolean incoming = command.key() == Input.ATTACK && f.guarding() && f.parryTicks() > 0
                && !p.level().getEntitiesOfClass(Soldier.class, p.getBoundingBox().inflate(3), mob -> {
                    Fighter foe = mob.fighter;
                    int remaining = foe.action.nextImpact(foe.age()) - foe.age();
                    return mob.isAlive() && foe.opponent == p.getId() && remaining > 0 && remaining <= f.parryTicks()
                            && facing(p, mob) && mob.hasLineOfSight(p);
                }).isEmpty();
        boolean finish = command.key() == Input.ATTACK && opening(p, f);
        f.key(command.key(), (int) command.forward(), (int) command.strafe(), finish, incoming);
        move(p, f);
        sync(p, f);
    }

    private static boolean opening(ServerPlayer p, Fighter f) {
        var target = p.level().getEntity(f.lock != -1 ? f.lock : f.opponent);
        return target instanceof Soldier mob && mob.fighter.broken() && canReachOpening(p, mob);
    }

    public static boolean canReachOpening(LivingEntity actor, LivingEntity mob) {
        return mob.isAlive() && actor.distanceToSqr(mob) <= DuelGeometry.FOLLOW * DuelGeometry.FOLLOW && facing(actor, mob)
                && actor.hasLineOfSight(mob);
    }

    static boolean facing(LivingEntity actor, LivingEntity target) {
        var direction = target.position().subtract(actor.position()).horizontal().normalize();
        return Vec3.directionFromRotation(0, actor.getYRot()).dot(direction) > .2;
    }

    private static void tickPlayer(ServerPlayer p) {
        if (!ready(p)) {
            Fighter old = PLAYERS.get(p);
            if (old != null) {
                if (p.isAlive() && (old.broken() || old.posture > 0 || old.repelled())) {
                    old.resetInput();
                    old.tick(p.getHealth() / p.getMaxHealth());
                    speed(p, old, 0);
                } else clear(p);
            }
            return;
        }
        Fighter f = state(p);
        if (f.lock != -1 && (!(p.level().getEntity(f.lock) instanceof Soldier mob)
                || !mob.isAlive() || p.distanceToSqr(mob) > 18 * 18)) f.lock = -1;
        if (f.time - f.lastContact > 80) f.opponent = -1;
        f.tick(p.getHealth() / p.getMaxHealth());
        move(p, f);
        if (f.action == FINISHER) finish(p, f);
        else if (f.action.strikes()) {
            if (f.age() == f.action.swingCue())
                Effects.play(p, SekiroMC.SWING, .54f, f.action == SLASH_3 ? .78f : 1.04f);
            if (f.age() == f.action.impact()) swing(p, f);
        }
        if (f.action == STOMP && f.age() == 2) BossCombat.bounce(p, f);
        double modifier = f.action == FINISHER || f.action == PIN || f.action == STOMP ? -1
                : f.broken() || f.action.bracing() ? -.92 : f.guarding() ? -.48 : f.sprinting() ? .47
                : f.action.strikes() || f.action == CHARGE ? -.35 : 0;
        speed(p, f, modifier);
        sync(p, f);
    }

    private static void speed(ServerPlayer p, Fighter f, double amount) {
        if (f.speedFactor == amount) return;
        var attribute = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute != null) {
            if (amount == 0) attribute.removeModifier(SPEED);
            else attribute.addOrUpdateTransientModifier(new AttributeModifier(SPEED, amount,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        f.speedFactor = amount;
    }

    private static void move(ServerPlayer p, Fighter f) {
        if (f.movedSerial == f.serial) return;
        f.movedSerial = f.serial;
        Vec3 front = Vec3.directionFromRotation(0, p.getYRot());
        if (f.action == FINISHER) {
            if (!(p.level().getEntity(f.finisherTarget) instanceof Soldier mob)
                    || !canReachOpening(p, mob) || !mob.fighter.capture(p.getId())) {
                f.play(IDLE);
                return;
            }
            mob.getNavigation().stop();
            mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
            f.contact(mob.getId());
            Vec3 to = mob.position().subtract(p.position()).horizontal();
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
            mob.setYRot(yaw + 180);
            mob.setYHeadRot(yaw + 180);
            mob.setYBodyRot(yaw + 180);
            if (f.lock < 0) p.forceSetRotation(yaw, false, p.getXRot(), false);
            // Leave room for the draw before closing the last fraction of a block.
            finisherStep(p, to, DRAW_GAP);
            Effects.play(p, SekiroMC.FINISH, .92f, 1f);
            sync(mob, mob.fighter);
        } else if (f.action == DODGE) {
            Vec3 left = new Vec3(front.z, 0, -front.x);
            Vec3 v = front.scale(f.stepForward).add(left.scale(f.stepLeft)).normalize().scale(.76);
            p.setDeltaMovement(v.x, p.getDeltaMovement().y, v.z);
            p.syncVelocity = true;
            Effects.play(p, SoundEvents.PLAYER_ATTACK_SWEEP, .32f, 1.55f);
        } else if (f.action == THRUST || f.action == DASH_CUT) {
            // A rush may close a gap, never add an extra step on top of a nearby opponent.
            double travel = .32;
            for (Soldier target : p.level().getEntitiesOfClass(Soldier.class, p.getBoundingBox().inflate(3),
                    s -> s.isAlive() && facing(p, s) && p.hasLineOfSight(s))) {
                double gap = target.position().subtract(p.position()).horizontalDistance();
                travel = Math.min(travel, Math.max(0, gap - DuelGeometry.GAP) * .45);
            }
            if (travel > 0) {
                p.push(front.scale(travel));
                p.syncVelocity = true;
            }
        }
    }

    private static void finisherStep(ServerPlayer p, Vec3 to, double gap) {
        Vec3 step = to.normalize().scale(Math.clamp(to.length() - gap, -.62, 1.1));
        if (p.onGround() && supported(p, step)) {
            p.setDeltaMovement(step.x * .46, p.getDeltaMovement().y, step.z * .46);
            p.syncVelocity = true;
        }
    }

    private static boolean supported(ServerPlayer p, Vec3 step) {
        if (!p.level().noBlockCollision(p, p.getBoundingBox().expandTowards(step))) return false;
        for (double part : new double[]{.5, 1}) {
            var foot = p.getBoundingBox().deflate(.2, 0, .2).move(step.scale(part)).move(0, -.18, 0);
            if (p.level().noBlockCollision(p, foot)) return false;
        }
        return true;
    }

    private static void finish(ServerPlayer p, Fighter f) {
        if (f.age() > KICK_TICK) return;
        if (!(p.level().getEntity(f.finisherTarget) instanceof Soldier mob) || !mob.isAlive()
                || mob.fighter.action != CAUGHT || mob.fighter.opponent != p.getId()
                || p.distanceToSqr(mob) > 2.5 * 2.5 || !p.hasLineOfSight(mob)) {
            f.play(IDLE);
            return;
        }
        if (f.age() == FINISHER.impact() - 2)
            finisherStep(p, mob.position().subtract(p.position()).horizontal(), 1);
        if (f.age() == FINISHER.impact() || f.age() == DRIVE_TICK)
            Effects.finisherContact(p, mob, f.age() == DRIVE_TICK);
        // The partner must stay upright through the hold. Resolve health exactly once at release.
        if (f.age() == KICK_TICK) {
            mob.damageCooldownTime = 0;
            if (mob.hurtServer(p.level(), new DuelStrike(DamageTypes.PLAYER_ATTACK, p), mob.getMaxHealth() * 2)) {
                Vec3 away = mob.position().subtract(p.position()).horizontal().normalize();
                mob.setDeltaMovement(away.scale(.48).add(0, .16, 0));
                mob.syncVelocity = true;
            }
            if (mob.isAlive()) mob.fighter.play(STAGGER);
        }
    }

    private static void swing(ServerPlayer p, Fighter f) {
        var list = p.level().getEntitiesOfClass(Soldier.class, p.getBoundingBox().inflate(3),
                s -> s.isAlive() && s.fighter.action != CAUGHT && p.hasLineOfSight(s) && connects(p, f, s));
        Soldier mob = list.stream().min(Comparator.comparingDouble(s -> s.getId() == f.lock ? -1 : p.distanceToSqr(s))).orElse(null);
        if (mob == null) return;
        Fighter foe = mob.fighter;
        f.contact(mob.getId());
        foe.contact(p.getId());
        if (foe.action == GUARD && facing(mob, p)) {
            boolean perfect = ++foe.resistance >= 2;
            foe.play(perfect ? DEFLECT : BLOCK);
            foe.strain(mob.isBoss() ? (perfect ? 8 : 30) : (perfect ? 8 : 19), perfect);
            Effects.clash(p, mob, perfect);
            if (perfect) {
                foe.resistance = 0;
                f.onRepelled();
            } else foe.nextMove = foe.time + 12;
            if (foe.broken()) Effects.breaks(mob);
        } else {
            // Resolve this move once. Vanilla's hurt cooldown must not swallow the next distinct hit.
            float damage = switch (f.action) {
                case COUNTER, THRUST, SLASH_3 -> 6;
                case GUARD_CUT -> 3;
                default -> 4;
            };
            mob.damageCooldownTime = 0;
            if (mob.hurtServer(p.level(), new DuelStrike(DamageTypes.PLAYER_ATTACK, p),
                    mob.isBoss() ? damage * .60f : damage)) {
                Effects.play(mob, SoundEvents.PLAYER_ATTACK_STRONG, .76f, .93f);
                if (mob.isAlive() && !foe.broken()) {
                    int pressure = mob.isBoss() ? (f.action == THRUST ? 20 : 30) : damage >= 6 ? 27 : 21;
                    foe.onSoldierHit(f.action, pressure);
                    if (foe.broken()) Effects.breaks(mob);
                }
            }
        }
        sync(mob, foe);
    }

    private static boolean connects(ServerPlayer p, Fighter f, Soldier mob) {
        // A confirmed follow-up can reach the edge of the previous contact even
        // though the returning cut samples a slightly different arc.
        if ((f.action == COUNTER || f.action == SLASH_2) && f.opponent == mob.getId()
                && mob.fighter.opponent == p.getId() && mob.fighter.vulnerable()
                && p.distanceToSqr(mob) <= DuelGeometry.FOLLOW * DuelGeometry.FOLLOW && facing(p, mob)) return true;
        return Arc.touches(p, mob, f.action);
    }

    public static void tickSoldier(Soldier mob, ServerLevel level) {
        Fighter f = mob.fighter;
        f.ai = true;
        boolean finishingFlurry = f.action == FLURRY && f.age() + 1 == FLURRY.duration();
        f.tick(mob.getHealth() / mob.getMaxHealth());
        if (f.action == CAUGHT) {
            Fighter player = level.getEntity(f.opponent) instanceof ServerPlayer p && ready(p) ? PLAYERS.get(p) : null;
            if (player == null || player.action != FINISHER || player.finisherTarget != mob.getId()) f.play(STAGGER);
            mob.getNavigation().stop();
            sync(mob, f);
            return;
        }
        if (mob.isBoss()) {
            if (finishingFlurry && f.broken()) Effects.breaks(mob);
            mob.brain.decide(mob, level);
            DuelGeometry.makeRoom(mob, level);
            if (f.action == FLURRY && f.age() == 0) f.resistance = 0;
            BossCombat.tick(mob, level);
            sync(mob, f);
            return;
        }
        SoldierBrain.decide(mob, level);
        DuelGeometry.makeRoom(mob, level);
        if (f.action == REEL && mob.onGround() && level.getEntity(f.opponent) instanceof ServerPlayer p && ready(p)) {
            Vec3 away = mob.position().subtract(p.position()).horizontal();
            double step = f.retreatStep(away.length());
            if (step > 0) {
                Vec3 delta = away.normalize().scale(step);
                // Two planted steps, never force a teleport through a wall or over a ledge.
                if (DuelGeometry.supported(mob, level, mob.getBoundingBox(), delta, 0))
                    mob.move(MoverType.SELF, delta);
            }
        }
        if (f.age() == f.action.swingCue())
            Effects.play(mob, SekiroMC.SWING, .6f, f.action == SWEEP ? 1.1f : .84f);
        if (f.action.strikes() && f.age() == f.action.impact()) {
            if (level.getEntity(f.opponent) instanceof ServerPlayer p && ready(p)
                    && mob.hasLineOfSight(p) && Arc.touches(mob, p, f.action)) receive(p, mob);
        }
        sync(mob, f);
    }

    private static void receive(ServerPlayer p, Soldier attacker) {
        receive(p, attacker, attacker.fighter.action, 0);
    }

    static void receive(ServerPlayer p, Soldier attacker, Action move, int hit) {
        Fighter f = state(p);
        Fighter foe = attacker.fighter;
        f.contact(attacker.getId());
        boolean left = move == DIAGONAL || move == BOSS_LEFT || move == FLURRY && hit % 2 == 0;
        switch (f.defend(facing(p, attacker), left, move)) {
            case EVADE -> { return; }
            case DEFLECT -> {
                Effects.clash(attacker, p, true, move.bow());
                if (attacker.isBoss()) BossCombat.parried(attacker, move, hit);
                else foe.onGuarded(true);
                if (foe.broken()) Effects.breakParticles(attacker);
            }
            case BLOCK -> {
                Effects.clash(attacker, p, false, move.bow());
                if (f.broken()) Effects.breaks(p);
                if (attacker.isBoss()) BossCombat.blocked(p, attacker, move);
                else if (!f.broken()) foe.onGuarded(false);
            }
            case HIT -> {
                float damage = attacker.isBoss() ? BossCombat.damage(move, hit) : f.broken() ? 6 : 4;
                // Each strike of a volley or combo has an independent contact frame.
                if (attacker.isBoss()) p.damageCooldownTime = 0;
                // Vanilla zeros mob damage on Peaceful. Only the voluntary blade duel opts in.
                var type = p.level().getDifficulty() == Difficulty.PEACEFUL ? DUEL_HIT : DamageTypes.MOB_ATTACK;
                if (p.hurtServer(p.level(), new DuelStrike(type, attacker), damage) || p.isCreative()) {
                    if (!f.broken()) {
                        f.play(HIT);
                        f.strain(move == FLURRY || move == BOW_VOLLEY ? 12 : 23, false);
                        if (f.broken()) Effects.breaks(p);
                    }
                }
            }
        }
        sync(p, f);
    }

    private static State snapshot(LivingEntity entity, Fighter f) {
        return new State(entity.getId(), f.lock >= 0 ? f.lock : f.opponent, f.action,
                Math.min(255, f.age()), f.posturePercent(), f.guarding(), f.serial, f.parryTicks(), f.buffered(),
                f.counterTicks(), f.comboThreat());
    }

    static void sync(LivingEntity entity, Fighter f) {
        int opponent = f.lock >= 0 ? f.lock : f.opponent;
        if (f.serial == f.lastSerial && f.lastOpponent == opponent && f.lastGuard == f.guarding()
                && f.lastCombo == f.comboThreat()
                && f.lastBuffer == f.buffered() && (f.posture == f.lastPosture ||
                (f.posture < f.lastPosture && f.posture > 0 && f.time % 3 != 0))
                && (f.time % 40 != 0 || f.lastSync == f.time)) return;
        f.lastSerial = f.serial;
        f.lastPosture = f.posture;
        f.lastOpponent = opponent;
        f.lastGuard = f.guarding();
        f.lastCombo = f.comboThreat();
        f.lastBuffer = f.buffered();
        f.lastSync = f.time;
        State packet = snapshot(entity, f);
        if (entity instanceof ServerPlayer self) send(self, packet);
        for (ServerPlayer viewer : PlayerLookup.tracking(entity)) if (viewer != entity) send(viewer, packet);
    }

    private static void send(ServerPlayer viewer, State packet) {
        if (ServerPlayNetworking.canSend(viewer, State.TYPE)) ServerPlayNetworking.send(viewer, packet);
    }
}
