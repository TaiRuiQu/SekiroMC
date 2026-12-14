package dev.sekiromc.combat;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets.Command;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

import static dev.sekiromc.combat.Action.*;

/** Resolve only the frame currently being played. A projectile owns its release action
 * so that a late block cannot cancel the archer's next attack. */
final class BossCombat {
    static final int PIN_PRESSURE = 90;
    static final int STOMP_PRESSURE = 10 * 8;
    private BossCombat() {}

    static void tick(Soldier boss, ServerLevel level) {
        Fighter foe = boss.fighter;
        if (!(level.getEntity(foe.opponent) instanceof ServerPlayer p) || !Duels.ready(p)) return;
        Action move = foe.action;
        int age = foe.age();
        if (move.perilous() && age == 0) {
            Effects.play(p, SoundEvents.TRIDENT_RETURN, .8f, .68f);
            Duels.state(p).contact(boss.getId());
        }
        if (move.bow()) {
            if (age == 5) Effects.play(boss, SoundEvents.CROSSBOW_LOADING_START.value(), .65f, 1.16f);
            if (move.releaseArrow(age) && boss.hasLineOfSight(p))
                Shot.launch(level, boss, p, move);
            return;
        }
        if (!move.strikes()) return;
        if (move.hitIndex(age + 2) >= 0)
            Effects.play(boss, SekiroMC.SWING, .62f, move == LEAP_CUT ? .74f : 1.06f);
        int hit = move.hitIndex(age);
        if (hit < 0 || !boss.hasLineOfSight(p)) return;
        if (move == RED_SWEEP && !p.onGround() && p.getY() - boss.getY() > .42) return;
        if (!Arc.touches(boss, p, move, hit)) return;
        Fighter defender = Duels.state(p);
        if (move == RED_THRUST && defender.pinReady(boss.getId(), foe.serial)
                && p.onGround() && Duels.facing(p, boss)) {
            counter(p, defender, boss, false);
            return;
        }
        Duels.receive(p, boss, move, hit);
    }

    static boolean react(ServerPlayer p, Fighter f, Command command) {
        boolean jump = command.key() == Input.AIR_STEP;
        if (!f.canCounterPeril() || p.getAbilities().flying || jump == p.onGround()) return false;
        if (!jump && (command.forward() < 0 || command.strafe() != 0)) return false;
        Soldier target = p.level().getEntitiesOfClass(Soldier.class, p.getBoundingBox().inflate(5),
                s -> s.isBoss() && s.isAlive() && s.fighter.opponent == p.getId()
                        && s.fighter.action == (jump ? RED_SWEEP : RED_THRUST)
                        && (f.lock == -1 || f.lock == s.getId()) && Duels.facing(p, s) && p.hasLineOfSight(s))
                .stream().min(Comparator.comparingDouble(p::distanceToSqr)).orElse(null);
        if (target == null) return false;
        Fighter foe = target.fighter;
        double gap = target.position().subtract(p.position()).horizontalDistance();
        if (jump) {
            if (!canStomp(foe.age(), gap, p.getY() - target.getY())) return false;
            counter(p, f, target, true);
        } else {
            if (gap > 4.5 || foe.age() >= RED_THRUST.impact()) return false;
            f.armPin(target.getId(), foe.serial, RED_THRUST.impact() - foe.age());
        }
        return true;
    }

    static boolean canStomp(int age, double gap, double height) {
        return age >= 0 && age <= RED_SWEEP.impact() + 4 && gap <= DuelGeometry.ENGAGE && height >= .32 && height <= 2.2;
    }

    private static void counter(ServerPlayer p, Fighter f, Soldier boss, boolean jump) {
        Fighter foe = boss.fighter;
        f.contact(boss.getId());
        f.play(jump ? STOMP : PIN);
        foe.play(jump ? CRUSHED : PINNED);
        foe.strain(jump ? STOMP_PRESSURE : PIN_PRESSURE, false);
        foe.nextMove = foe.time + (jump ? CRUSHED : PINNED).duration() + 3;
        boss.getNavigation().stop();
        boss.setDeltaMovement(0, boss.getDeltaMovement().y, 0);
        Vec3 delta = boss.position().subtract(p.position()).horizontal();
        Vec3 toward = delta.normalize();
        if (jump) {
            Vec3 reach = toward.scale(Math.clamp((delta.length() - .42) / 2, 0, .93));
            p.setDeltaMovement(reach.x, Math.clamp((boss.getY() + 1.45 * boss.getScale() - p.getY()) * .54, -.1, .45), reach.z);
        } else {
            Vec3 step = toward.scale(Math.clamp((delta.length() - 1.86) * .46, -.24, .42));
            p.setDeltaMovement(step.x, 0, step.z);
        }
        p.syncVelocity = true;
        Effects.play(p, jump ? SoundEvents.PLAYER_ATTACK_KNOCKBACK : SekiroMC.CLASH, .95f, jump ? .78f : .86f);
        Vec3 point = boss.position().subtract(toward.scale(jump ? .12 : 1.47)).add(0, jump ? 1.46 * boss.getScale() : .17, 0);
        p.level().sendParticles(ParticleTypes.CRIT, point.x, point.y, point.z, 18, .14, .07, .14, .16);
        if (foe.broken()) Effects.breakParticles(boss);
        Duels.sync(boss, foe);
        Duels.sync(p, f);
    }

