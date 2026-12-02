package com.leclowndu93150.thaumaturge.content.aura;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.gson.JsonObject;
import com.leclowndu93150.thaumaturge.api.aura.IAuraChunk;
import com.leclowndu93150.thaumaturge.api.capability.PlayerResearch;
import com.leclowndu93150.thaumaturge.api.capability.PlayerResearchAccess;
import com.leclowndu93150.thaumaturge.api.transaction.Transaction;
import com.leclowndu93150.thaumaturge.content.aura.pressure.FluxPressureEvents;
import com.leclowndu93150.thaumaturge.content.taint.flux.PhysicalFluxAuraFloor;
import com.leclowndu93150.thaumaturge.content.taint.flux.PhysicalFluxOutbreaks;
import com.leclowndu93150.thaumaturge.mixin.server.level.ServerChunkCacheInvoker;
import com.leclowndu93150.thaumaturge.network.effect.ClientboundSpawnParticlePayload;
import com.leclowndu93150.thaumaturge.registry.TTAttachments;
import com.leclowndu93150.thaumaturge.registry.TTDimensions;
import com.leclowndu93150.thaumaturge.registry.TTParticles;
import com.leclowndu93150.thaumaturge.serialization.Codecs;
import com.leclowndu93150.thaumaturge.testing.AttachmentFixture;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import com.leclowndu93150.thaumaturge.serialization.stream.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.LevelTickEvent;
import net.minecraftforge.fml.LogicalSide;
import com.leclowndu93150.thaumaturge.network.transport.PayloadNetwork;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class AuraCompatibilityTest {
    private ServerLevel level;
    private ServerChunkCache chunkSource;
    private Holder<Biome> plains;
    private RandomSource random;
    private final Map<ChunkPos, LevelChunk> chunks = new HashMap<>();

    @BeforeEach
    void setUp() {
        AuraManager.resetSession();
        level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        chunkSource = mock(ServerChunkCache.class, withSettings().extraInterfaces(ServerChunkCacheInvoker.class));
        random = mock(RandomSource.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(level.getChunkSource()).thenReturn(chunkSource);
        when(level.getRandom()).thenReturn(random);
        when(level.getGameTime()).thenReturn(20L);
        when(chunkSource.getChunkNow(anyInt(), anyInt()))
                .thenAnswer(call -> chunks.get(new ChunkPos(call.getArgument(0), call.getArgument(1))));
        MappedRegistry<Biome> biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        Registry.register(biomes, Biomes.PLAINS, mock(Biome.class));
        plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        when(level.getBiome(any(BlockPos.class))).thenReturn(plains);
    }

    @AfterEach
    void tearDown() {
        AuraManager.resetSession();
    }

    private LevelChunk attach(ChunkPos pos, AuraData data) {
        LevelChunk chunk = mock(LevelChunk.class);
        when(chunk.getPos()).thenReturn(pos);
        when(chunk.getNoiseBiome(anyInt(), anyInt(), anyInt())).thenReturn(plains);
        AttachmentFixture.attach(chunk, level::registryAccess).set(TTAttachments.AURA, data);
        chunks.put(pos, chunk);
        return chunk;
    }

    private ChunkHolder biomeHolder(
            ChunkPos pos, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> future) {
        ChunkHolder holder = mock(ChunkHolder.class);
        when(holder.getFutureIfPresent(ChunkStatus.FULL)).thenReturn(ChunkHolder.UNLOADED_CHUNK_FUTURE);
        when(holder.getFutureIfPresent(ChunkStatus.BIOMES)).thenReturn(future);
        when(((ServerChunkCacheInvoker) chunkSource).thaumaturge$getVisibleChunkIfPresent(pos.toLong()))
                .thenReturn(holder);
        return holder;
    }

    private List<LevelChunk> attachBiomeNeighbours(ChunkPos centre) {
        return List.of(new ChunkPos(centre.x + 1, centre.z), new ChunkPos(centre.x - 1, centre.z),
                        new ChunkPos(centre.x, centre.z + 1), new ChunkPos(centre.x, centre.z - 1))
                .stream()
                .map(pos -> {
                    LevelChunk chunk = attach(pos, new AuraData());
                    biomeHolder(pos, CompletableFuture.completedFuture(Either.left(chunk)));
                    return chunk;
                })
                .toList();
    }

    private void tick(float convertedFlux) {
        try (MockedStatic<PhysicalFluxOutbreaks> outbreaks = mockStatic(PhysicalFluxOutbreaks.class);
                MockedStatic<PhysicalFluxAuraFloor> floor = mockStatic(PhysicalFluxAuraFloor.class)) {
            floor.when(() -> PhysicalFluxAuraFloor.replenish(any(), any(), anyFloat(), anyFloat()))
                    .thenReturn(convertedFlux);
            AuraTickHandler.onLevelTick(new LevelTickEvent(LogicalSide.SERVER, TickEvent.Phase.END, level, () -> true));
        }
    }

    @Test
    void poolBoundsAndInitializationMarkerArePreserved() {
        AuraData data = new AuraData((short) 0, -2.0F, 50000.0F);
        assertEquals(0.0F, data.getVis());
        assertEquals(32766.0F, data.getFlux());
        assertFalse(data.isInitialized());
        data.setVis(50000.0F);
        data.setFlux(-1.0F);
        assertEquals(32766.0F, data.getVis());
        assertEquals(0.0F, data.getFlux());
        data.setBase((short) 0);
        assertTrue(data.isInitialized());
    }

    @Test
    void oldSavedFieldsAndExplicitZeroBaseInitializationRoundTrip() {
        JsonObject legacy = new JsonObject();
        legacy.addProperty("base", 100);
        legacy.addProperty("vis", 20.5F);
        legacy.addProperty("flux", 3.5F);
        AuraData loaded = Codecs.getOrThrow(AuraData.CODEC.codec().parse(JsonOps.INSTANCE, legacy));
        assertEquals(100, loaded.getBase());
        assertEquals(20.5F, loaded.getVis());
        assertEquals(3.5F, loaded.getFlux());
        assertTrue(loaded.isInitialized());
        JsonObject saved = Codecs.getOrThrow(AuraData.CODEC
                .codec()
                .encodeStart(JsonOps.INSTANCE, loaded))
                .getAsJsonObject();
        assertEquals(Set.of("base", "vis", "flux", "initialized"), saved.keySet());
        legacy.addProperty("base", 0);
        legacy.addProperty("initialized", true);
        loaded = Codecs.getOrThrow(AuraData.CODEC.codec().parse(JsonOps.INSTANCE, legacy));
        assertTrue(loaded.isInitialized());
        assertEquals(0, loaded.getBase());
    }

    @Test
    void streamCodecKeepsTheExactNativeFieldOrderAndWidths() {
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            AuraData data = new AuraData((short) 120, 25.5F, 8.5F);
            AuraData.STREAM_CODEC.encode(buffer, data);
            assertEquals(11, buffer.readableBytes());
            assertEquals(120, buffer.readShort());
            assertEquals(25.5F, buffer.readFloat());
            assertEquals(8.5F, buffer.readFloat());
            assertTrue(buffer.readBoolean());
            buffer.readerIndex(0);
            AuraData decoded = AuraData.STREAM_CODEC.decode(buffer);
            assertEquals(data.getBase(), decoded.getBase());
            assertEquals(data.getVis(), decoded.getVis());
            assertEquals(data.getFlux(), decoded.getFlux());
            assertTrue(decoded.isInitialized());
        } finally {
            buffer.release();
        }
    }

    @Test
    void lookupsUseLoadedChunksOnlyAndHandleNegativeBlockCoordinates() {
        ChunkPos pos = new ChunkPos(-2, -1);
        AuraData data = new AuraData((short) 100, 10, 5);
        attach(pos, data);
        BlockPos block = new BlockPos(-17, 90, -1);
        assertSame(data, AuraManager.chunkAt(level, block));
        assertEquals(pos, data.getChunkPos());
        assertEquals(15.0F, AuraManager.combinedLevel(level, block));
        assertEquals(0.05F, AuraManager.fluxRatio(level, block));
        assertNull(AuraManager.chunkAt(level, BlockPos.ZERO));
        assertEquals(0, AuraManager.baseCapacity(level, BlockPos.ZERO));
        assertEquals(0.0F, AuraManager.withdrawVis(level, BlockPos.ZERO, 1, false));
        verify(chunkSource, never()).getChunk(anyInt(), anyInt(), any(), anyBoolean());
        Level client = mock(Level.class);
        assertNull(AuraManager.chunkAt(client, block));
        verifyNoInteractions(client);
    }

    @Test
    void creditsAndWithdrawalsClipStockAndSimulationNeverMutatesOrDirties() {
        AuraData data = new AuraData((short) 100, 10, 5);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);
        assertEquals(10.0F, AuraManager.withdrawVis(level, BlockPos.ZERO, 12, true));
        assertEquals(0.0F, AuraManager.withdrawFlux(level, BlockPos.ZERO, -1, false));
        assertEquals(10.0F, data.getVis());
        assertEquals(5.0F, data.getFlux());
        verify(chunk, never()).setUnsaved(anyBoolean());
        assertEquals(10.0F, AuraManager.withdrawVis(level, BlockPos.ZERO, 12, false));
        assertEquals(2.0F, AuraManager.withdrawFlux(level, BlockPos.ZERO, 2, false));
        AuraManager.creditVis(level, BlockPos.ZERO, -1);
        AuraManager.creditFlux(level, BlockPos.ZERO, -1);
        assertEquals(0.0F, data.getVis());
        assertEquals(3.0F, data.getFlux());
        AuraManager.creditVis(level, BlockPos.ZERO, 50000);
        assertEquals(32766.0F, data.getVis());
        verify(chunk, times(3)).setUnsaved(true);
    }

    @Test
    void transactionalVisWithdrawalRestoresAuraOnAbortAndMarksChunkDirtyAtRootCommit() {
        AuraData data = new AuraData((short) 100, 10, 5);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);

        try (Transaction root = Transaction.openRoot()) {
            assertEquals(4.0F, AuraManager.withdrawVis(level, BlockPos.ZERO, 4.0F, root));
            assertEquals(6.0F, data.getVis());
            verify(chunk, never()).setUnsaved(anyBoolean());
        }

        assertEquals(10.0F, data.getVis());
        verify(chunk, never()).setUnsaved(anyBoolean());

        try (Transaction root = Transaction.openRoot()) {
            assertEquals(4.0F, AuraManager.withdrawVis(level, BlockPos.ZERO, 4.0F, root));
            verify(chunk, never()).setUnsaved(anyBoolean());
            root.commit();
        }

        assertEquals(6.0F, data.getVis());
        verify(chunk).setUnsaved(true);
    }

    @Test
    void adjustmentsAndNativeBindingsKeepHeadroomAndMissingChunkFallbacks() {
        AuraData data = new AuraData((short) 100, 70, 20);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);
        assertTrue(AuraManager.adjustVis(level, BlockPos.ZERO, data, -10, false));
        assertEquals(70.0F, data.getVis());
        verify(chunk, never()).setUnsaved(anyBoolean());
        assertFalse(AuraManager.adjustFlux(level, BlockPos.ZERO, null, 1, true));
        AuraHelperBindings bindings = new AuraHelperBindings();
        assertSame(data, bindings.chunkLookup(level, new ChunkPos(0, 0)));
        assertSame(data, bindings.blockLookup(level, BlockPos.ZERO));
        assertEquals(10.0F, bindings.capacityRemaining(level, BlockPos.ZERO));
        assertTrue(bindings.canAcceptVis(level, BlockPos.ZERO, 10));
        assertFalse(bindings.canAcceptVis(level, BlockPos.ZERO, 11));
        IAuraChunk missing = bindings.chunkLookup(level, new ChunkPos(3, 4));
        assertEquals(new ChunkPos(3, 4), missing.getChunkPos());
        assertEquals(0.0F, missing.getVis());
    }

    @Test
    void preservationDependsOnResearchAndActualTenPercentThreshold() {
        AuraData data = new AuraData((short) 100, 9, 0);
        attach(new ChunkPos(0, 0), data);
        assertTrue(AuraManager.isPreservationDue(level, null, BlockPos.ZERO));
        Player player = mock(Player.class);
        PlayerResearch knowledge = mock(PlayerResearch.class);
        try (MockedStatic<PlayerResearchAccess> access = mockStatic(PlayerResearchAccess.class)) {
            access.when(() -> PlayerResearchAccess.of(player)).thenReturn(knowledge);
            assertFalse(AuraManager.isPreservationDue(level, player, BlockPos.ZERO));
            when(knowledge.hasCompleted(AuraManager.AURA_PRESERVE_RESEARCH)).thenReturn(true);
            assertTrue(AuraManager.isPreservationDue(level, player, BlockPos.ZERO));
            data.setVis(10);
            assertFalse(AuraManager.isPreservationDue(level, player, BlockPos.ZERO));
        }
    }

    @Test
    void dimensionTrackingIsDetachedAndRiftPositionCannotMutateAfterQueueing() {
        ChunkPos pos = new ChunkPos(2, 3);
        AuraManager.onChunkLoaded(level, pos);
        Set<ChunkPos> snapshot = AuraManager.loadedChunksSnapshot(level);
        snapshot.clear();
        assertEquals(Set.of(pos), AuraManager.loadedChunksSnapshot(level));
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos(10, 20, 30);
        AuraManager.queueRiftTrigger(level, mutable);
        mutable.set(1, 2, 3);
        assertEquals(new BlockPos(10, 20, 30), AuraManager.pollRiftTrigger(level));
        assertNull(AuraManager.pollRiftTrigger(level));
        ServerLevel nether = mock(ServerLevel.class);
        when(nether.dimension()).thenReturn(Level.NETHER);
        assertTrue(AuraManager.loadedChunksSnapshot(nether).isEmpty());
        AuraManager.onChunkUnloaded(level, pos);
        assertTrue(AuraManager.loadedChunksSnapshot(level).isEmpty());
        AuraManager.queueRiftTrigger(level, BlockPos.ZERO);
        AuraManager.resetSession();
        assertNull(AuraManager.pollRiftTrigger(level));
    }

    @Test
    void pollutionUsesTheExistingNativeParticlePayloadWithoutChangingItsFormat() {
        attach(new ChunkPos(0, 0), new AuraData((short) 100, 50, 0));
        when(random.nextDouble()).thenReturn(0.5);
        try (MockedStatic<PayloadNetwork> packets = mockStatic(PayloadNetwork.class)) {
            AuraManager.taint(level, BlockPos.ZERO, 3, false);
            packets.verifyNoInteractions();
            AuraManager.taint(level, BlockPos.ZERO, 2, true);
            ArgumentCaptor<ClientboundSpawnParticlePayload> payload =
                    ArgumentCaptor.forClass(ClientboundSpawnParticlePayload.class);
            packets.verify(() -> PayloadNetwork.sendToPlayersNear(
                    eq(level), isNull(), eq(0.5), eq(0.5), eq(0.5), eq(64.0), payload.capture()));
            assertEquals(TTParticles.POLLUTION_FUME.get(), payload.getValue().options());
            assertEquals(0.0, payload.getValue().vx());
            assertEquals(5.0F, AuraManager.fluxAt(level, BlockPos.ZERO));
        }
    }

    @ParameterizedTest
    @CsvSource({"-2,3,241", "3,-2,279", "-7,-9,233", "7,9,250"})
    void initializationUsesStableSeedFormulaAndSamplesFiveBiomes(int chunkX, int chunkZ, int expectedBase) {
        ChunkPos pos = new ChunkPos(chunkX, chunkZ);
        AuraData data = new AuraData();
        LevelChunk chunk = attach(pos, data);
        List<LevelChunk> neighbours = attachBiomeNeighbours(pos);
        when(level.getSeed()).thenReturn(37L);
        assertTrue(AuraGenHandler.initializeIfNeeded(level, chunk, data));
        assertEquals(expectedBase, data.getBase());
        assertEquals(data.getBase(), data.getVis());
        assertEquals(pos, data.getChunkPos());
        assertTrue(AuraGenHandler.initializeIfNeeded(level, chunk, data));
        verifyBiomeSample(chunk, pos);
        for (LevelChunk neighbour : neighbours) {
            verifyBiomeSample(neighbour, neighbour.getPos());
        }
        verify(level, never()).getNoiseBiome(anyInt(), anyInt(), anyInt());
        verify(chunk, times(1)).setUnsaved(true);
        AuraData partial = new AuraData((short) 0, 12, 4);
        AuraGenHandler.initializeIfNeeded(level, chunk, partial);
        assertEquals(12.0F, partial.getVis());
        assertEquals(4.0F, partial.getFlux());
    }

    private static void verifyBiomeSample(LevelChunk chunk, ChunkPos pos) {
        verify(chunk).getNoiseBiome(QuartPos.fromBlock(pos.getMiddleBlockX()),
                QuartPos.fromBlock(50), QuartPos.fromBlock(pos.getMiddleBlockZ()));
    }

    @Test
    void auraTickRetriesPendingBiomeWithoutChangingStoredPools() {
        ChunkPos pos = new ChunkPos(3, -2);
        AuraData data = new AuraData((short) 0, 12.0F, 4.0F);
        LevelChunk chunk = attach(pos, data);
        AuraManager.onChunkLoaded(level, pos);
        when(level.getSeed()).thenReturn(37L);
        when(level.getMoonPhase()).thenReturn(4);
        tick(0);
        assertFalse(data.isInitialized(), "a missing holder leaves the aura pending");

        List<LevelChunk> neighbours = attachBiomeNeighbours(pos);
        var future = new CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>();
        biomeHolder(neighbours.get(0).getPos(), future);
        tick(0);
        assertFalse(future.isDone());
        assertFalse(data.isInitialized());
        assertEquals(12.0F, data.getVis());
        assertEquals(4.0F, data.getFlux());
        verify(chunk, never()).setUnsaved(anyBoolean());
        verify(chunkSource, never()).getChunk(anyInt(), anyInt(), any(), anyBoolean());
        verify(chunkSource, never()).getChunkFuture(anyInt(), anyInt(), any(), anyBoolean());

        future.complete(Either.left(neighbours.get(0)));
        tick(0);
        assertTrue(data.isInitialized());
        assertEquals(279, data.getBase());
        assertEquals(12.0F, data.getVis());
        assertEquals(4.0F, data.getFlux());
        verify(chunk).setUnsaved(true);
    }

    @Test
    void twilightForestStartsWithDoubleTheRolledVis() {
        ChunkPos pos = new ChunkPos(3, -2);
        AuraData data = new AuraData();
        LevelChunk chunk = attach(pos, data);
        attachBiomeNeighbours(pos);
        when(level.dimension()).thenReturn(TTDimensions.TWILIGHT_FOREST);
        when(level.getSeed()).thenReturn(37L);

        AuraGenHandler.initializeIfNeeded(level, chunk, data);
        AuraGenHandler.initializeIfNeeded(level, chunk, data);

        assertEquals(558, data.getBase());
        assertEquals(558.0F, data.getVis());
        verify(chunk, times(1)).setUnsaved(true);

        AuraData partial = new AuraData((short) 0, 12.0F, 4.0F);
        assertTrue(AuraGenHandler.initializeIfNeeded(level, chunk, partial));
        assertEquals(558, partial.getBase());
        assertEquals(12.0F, partial.getVis());
        assertEquals(4.0F, partial.getFlux());
    }

    @Test
    void twilightForestDoublesStoredVisOnlyOnceAcrossSaveAndReload() {
        AuraData data = new AuraData((short) 280, 65.0F, 42.0F);
        LevelChunk chunk = attach(new ChunkPos(3, -2), data);
        when(level.dimension()).thenReturn(TTDimensions.TWILIGHT_FOREST);

        AuraGenHandler.initializeIfNeeded(level, chunk, data);
        var saved = Codecs.getOrThrow(AuraData.CODEC.codec().encodeStart(JsonOps.INSTANCE, data));
        var reloaded = Codecs.getOrThrow(AuraData.CODEC.codec().parse(JsonOps.INSTANCE, saved));
        AuraGenHandler.initializeIfNeeded(level, chunk, reloaded);

        assertEquals(560, reloaded.getBase());
        assertEquals(130.0F, reloaded.getVis());
        assertEquals(42.0F, reloaded.getFlux());
        verify(chunk, times(1)).setUnsaved(true);
    }

    @ParameterizedTest
    @CsvSource({"0,0.25", "1,0.15", "2,0.10", "3,0.05", "4,0.00", "5,0.05", "6,0.10", "7,0.15"})
    void moonProfileRegenerationMatchesMain(int phase, float step) {
        AuraData data = new AuraData((short) 100, 30, 0);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);
        AuraManager.onChunkLoaded(level, chunk.getPos());
        when(level.getMoonPhase()).thenReturn(phase);
        tick(0);
        assertEquals(30.0F + step, data.getVis());
        assertEquals(0.0F, data.getFlux());
        if (step == 0.0F) verify(chunk, never()).setUnsaved(anyBoolean());
        else verify(chunk).setUnsaved(true);
    }

    @ParameterizedTest
    @CsvSource({"0,0.00", "1,0.10", "2,0.15", "3,0.20", "4,0.25", "5,0.20", "6,0.15", "7,0.10"})
    void overchargedVisConvertsToFluxUsingMainsMoonProfile(int phase, float step) {
        AuraData data = new AuraData((short) 100, 200, 0);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);
        AuraManager.onChunkLoaded(level, chunk.getPos());
        when(level.getMoonPhase()).thenReturn(phase);
        tick(0);
        assertEquals(200.0F - step, data.getVis());
        assertEquals(step, data.getFlux());
        if (step == 0.0F) verify(chunk, never()).setUnsaved(anyBoolean());
        else verify(chunk).setUnsaved(true);
    }

    @Test
    void tickGatingRequiresACompletedTickOnASecondBoundary() {
        AuraData data = new AuraData((short) 100, 30, 0);
        LevelChunk chunk = attach(new ChunkPos(0, 0), data);
        AuraManager.onChunkLoaded(level, chunk.getPos());
        when(level.getGameTime()).thenReturn(19L);
        tick(0);
        when(level.getGameTime()).thenReturn(20L);
        AuraTickHandler.onLevelTick(new LevelTickEvent(LogicalSide.SERVER, TickEvent.Phase.START, level, () -> true));
        assertEquals(30.0F, data.getVis());
        verifyNoInteractions(chunkSource);
    }

    @Test
    void balancingTransfersOnePointToTheLowestLoadedNeighborAndMarksBothChunks() {
        ChunkPos center = new ChunkPos(0, 0);
        AuraData data = new AuraData((short) 100, 100, 20);
        LevelChunk chunk = attach(center, data);
        AuraData neighbor = new AuraData((short) 100, 20, 5);
        LevelChunk receivingChunk = attach(new ChunkPos(1, 0), neighbor);
        AuraManager.onChunkLoaded(level, center);
        when(level.getMoonPhase()).thenReturn(4);
        tick(0);
        assertEquals(99.0F, data.getVis());
        assertEquals(19.0F, data.getFlux());
        assertEquals(21.0F, neighbor.getVis());
        assertEquals(6.0F, neighbor.getFlux());
        assertEquals(145.0F, data.getVis() + data.getFlux() + neighbor.getVis() + neighbor.getFlux());
        verify(chunk).setUnsaved(true);
        verify(receivingChunk, times(2)).setUnsaved(true);
        verify(chunkSource, never()).getChunk(anyInt(), anyInt(), any(), anyBoolean());
    }

    @Test
    void paidPhysicalFluxIsAddedToTickingChunkAura() {
        ChunkPos pos = new ChunkPos(0, 0);
        AuraData data = new AuraData((short) 100, 80, 0);
        attach(pos, data);
        AuraManager.onChunkLoaded(level, pos);
        when(level.getMoonPhase()).thenReturn(4);
        tick(0.5F);
        assertEquals(0.0F, data.getFlux());
        when(level.isPositionEntityTicking(BlockPos.ZERO)).thenReturn(true);
        tick(0.5F);
        assertEquals(0.5F, data.getFlux());
    }

    @Test
    void receiverTiesUseIndependentReservoirRollsInEastWestOrder() {
        ChunkPos center = new ChunkPos(0, 0);
        AuraData source = new AuraData((short) 100, 100, 20);
        attach(center, source);
        AuraData east = new AuraData((short) 100, 20, 5);
        AuraData west = new AuraData((short) 100, 20, 5);
        LevelChunk eastChunk = attach(new ChunkPos(1, 0), east);
        LevelChunk westChunk = attach(new ChunkPos(-1, 0), west);
        AuraManager.onChunkLoaded(level, center);
        when(level.getMoonPhase()).thenReturn(4);
        when(random.nextInt(2)).thenReturn(0, 1);
        tick(0);
        assertEquals(99.0F, source.getVis());
        assertEquals(19.0F, source.getFlux());
        assertEquals(20.0F, east.getVis());
        assertEquals(6.0F, east.getFlux());
        assertEquals(21.0F, west.getVis());
        assertEquals(5.0F, west.getFlux());
        verify(random, times(2)).nextInt(2);
        verify(random, never()).nextFloat();
        verify(eastChunk).setUnsaved(true);
        verify(westChunk).setUnsaved(true);
    }

    @Test
    void clientLevelTicksAndEmptyServerSessionsDoNoAuraWork() {
        Level client = mock(Level.class);
        AuraTickHandler.onLevelTick(new LevelTickEvent(LogicalSide.CLIENT, TickEvent.Phase.END, client, () -> true));
        tick(0);
        verifyNoInteractions(client, chunkSource, random);
    }

    @Test
    void riftRollTakesPriorityOverPressureButFailedRiftAllowsPressure() {
        ChunkPos pos = new ChunkPos(0, 0);
        AuraData data = new AuraData((short) 100, 0, 100);
        attach(pos, data);
        AuraManager.onChunkLoaded(level, pos);
        try (MockedStatic<FluxPressureEvents> pressure = mockStatic(FluxPressureEvents.class)) {
            when(random.nextFloat()).thenReturn(1.0F);
            when(level.isPositionEntityTicking(BlockPos.ZERO)).thenReturn(true);
            for (int second = 0; second < 89; second++) {
                tick(0);
                assertNull(AuraManager.pollRiftTrigger(level));
            }
            when(level.isPositionEntityTicking(BlockPos.ZERO)).thenReturn(false);
            tick(0);
            assertFalse(data.hasRiftPressure());
            assertNull(AuraManager.pollRiftTrigger(level));

            when(level.isPositionEntityTicking(BlockPos.ZERO)).thenReturn(true);
            when(random.nextFloat()).thenReturn(0.0F);
            tick(0);
            assertEquals(BlockPos.ZERO, AuraManager.pollRiftTrigger(level));
            pressure.verifyNoInteractions();
            assertTrue(AuraTickHandler.canSpawnRift(level, BlockPos.ZERO));
            when(random.nextFloat()).thenReturn(1.0F, 0.0F);
            tick(0);
            assertNull(AuraManager.pollRiftTrigger(level));
            pressure.verify(() -> FluxPressureEvents.queue(level, pos));

            data.setFlux(0);
            assertFalse(AuraTickHandler.canSpawnRift(level, BlockPos.ZERO));
            tick(0);
            assertFalse(data.hasRiftPressure());
        }
    }

    @Test
    void riftPressureSurvivesSaveReloadAndDefaultsToZeroForOldChunks() {
        JsonObject oldSave = new JsonObject();
        oldSave.addProperty("base", 100);
        oldSave.addProperty("flux", 100);
        AuraData data = Codecs.getOrThrow(AuraData.CODEC.codec().parse(JsonOps.INSTANCE, oldSave));
        assertFalse(data.hasRiftPressure());
        for (int second = 0; second < 89; second++) {
            assertTrue(data.updateRiftPressure(true, true));
        }
        assertFalse(data.hasRiftPressure());
        var saved = Codecs.getOrThrow(AuraData.CODEC.codec().encodeStart(JsonOps.INSTANCE, data));
        AuraData reloaded =
                Codecs.getOrThrow(AuraData.CODEC.codec().parse(JsonOps.INSTANCE, saved));
        assertTrue(reloaded.updateRiftPressure(true, true));
        assertTrue(reloaded.hasRiftPressure());
        assertFalse(reloaded.updateRiftPressure(true, true));
    }

    @Test
    void zeroBaseStillChecksForOutbreaksButSkipsFluxFloorAndRegeneration() {
        ChunkPos pos = new ChunkPos(0, 0);
        AuraData data = new AuraData();
        data.setBase((short) 0);
        LevelChunk chunk = attach(pos, data);
        AuraManager.onChunkLoaded(level, pos);
        try (MockedStatic<PhysicalFluxOutbreaks> outbreaks = mockStatic(PhysicalFluxOutbreaks.class);
                MockedStatic<PhysicalFluxAuraFloor> floor = mockStatic(PhysicalFluxAuraFloor.class)) {
            AuraTickHandler.onLevelTick(new LevelTickEvent(LogicalSide.SERVER, TickEvent.Phase.END, level, () -> true));
            outbreaks.verify(() -> PhysicalFluxOutbreaks.tryOutbreak(level, chunk, random));
            floor.verifyNoInteractions();
            assertEquals(0.0F, data.getVis());
            verify(chunk, never()).setUnsaved(anyBoolean());
        }
    }
}
