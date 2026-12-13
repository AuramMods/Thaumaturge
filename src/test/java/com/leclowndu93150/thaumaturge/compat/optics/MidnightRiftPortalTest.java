package com.leclowndu93150.thaumaturge.compat.optics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import art.arcane.portalforge.api.AuthoredPortal;
import art.arcane.portalforge.api.BlueprintIntersection;
import art.arcane.portalforge.api.PortalBlueprint;
import art.arcane.portalforge.api.PortalEdge;
import art.arcane.portalforge.api.PortalService;
import art.arcane.portalforge.api.WorkshopPose;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class MidnightRiftPortalTest {
    private static final ResourceKey<Level> SOURCE = mock();
    private static final ResourceKey<Level> MIDNIGHT = mock();
    private static final Vec3 CENTER = new Vec3(-22.5, 65.5, 7.5);
    private static final List<Vec3> SMALL = List.of(new Vec3(-0.2, 0, 0), new Vec3(0.2, 0, 0));

    @Test
    void smoothPairCoversWalkingHeightAtTheMidnightSurfaceAndSurvivesReload() {
        var destination = flat(140);
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        UUID owner = UUID.randomUUID();
        MidnightRiftPortal portal = new MidnightRiftPortal(service, owner, MIDNIGHT);
        assertTrue(portal.sync(SOURCE, destination, CENTER, SMALL));
        AuthoredPortal first = ends.get(0);
        AuthoredPortal second = ends.get(1);
        verify(service).linkAuthored(first.id(), first.revision(), second.id(), second.revision());
        assertEquals(SOURCE, first.pose().dimension());
        assertEquals(MIDNIGHT, second.pose().dimension());
        assertEquals(first.pose().center().add(0, 77, 0), second.pose().center());
        assertEquals(first.blueprint().markers().movedTo(MIDNIGHT, new BlockPos(-23, 142, 7)), second.blueprint().markers());
        assertEquals(first.blueprint().front(), second.blueprint().front());
        for (AuthoredPortal end : ends) {
            PortalBlueprint blueprint = end.blueprint();
            assertEquals(PortalBlueprint.Shape.SMOOTH_VOLUMETRIC, blueprint.shape());
            assertFalse(blueprint.planar());
            Vec3 walker = end.pose().localPoint(blueprint, end.pose().center().add(0, -0.1, 0));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                Vec3 start = walker.add(Vec3.atLowerCornerOf(side.getNormal()).scale(2));
                BlueprintIntersection hit = BlueprintIntersection.first(blueprint, start, walker);
                assertNotNull(hit);
                assertTrue(hit.normal().dot(walker.subtract(start)) < 0);
            }
        }

        AuthoredPortal linkedFirst = first.withPeer(second.id());
        AuthoredPortal linkedSecond = second.withPeer(first.id());
        when(service.authored()).thenReturn(List.of(linkedFirst, linkedSecond));
        when(service.findAuthored(first.id())).thenReturn(Optional.of(linkedFirst));
        when(service.findAuthored(second.id())).thenReturn(Optional.of(linkedSecond));
        MidnightRiftPortal reloaded = new MidnightRiftPortal(service, owner, MIDNIGHT);
        assertTrue(reloaded.sync(SOURCE, destination, CENTER, SMALL));
        assertEquals(2, ends.size());
        assertTrue(reloaded.sync(SOURCE, destination, CENTER, List.of(new Vec3(-0.6, 0, 0), new Vec3(0.6, 0, 0))));
        assertEquals(4, ends.size());
        reloaded.close();
        reloaded.close();
        for (AuthoredPortal end : ends) verify(service, times(1)).remove(end.id());
    }

    @Test
    void waitsForTheWholeFootprintAndHidesThePreviousPairUntilReady() {
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        UUID owner = UUID.randomUUID();
        Vec3 deep = new Vec3(-0.5, -42.5, 0.5);
        assertTrue(new MidnightRiftPortal(service, owner, MIDNIGHT).sync(SOURCE, flat(70), deep, SMALL));
        when(service.authored()).thenReturn(List.copyOf(ends));
        MidnightRiftPortal portal = new MidnightRiftPortal(service, owner, MIDNIGHT);
        List<ChunkPos> requested = new ArrayList<>();
        ChunkPos missing = new ChunkPos(0, -1);
        var destination = new MidnightSurface.Destination(-64, 320, (chunkX, chunkZ) -> {
            ChunkPos pos = new ChunkPos(chunkX, chunkZ);
            requested.add(pos);
            if (pos.equals(missing) && requested.size() <= 4) return null;
            return (type, localX, localZ) -> 100;
        });
        for (int tick = 0; tick < 5; tick++) assertFalse(portal.sync(SOURCE, destination, deep, SMALL));
        for (AuthoredPortal end : ends) verify(service).remove(end.id());
        assertEquals(2, ends.size());
        assertEquals(4, requested.size());
        assertTrue(requested.contains(missing));
        assertTrue(portal.sync(SOURCE, destination, deep, SMALL));
        assertEquals(new BlockPos(-1, 102, 0), ends.get(3).blueprint().markers().origin());
    }

    @Test
    void prefersNearbyOpenGroundToACliffAboveTheEntrance() {
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        var destination = new MidnightSurface.Destination(-64, 320, (chunkX, chunkZ) ->
                (type, localX, localZ) -> type == Heightmap.Types.WORLD_SURFACE && localX == 10 ? 110 : 80);
        MidnightRiftPortal portal = new MidnightRiftPortal(service, UUID.randomUUID(), MIDNIGHT);
        assertFalse(portal.sync(SOURCE, destination, CENTER, SMALL));
        assertTrue(ends.isEmpty());
        assertTrue(portal.sync(SOURCE, destination, CENTER, SMALL));
        assertEquals(new BlockPos(-24, 82, 7), ends.get(1).blueprint().markers().origin());
    }

    @Test
    void suspendedArmClearsTheGroundWithoutMovingTheEntrance() {
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        var destination = flat(80);
        MidnightRiftPortal portal = new MidnightRiftPortal(service, UUID.randomUUID(), MIDNIGHT);
        List<Vec3> outline = List.of(new Vec3(-1, -3, 0), new Vec3(1, 1, 0));
        for (int tick = 0; tick < 11 && ends.isEmpty(); tick++) portal.sync(SOURCE, destination, CENTER, outline);
        assertEquals(62, ends.get(0).blueprint().markers().origin().getY());
        assertEquals(82, ends.get(1).blueprint().markers().origin().getY());
    }

    @Test
    void noSurfaceOrInsufficientBuildHeightKeepsTheEndEffect() {
        for (int top : new int[] {-65, 318}) {
            PortalService service = mock(PortalService.class);
            List<AuthoredPortal> ends = captureEnds(service);
            var destination = flat(top);
            MidnightRiftPortal portal = new MidnightRiftPortal(service, UUID.randomUUID(), MIDNIGHT);
            for (int tick = 0; tick < 11; tick++) assertFalse(portal.sync(SOURCE, destination, CENTER, SMALL));
            assertTrue(ends.isEmpty());
            var ready = flat(90);
            for (int tick = 0; tick < 200; tick++) assertFalse(portal.sync(SOURCE, ready, CENTER, SMALL));
            assertTrue(portal.sync(SOURCE, ready, CENTER, SMALL));
            assertEquals(2, ends.size());
        }
    }

    @Test
    void blockedDestinationRollsBackOnlyTheNewEntrance() {
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        doThrow(new IllegalArgumentException("outside the world")).when(service).createAuthored(
                org.mockito.ArgumentMatchers.startsWith("Midnight rift "), any(), any(), eq(true), any());
        MidnightRiftPortal portal = new MidnightRiftPortal(service, UUID.randomUUID(), MIDNIGHT);
        assertFalse(portal.sync(SOURCE, flat(70), CENTER, SMALL));
        assertEquals(1, ends.size());
        verify(service).remove(ends.get(0).id());
    }

    @Test
    void rejectedLinkRemovesBothEndsAndFallsBackToOrdinaryRift() {
        PortalService service = mock(PortalService.class);
        List<AuthoredPortal> ends = captureEnds(service);
        doThrow(new IllegalArgumentException("link rejected")).when(service).linkAuthored(any(), anyLong(), any(), anyLong());
        MidnightRiftPortal portal = new MidnightRiftPortal(service, UUID.randomUUID(), MIDNIGHT);
        assertFalse(portal.sync(SOURCE, flat(70), CENTER, SMALL));
        assertEquals(2, ends.size());
        for (AuthoredPortal end : ends) verify(service).remove(end.id());
    }

    @Test
    void connectsDiagonalArmsAcrossNegativeBlockBoundaries() {
        Vec3 step = new Vec3(0.1, 0.1, 0.1);
        var cells = MidnightRiftPortal.cells(new Vec3(-0.05, -0.05, -0.05), List.of(step.reverse(), step));
        assertTrue(cells.containsAll(List.of(new BlockPos(-1, -1, -1), new BlockPos(0, -1, -1),
                new BlockPos(0, 0, -1), BlockPos.ZERO)));
    }

    private static MidnightSurface.Destination flat(int top) {
        return new MidnightSurface.Destination(-64, 320, (chunkX, chunkZ) -> (type, localX, localZ) -> top);
    }

    private static List<AuthoredPortal> captureEnds(PortalService service) {
        List<AuthoredPortal> ends = new ArrayList<>();
        when(service.createAuthored(anyString(), eq(AuthoredPortal.Kind.PORTAL), any(), eq(true), eq(PortalEdge.WISPY)))
                .thenAnswer(call -> {
                    PortalBlueprint blueprint = call.getArgument(2);
                    AuthoredPortal end = new AuthoredPortal(UUID.randomUUID(), call.getArgument(0),
                            AuthoredPortal.Kind.PORTAL, blueprint, true, PortalEdge.WISPY, null, null, 1,
                            WorkshopPose.atMarkers(blueprint));
                    ends.add(end);
                    return end;
                });
        return ends;
    }
}
