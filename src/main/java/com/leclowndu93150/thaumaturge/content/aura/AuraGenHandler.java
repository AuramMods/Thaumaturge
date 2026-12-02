package com.leclowndu93150.thaumaturge.content.aura;

import com.leclowndu93150.thaumaturge.TTIds;
import com.leclowndu93150.thaumaturge.api.aura.BiomeAuraModifier;
import com.leclowndu93150.thaumaturge.config.ThaumaturgeCommonConfig;
import com.leclowndu93150.thaumaturge.datamap.DataMaps;
import com.leclowndu93150.thaumaturge.mixin.server.level.ServerChunkCacheInvoker;
import com.leclowndu93150.thaumaturge.registry.TTBiomeTags;
import com.leclowndu93150.thaumaturge.registry.TTDataMaps;
import com.leclowndu93150.thaumaturge.registry.TTDimensions;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.jspecify.annotations.Nullable;

@EventBusSubscriber(modid = TTIds.MODID)
public final class AuraGenHandler {
    private static final int SAMPLE_HEIGHT = 50;
    private static final float DEFAULT_MODIFIER = 0.5F;
    private static final double VARIANCE_FACTOR = 0.1;
    private static final long UNSIGNED_INT_MASK = 0xFFFFFFFFL;
    private static final int KEY_Z_SHIFT = 32;
    private static final int[][] NEIGHBOURS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private AuraGenHandler() {}

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            AuraManager.onChunkLoaded(level, event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            AuraManager.onChunkUnloaded(level, event.getChunk().getPos());
        }
    }

    static boolean initializeIfNeeded(ServerLevel level, LevelChunk chunk, AuraData data) {
        boolean twilightForest = TTDimensions.TWILIGHT_FOREST.equals(level.dimension());
        if (data.isInitialized()) {
            if (twilightForest && data.applyTwilightVisMultiplier(true)) {
                chunk.setUnsaved(true);
            }
            return true;
        }
        ChunkPos pos = chunk.getPos();
        Holder<Biome> centre = biomeAtCentre(chunk);
        double sum = modifier(centre);
        var chunks = (ServerChunkCacheInvoker) level.getChunkSource();
        for (int[] offset : NEIGHBOURS) {
            long neighbourPos = ChunkPos.asLong(pos.x + offset[0], pos.z + offset[1]);
            ChunkAccess neighbour = biomeChunkIfReady(chunks.thaumaturge$getVisibleChunkIfPresent(neighbourPos));
            if (neighbour == null) {
                return false;
            }
            sum += modifier(biomeAtCentre(neighbour));
        }

        short base = rollBase(level.getSeed(), pos, sum / (NEIGHBOURS.length + 1));
        boolean pristine = data.getVis() == 0.0F && data.getFlux() == 0.0F;
        data.setBase(base);
        if (twilightForest) {
            data.applyTwilightVisMultiplier(false);
        }
        data.setChunkPos(pos);
        if (pristine) {
            data.setVis(data.getBase());
            if (centre.is(TTBiomeTags.IS_TAINTED)) {
                data.setFlux(base
                        * ThaumaturgeCommonConfig.TAINTED_LANDS_STARTING_FLUX
                                .get()
                                .floatValue());
            }
        }
        chunk.setUnsaved(true);
        return true;
    }

    private static short rollBase(long seed, ChunkPos pos, double mean) {
        long key = (pos.x & UNSIGNED_INT_MASK) | ((pos.z & UNSIGNED_INT_MASK) << KEY_Z_SHIFT);
        double gaussian = new Random(seed ^ key).nextGaussian();
        int base = (int) (mean * AuraManager.AURA_CEILING * (1.0 + VARIANCE_FACTOR * gaussian));
        return (short) Mth.clamp(base, 0, AuraManager.AURA_CEILING);
    }

    private static @Nullable ChunkAccess biomeChunkIfReady(@Nullable ChunkHolder holder) {
        if (holder == null) {
            return null;
        }
        // Only read futures already published by the chunk holder. The chunk cache's
        // getChunk and getChunkFuture paths can schedule work even with create=false.
        ChunkAccess full = completedChunk(holder, ChunkStatus.FULL);
        return full == null ? completedChunk(holder, ChunkStatus.BIOMES) : full;
    }

    private static @Nullable ChunkAccess completedChunk(ChunkHolder holder, ChunkStatus status) {
        try {
            return holder.getFutureIfPresent(status).getNow(ChunkHolder.UNLOADED_CHUNK).left().orElse(null);
        } catch (CompletionException | CancellationException unavailable) {
            return null;
        }
    }

    private static Holder<Biome> biomeAtCentre(ChunkAccess chunk) {
        ChunkPos pos = chunk.getPos();
        return chunk.getNoiseBiome(
                QuartPos.fromBlock(pos.getMiddleBlockX()),
                QuartPos.fromBlock(SAMPLE_HEIGHT),
                QuartPos.fromBlock(pos.getMiddleBlockZ()));
    }

    private static float modifier(Holder<Biome> biome) {
        BiomeAuraModifier modifier = DataMaps.get(biome, TTDataMaps.BIOME_AURA_MODIFIER);
        return modifier == null ? DEFAULT_MODIFIER : modifier.value();
    }
}
