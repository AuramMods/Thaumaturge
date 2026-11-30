package com.leclowndu93150.thaumaturge.data.worldgen.feature;

import com.leclowndu93150.thaumaturge.TTIds;
import com.leclowndu93150.thaumaturge.content.eldritch.site.ObeliskSite;
import com.leclowndu93150.thaumaturge.content.eldritch.site.ObeliskSiteStructure;
import com.leclowndu93150.thaumaturge.content.world.mound.MoundStructure;
import com.leclowndu93150.thaumaturge.data.labyrinth.ObeliskSiteBootstrap;
import com.leclowndu93150.thaumaturge.registry.TTBiomeTags;
import java.util.Map;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.random.SimpleWeightedRandomList;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

public final class TTStructureBootstrap {
    public static final ResourceKey<Structure> MOUND = ResourceKey.create(Registries.STRUCTURE, TTIds.rl("mound"));
    public static final ResourceKey<StructureSet> MOUND_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, TTIds.rl("mounds"));
    public static final ResourceKey<Structure> ELDRITCH_OBELISK =
            ResourceKey.create(Registries.STRUCTURE, TTIds.rl("eldritch_obelisk"));
    public static final ResourceKey<StructureSet> ELDRITCH_OBELISK_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, TTIds.rl("eldritch_obelisks"));
    public static final ResourceKey<Structure> CRIMSON_RITUAL_SITE =
            ResourceKey.create(Registries.STRUCTURE, TTIds.rl("crimson_ritual_site"));
    public static final ResourceKey<StructureSet> CRIMSON_RITUAL_SITE_SET =
            ResourceKey.create(Registries.STRUCTURE_SET, TTIds.rl("crimson_ritual_sites"));

    private static final int MOUND_SPACING = 20;
    private static final int MOUND_SEPARATION = 10;
    private static final int MOUND_SALT = 41626157;
    private static final int OBELISK_SPACING = 20;
    private static final int OBELISK_SEPARATION = 7;
    private static final int OBELISK_SALT = 46186246;
    private static final int CRIMSON_RITUAL_SITE_SALT = 46186247;
    private static final int CULT_WEIGHT = 4;
    private static final int GUARDIAN_WEIGHT = 2;
    private static final int DORMANT_WEIGHT = 4;

    private TTStructureBootstrap() {}

    public static void bootstrapStructures(BootstapContext<Structure> context) {
        HolderGetter<Biome> biomes = context.lookup(Registries.BIOME);
        context.register(
                MOUND,
                new MoundStructure(new Structure.StructureSettings(
                        biomes.getOrThrow(TTBiomeTags.HAS_MOUND),
                        Map.of(),
                        GenerationStep.Decoration.SURFACE_STRUCTURES,
                        TerrainAdjustment.NONE)));
        SimpleWeightedRandomList<ResourceKey<ObeliskSite>> sites =
                SimpleWeightedRandomList.<ResourceKey<ObeliskSite>>builder()
                        .add(ObeliskSiteBootstrap.CULT_RITUAL, CULT_WEIGHT)
                        .add(ObeliskSiteBootstrap.GUARDIAN_WATCH, GUARDIAN_WEIGHT)
                        .add(ObeliskSite.DORMANT, DORMANT_WEIGHT)
                        .build();
        context.register(
                ELDRITCH_OBELISK,
                new ObeliskSiteStructure(
                        new Structure.StructureSettings(
                                biomes.getOrThrow(TTBiomeTags.HAS_ELDRITCH_OBELISK),
                                Map.of(),
                                GenerationStep.Decoration.SURFACE_STRUCTURES,
                                TerrainAdjustment.BEARD_THIN),
                        sites));
        context.register(
                CRIMSON_RITUAL_SITE,
                new ObeliskSiteStructure(
                        new Structure.StructureSettings(
                                biomes.getOrThrow(TTBiomeTags.HAS_CRIMSON_RITUAL_SITE),
                                Map.of(),
                                GenerationStep.Decoration.SURFACE_STRUCTURES,
                                TerrainAdjustment.BEARD_THIN),
                        SimpleWeightedRandomList.single(ObeliskSiteBootstrap.CULT_RITUAL)));
    }

    public static void bootstrapSets(BootstapContext<StructureSet> context) {
        HolderGetter<Structure> structures = context.lookup(Registries.STRUCTURE);
        context.register(
                MOUND_SET,
                new StructureSet(
                        structures.getOrThrow(MOUND),
                        new RandomSpreadStructurePlacement(
                                MOUND_SPACING, MOUND_SEPARATION, RandomSpreadType.LINEAR, MOUND_SALT)));
        context.register(
                ELDRITCH_OBELISK_SET,
                new StructureSet(
                        structures.getOrThrow(ELDRITCH_OBELISK),
                        new RandomSpreadStructurePlacement(
                                OBELISK_SPACING, OBELISK_SEPARATION, RandomSpreadType.LINEAR, OBELISK_SALT)));
        context.register(
                CRIMSON_RITUAL_SITE_SET,
                new StructureSet(
                        structures.getOrThrow(CRIMSON_RITUAL_SITE),
                        new RandomSpreadStructurePlacement(
                                OBELISK_SPACING, OBELISK_SEPARATION, RandomSpreadType.LINEAR, CRIMSON_RITUAL_SITE_SALT)));
    }
}
