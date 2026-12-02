package com.leclowndu93150.thaumaturge.content.aura;

import com.leclowndu93150.thaumaturge.TTIds;
import com.leclowndu93150.thaumaturge.mixin.server.level.ServerChunkCacheInvoker;
import com.mojang.datafixers.util.Either;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TTIds.MODID)
@PrefixGameTestTemplate(false)
public final class AuraInitializationGameTests {
    private AuraInitializationGameTests() {}

    @GameTest(template = "golem_room")
    public static void auraInitializationOnlyReadsAvailableChunkBiomes(GameTestHelper test) {
        var level = test.getLevel();
        var chunks = (ServerChunkCacheInvoker) level.getChunkSource();
        ChunkPos remotePos = new ChunkPos(100_000, -100_000);
        long missing = ChunkPos.asLong(remotePos.x + 1, remotePos.z);
        var remote = new LevelChunk(level, remotePos);
        var stored = new AuraData((short) 0, 12.0F, 4.0F);
        test.assertTrue(chunks.thaumaturge$getVisibleChunkIfPresent(missing) == null,
                "The remote neighbour fixture must start unloaded");
        test.assertTrue(!AuraGenHandler.initializeIfNeeded(level, remote, stored),
                "A missing holder should defer initialization");
        test.assertTrue(chunks.thaumaturge$getVisibleChunkIfPresent(missing) == null && !remote.isUnsaved(),
                "The missing neighbour should stay unloaded and the centre should stay clean");

        ChunkPos pos = new ChunkPos(test.absolutePos(new BlockPos(4, 2, 4)));
        var centre = level.getChunk(pos.x, pos.z);
        var east = level.getChunk(pos.x + 1, pos.z);
        level.getChunk(pos.x - 1, pos.z);
        level.getChunk(pos.x, pos.z + 1);
        level.getChunk(pos.x, pos.z - 1);
        var holder = chunks.thaumaturge$getVisibleChunkIfPresent(east.getPos().toLong());
        test.assertTrue(holder != null, "The native chunk cache should expose the fixture holder");

        // Replace the fixture's results only for this synchronous server-thread test.
        // The incomplete future has no task behind it to finish a blocking get.
        var futures = futures(holder);
        var pending = new CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>();
        var full = futures.getAndSet(ChunkStatus.FULL.getIndex(), ChunkHolder.UNLOADED_CHUNK_FUTURE);
        var biomes = futures.getAndSet(ChunkStatus.BIOMES.getIndex(), pending);
        try {
            test.assertTrue(!AuraGenHandler.initializeIfNeeded(level, centre, stored) && !pending.isDone(),
                    "An existing incomplete biome future should stay pending");
            test.assertTrue(!stored.isInitialized() && stored.getVis() == 12.0F && stored.getFlux() == 4.0F,
                    "Deferring initialization should preserve both stored pools");
            var initialized = new AuraData((short) 100, 30.0F, 3.0F);
            test.assertTrue(AuraGenHandler.initializeIfNeeded(level, centre, initialized),
                    "Existing initialized aura should stay ready while its neighbour is pending");

            pending.complete(Either.left(east));
            test.assertTrue(AuraGenHandler.initializeIfNeeded(level, centre, stored) && stored.isInitialized(),
                    "Completed BIOMES data should unblock initialization without a FULL result");
            test.assertTrue(stored.getVis() == 12.0F && stored.getFlux() == 4.0F,
                    "Successful initialization should preserve both stored pools");
        } finally {
            futures.set(ChunkStatus.BIOMES.getIndex(), biomes);
            futures.set(ChunkStatus.FULL.getIndex(), full);
        }
        test.succeed();
    }

    @SuppressWarnings("unchecked")
    private static AtomicReferenceArray<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> futures(
            ChunkHolder holder) {
        try {
            var field = ChunkHolder.class.getDeclaredField("futures");
            field.setAccessible(true);
            return (AtomicReferenceArray<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>>)
                    field.get(holder);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not set up the pending biome fixture", e);
        }
    }
}