    static void bounce(ServerPlayer p, Fighter f) {
        Vec3 push = p.level().getEntity(f.opponent) instanceof Soldier s
                ? p.position().subtract(s.position()).horizontal().normalize().scale(.21) : Vec3.ZERO;
        p.setDeltaMovement(push.x, .39, push.z);
        p.resetFallDistance();
        p.syncVelocity = true;
    }

    static int parryPressure(Action move, int hit) {
        return switch (move) {
            case FLURRY -> hit >= 4 && hit <= 7 ? 15 : hit == 8 ? 60 : 30;
            case LEAP_CUT, RED_THRUST -> 60;
            case BOW_POWER, BOW_ROLL, BOW_VOLLEY -> 0;
            default -> 40;
        };
    }

    static void parried(Soldier boss, Action move, int hit) {
        Fighter foe = boss.fighter;
        if (move.bow()) return;
        foe.resistance = 0;
        foe.strain(parryPressure(move, hit), false);
        if (!foe.broken() && (move == BOSS_LEFT || move == BOSS_RIGHT || move == ROLL_CUT)) {
            foe.play(REEL);
            boss.brain.deflected(move);
        }
    }

    static void blocked(ServerPlayer p, Soldier boss, Action move) {
        if (move != LEAP_CUT && move != BOW_POWER) return;
        Vec3 away = p.position().subtract(boss.position()).horizontal().normalize();
        Vec3 push = away.scale(move == LEAP_CUT ? .55 : .72);
        p.setDeltaMovement(push.x, p.getDeltaMovement().y, push.z);
        p.syncVelocity = true;
    }

    static float damage(Action move, int hit) {
        return switch (move) {
            case LEAP_CUT, BOW_POWER, RED_THRUST -> 7;
            case RED_SWEEP, ROLL_CUT -> 5;
            case BOW_VOLLEY, BOW_ROLL -> 2;
            case FLURRY -> hit == 8 ? 6 : hit >= 4 ? 2 : 3;
            default -> 4;
        };
    }

    /** Vanilla visual and block collision, private duel hit resolution. Never persisted as
     * an ordinary arrow, never picked up, and unable to hit a bystander. */
    private static final class Shot extends Arrow {
        private final int victim;
        private final Action release;

        private Shot(ServerLevel level, Soldier boss, ServerPlayer p, Action release) {
            super(level, boss, new ItemStack(Items.ARROW), null);
            this.victim = p.getId();
            this.release = release;
            pickup = Pickup.DISALLOWED;
        }

        static void launch(ServerLevel level, Soldier boss, ServerPlayer p, Action move) {
            Shot arrow = new Shot(level, boss, p, move);
            Vec3 to = p.getBoundingBox().getCenter().subtract(arrow.position());
            float speed = move == BOW_POWER ? 2.1f : 1.6f;
            double flight = to.length() / speed;
            arrow.shoot(to.x, to.y + .025 * flight * Math.max(0, flight - 1), to.z, speed, 0);
            level.addFreshEntity(arrow);
            Effects.play(boss, SoundEvents.ARROW_SHOOT, .82f, move == BOW_POWER ? .72f : 1.22f);
        }

        @Override public boolean shouldBeSaved() { return false; }
        @Override protected boolean canHitEntity(Entity target) {
            return target.getId() == victim && target instanceof ServerPlayer p && Duels.ready(p);
        }
        @Override protected void onHitEntity(EntityHitResult result) {
            if (result.getEntity() instanceof ServerPlayer p && canHitEntity(p)
                    && getOwner() instanceof Soldier s && s.isAlive() && s.isBoss())
                Duels.receive(p, s, release, 0);
            discard();
        }
        @Override protected void onHitBlock(BlockHitResult result) {
            playSound(SoundEvents.ARROW_HIT, .55f, 1f);
            discard();
        }
        @Override public void tick() {
            if (tickCount > 40 || !(getOwner() instanceof Soldier s) || !s.isAlive()) discard();
            else super.tick();
        }
    }
}
