package com.leclowndu93150.thaumaturge.compat.optics;

import art.arcane.portalforge.api.AuthoredPortal;
import art.arcane.portalforge.api.OpticsPortalsApi;
import art.arcane.portalforge.api.PortalBlueprint;
import art.arcane.portalforge.api.PortalEdge;
import art.arcane.portalforge.api.PortalService;
import art.arcane.portalforge.api.PortalVolume;
import art.arcane.portalforge.api.WorkshopPose;
import com.leclowndu93150.thaumaturge.Thaumaturge;
import com.leclowndu93150.thaumaturge.content.entity.EntityFluxRift;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class MidnightRiftPortal {
    private final PortalService portals;
    private final ResourceKey<Level> midnight;
    private final String entranceName;
    private final String exitName;
    private UUID entrance;
    private UUID exit;
    private PortalBlueprint entranceShape;
    private PortalBlueprint exitShape;
    private MidnightSurface search;
    private Vec3 origin;
    private int size;
    private int seed;

    public MidnightRiftPortal(ServerLevel level, UUID rift) {
        this(OpticsPortalsApi.portals(level.getServer()), rift, ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("midnight", "the_midnight")));
    }

    MidnightRiftPortal(PortalService portals, UUID rift, ResourceKey<Level> midnight) {
        this.portals = portals;
        this.midnight = midnight;
        this.entranceName = "Flux rift " + rift;
        this.exitName = "Midnight rift " + rift;
        for (AuthoredPortal endpoint : portals.authored()) {
            if (entranceName.equals(endpoint.name()))
                entrance = endpoint.id();
            if (exitName.equals(endpoint.name()))
                exit = endpoint.id();
        }
    }

    public boolean tick(ServerLevel level, EntityFluxRift rift) {
        boolean changed = !rift.position().equals(origin) || size != rift.currentSize() || seed != rift.shapeSeed();
        if (!changed && search == null) {
            if (entrance == null)
                return false;
            if (rift.tickCount % 20 != 0 || linked())
                return true;
        }
        if (changed) {
            origin = rift.position();
            size = rift.currentSize();
            seed = rift.shapeSeed();
            search = null;
        }
        ServerLevel destination = level.getServer().getLevel(midnight);
        if (level.dimension().equals(midnight) || destination == null) {
            close();
            return false;
        }
        return sync(level.dimension(), MidnightSurface.Destination.of(destination), origin, rift.outline);
    }

    boolean sync(ResourceKey<Level> source, MidnightSurface.Destination destination, Vec3 position, List<Vec3> outline) {
        try {
            if (search == null) {
                PortalVolume volume = PortalVolume.of(source, cells(position, outline));
                if (entranceShape != null && volume.equals(entranceShape.markers()) && linked())
                    return true;
                entranceShape = new PortalBlueprint(volume, PortalBlueprint.Shape.SMOOTH_VOLUMETRIC, Direction.SOUTH);
                search = new MidnightSurface(volume, BlockPos.containing(position));
            }
            BlockPos target = search.poll(destination);
            if (target == null) {
                removePair();
                return false;
            }
            search = null;
            exitShape = new PortalBlueprint(entranceShape.markers().movedTo(midnight, target), entranceShape.shape(), entranceShape.front());
            if (linked())
                return true;
            removePair();
            AuthoredPortal first = portals.createAuthored(entranceName, AuthoredPortal.Kind.PORTAL, entranceShape, true, PortalEdge.WISPY);
            entrance = first.id();
            AuthoredPortal second = portals.createAuthored(exitName, AuthoredPortal.Kind.PORTAL, exitShape, true, PortalEdge.WISPY);
            exit = second.id();
            portals.linkAuthored(entrance, first.revision(), exit, second.revision());
            return true;
        } catch (IllegalArgumentException invalid) {
            close();
            Thaumaturge.LOGGER.warn("Cannot open {} at {}: {}", entranceName, position, invalid.getMessage());
            return false;
        }
    }

    private boolean linked() {
        return entrance != null && exit != null && matches(entrance, exit, entranceShape) && matches(exit, entrance, exitShape);
    }

    private boolean matches(UUID id, UUID peer, PortalBlueprint blueprint) {
        AuthoredPortal endpoint = portals.findAuthored(id).orElse(null);
        return endpoint != null && endpoint.traversal() && peer.equals(endpoint.peer()) && blueprint.equals(endpoint.blueprint()) && WorkshopPose.atMarkers(blueprint).equals(endpoint.pose());
    }

    public void close() {
        search = null;
        removePair();
    }

    private void removePair() {
        if (entrance != null)
            portals.remove(entrance);
        if (exit != null)
            portals.remove(exit);
        entrance = null;
        exit = null;
    }

    static Set<BlockPos> cells(Vec3 position, List<Vec3> outline) {
        Set<BlockPos> cells = new HashSet<>();
        BlockPos center = BlockPos.containing(position);
        cells.add(center);
        cells.add(center.above());
        int middle = outline.size() / 2;
        addArm(cells, position, outline, middle - 1, -1);
        addArm(cells, position, outline, middle, 1);
        return cells;
    }

    private static void addArm(Set<BlockPos> cells, Vec3 position, List<Vec3> outline, int start, int step) {
        BlockPos previous = BlockPos.containing(position);
        for (int index = start; index >= 0 && index < outline.size(); index += step) {
            BlockPos next = BlockPos.containing(position.add(outline.get(index)));
            if (previous.getX() != next.getX())
                cells.add(new BlockPos(next.getX(), previous.getY(), previous.getZ()));
            if (previous.getY() != next.getY())
                cells.add(new BlockPos(next.getX(), next.getY(), previous.getZ()));
            cells.add(next);
            previous = next;
        }
    }
}
