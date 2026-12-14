package dev.sekiromc.combat;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.entity.Soldier;
import dev.sekiromc.network.Packets.DuelSound;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.TrailParticleOption;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket.RandomizationType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class Effects {
    private Effects() {}

    static void play(LivingEntity at, SoundEvent sound, float volume, float pitch) {
        // Keep the participant's cue centered as the camera orbits. Exclude them from
        // the world broadcast so there is no second, panned copy.
        ServerPlayer local = at instanceof ServerPlayer player ? player : null;
        if (at instanceof Soldier mob && mob.level().getEntity(mob.fighter.opponent) instanceof ServerPlayer rival
                && mob.distanceToSqr(rival) <= 9 && Duels.ready(rival)) local = rival;
        if (local != null && ServerPlayNetworking.canSend(local, DuelSound.TYPE)) {
            ServerPlayNetworking.send(local, new DuelSound(sound.location(), volume, pitch));
        } else local = null;
        at.level().playSound(local, at.getX(), at.getY(.7), at.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
    }

    static void clash(LivingEntity a, LivingEntity b, boolean deflect) {
        clash(a, b, deflect, false);
    }

    static void clash(LivingEntity a, LivingEntity b, boolean deflect, boolean projectile) {
        var level = (ServerLevel) b.level();
        // A distant archer's impact belongs to the defender, even after a rolling follow-up.
        Vec3 point = (projectile ? b.position().add(Vec3.directionFromRotation(0, b.getYRot()).scale(.48))
                : a.position().lerp(b.position(), .55)).add(0, 1.16, 0);
        if (deflect) play(b, SekiroMC.PARRY, 1f, 1f);
        else play(b, SekiroMC.CLASH, .67f, .96f + b.getRandom().nextFloat() * .08f);
        if (!deflect) {
            level.sendParticles(new DustParticleOptions(0xa3bcca, .75f),
                    point.x, point.y, point.z, 6, .25, .22, .25, .1);
            return;
        }

        // A tight full-bright core contracts as the surrounding gold cools to amber.
        level.sendParticles(new TrailParticleOption(point, 0xfff2ad, 5),
                point.x, point.y, point.z, 12, .13, .12, .13, 0);
        level.sendParticles(new DustColorTransitionOptions(0xffda51, 0xff780d, .95f),
                point.x, point.y, point.z, 22, .34, .26, .34, .15);

        // One packet per fan. The client varies each speed component without reversing its sign.
        Vec3 side = b.position().subtract(a.position()).cross(new Vec3(0, 1, 0)).normalize();
        if (side.lengthSqr() == 0) side = Vec3.directionFromRotation(0, b.getYRot() + 90);
        sparkFan(level, point, side, .27, .15);
        sparkFan(level, point, side.reverse(), .20, .24);
    }

    private static void sparkFan(ServerLevel level, Vec3 point, Vec3 side, double speed, double rise) {
        level.sendParticles(ParticleTypes.SMALL_FLAME, point.x, point.y, point.z, 10,
                side.x * .25, .12, side.z * .25, side.x * speed, rise, side.z * speed,
                RandomizationType.ALTERNATIVE_WITH_SPEED);
    }

    static void finisherContact(ServerPlayer player, Soldier soldier, boolean drive) {
        // A small spray of crimson pixels at the front of the rendered torso.
        Vec3 toward = player.position().subtract(soldier.position()).horizontal().normalize();
        Vec3 point = soldier.position().add(0, 1.12, 0).add(toward.scale(.17));
        player.level().sendParticles(new DustColorTransitionOptions(0xdd2030, 0x78101b, .62f),
                point.x, point.y, point.z, drive ? 4 : 9, .065, .052, .065, .045);
        player.level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState()),
                point.x, point.y, point.z, drive ? 3 : 6, .045, .035, .045, .08);
    }

    static void breaks(LivingEntity at) {
        play(at, SoundEvents.SHIELD_BREAK.value(), .75f, .85f);
        breakParticles(at);
    }

    static void breakParticles(LivingEntity at) {
        ((ServerLevel) at.level()).sendParticles(ParticleTypes.CRIT, at.getX(), at.getY(.7), at.getZ(),
                18, .26, .3, .26, .18);
    }
}
