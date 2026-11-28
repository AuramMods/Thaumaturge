package com.leclowndu93150.thaumaturge.api.research.scan;

import java.util.Objects;
import net.minecraft.world.entity.EntityType;

/** A historical scan that has only a creature's type. */
public record ScannedEntityType(EntityType<?> type) implements ScanTarget {
    public ScannedEntityType {
        Objects.requireNonNull(type, "type");
    }
}
