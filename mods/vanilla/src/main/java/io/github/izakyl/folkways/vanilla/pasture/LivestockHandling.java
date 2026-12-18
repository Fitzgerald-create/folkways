package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.handling.api.AnimalHandling;
import io.github.izakyl.folkways.core.handling.api.HandlingMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;

/** The built-in pasture handling: young and small animals are carried, grown and large animals are led. */
final class LivestockHandling implements AnimalHandling {

    static final LivestockHandling INSTANCE = new LivestockHandling();

    static final double CARRY_LIMIT = 0.75D;

    static final double DOOR_WIDTH = 1.0D;

    static final int STARTLE_TICKS = 40;

    private LivestockHandling() {
    }

    @Override
    public HandlingMode mode(Entity animal) {
        if (!(animal instanceof Animal)) {
            return HandlingMode.NONE;
        }
        if (animal instanceof LivingEntity living && living.isBaby()) {
            return HandlingMode.CARRY;
        }
        return size(animal) <= CARRY_LIMIT ? HandlingMode.CARRY : HandlingMode.LEAD;
    }

    @Override
    public double size(Entity animal) {
        return Math.max(animal.getBbWidth(), animal.getBbHeight());
    }

    @Override
    public double carryLimit() {
        return CARRY_LIMIT;
    }

    @Override
    public int startleTicks(Entity animal) {
        return animal instanceof Animal ? STARTLE_TICKS : 0;
    }

    @Override
    public boolean passesDoor(Entity animal) {
        return animal.getBbWidth() <= DOOR_WIDTH;
    }
}
