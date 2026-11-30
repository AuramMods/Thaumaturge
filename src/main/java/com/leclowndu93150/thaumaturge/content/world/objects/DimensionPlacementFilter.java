package com.leclowndu93150.thaumaturge.content.world.objects;

import com.leclowndu93150.thaumaturge.registry.TTPlacementModifiers;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

public final class DimensionPlacementFilter extends PlacementFilter {
    public static final MapCodec<DimensionPlacementFilter> CODEC = ResourceKey.codec(Registries.DIMENSION)
            .fieldOf("dimension")
            .xmap(DimensionPlacementFilter::new, filter -> filter.dimension);

    private final ResourceKey<Level> dimension;

    public DimensionPlacementFilter(ResourceKey<Level> dimension) {
        this.dimension = dimension;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        return dimension.equals(context.getLevel().getLevel().dimension());
    }

    @Override
    public PlacementModifierType<?> type() {
        return TTPlacementModifiers.DIMENSION_FILTER.get();
    }
}
