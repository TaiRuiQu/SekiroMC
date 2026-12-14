package dev.sekiromc.entity;

import dev.sekiromc.SekiroMC;
import dev.sekiromc.combat.BossBrain;
import dev.sekiromc.combat.Duels;
import dev.sekiromc.combat.DuelGeometry;
import dev.sekiromc.combat.Fighter;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.level.Level;

/** A practice opponent, summoned explicitly. Never injects spawns into existing biomes. */
public final class Soldier extends PathfinderMob {
    public final Fighter fighter;
    public final BossBrain brain;

    public Soldier(EntityType<? extends Soldier> type, Level level) {
        super(type, level);
        fighter = new Fighter(type == SekiroMC.ARCHER);
        brain = type == SekiroMC.ARCHER ? new BossBrain() : null;
        // Entity caches its dimensions before LivingEntity has initialized SCALE.
        if (isBoss()) refreshDimensions();
        setPersistenceRequired();
    }

    public boolean isBoss() { return getType() == SekiroMC.ARCHER; }

    public static AttributeSupplier.Builder archerAttributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 80)
                .add(Attributes.SCALE, DuelGeometry.BOSS_SCALE)
                .add(Attributes.MOVEMENT_SPEED, .29)
                .add(Attributes.FOLLOW_RANGE, 24)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 32)
                .add(Attributes.MOVEMENT_SPEED, .25)
                .add(Attributes.FOLLOW_RANGE, 16)
                .add(Attributes.KNOCKBACK_RESISTANCE, .72);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
    }

    @Override public void tick() {
        super.tick();
        if (level() instanceof ServerLevel server && isAlive()) Duels.tickSoldier(this, server);
    }
}
