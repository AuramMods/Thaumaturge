package com.leclowndu93150.thaumaturge.api.research.scan;

import java.util.Objects;
import net.minecraft.world.level.block.Block;

/** A historical scan without a world position or block entity. */
public record ScannedBlockType(Block block) implements ScanTarget {
    public ScannedBlockType {
        Objects.requireNonNull(block, "block");
    }
}
