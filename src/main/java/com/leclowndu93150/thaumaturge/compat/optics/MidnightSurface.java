package com.leclowndu93150.thaumaturge.compat.optics;

import art.arcane.portalforge.api.PortalVolume;
import com.leclowndu93150.thaumaturge.registry.TTTicketTypes;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

final class MidnightSurface {
    private static final int MAX_RADIUS = 10;
    private static final int PADDING = 1;
    private static final int COMFORTABLE_DROP = 2;
    private static final int DROP_PENALTY = 4;
    private final PortalVolume volume;
    private final BlockPos center;
    private final List<BlockPos> footprint;
    private int radius;
    private int waitTicks;
    private int bestScore = Integer.MAX_VALUE;
    private BlockPos best;

    MidnightSurface(PortalVolume volume, BlockPos center) {
        this.volume = volume;
        this.center = center;
        Map<BlockPos, Integer> bottom = new HashMap<>();
        for (BlockPos cell : volume.blocks()) {
            for (int dx = -PADDING; dx <= PADDING; dx++) {
                for (int dz = -PADDING; dz <= PADDING; dz++) {
                    BlockPos column = new BlockPos(cell.getX() + dx, 0, cell.getZ() + dz);
                    bottom.merge(column, cell.getY(), Math::min);
                }
            }
        }
        footprint = bottom.entrySet().stream().map(entry -> entry.getKey().atY(entry.getValue())).toList();
    }

    BlockPos poll(Destination destination) {
        if (waitTicks > 0) {
            waitTicks--;
            return null;
        }
        Heights terrain = loadRing(destination);
        if (terrain == null) {
            waitTicks = 4;
            return null;
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) == radius) {
                    consider(terrain, dx, dz, destination.minY(), destination.ceiling());
                }
            }
        }
        if (best != null && (bestScore <= radius + 1 || radius == MAX_RADIUS))
            return best;
        if (radius == MAX_RADIUS) {
            radius = 0;
            waitTicks = 200;
        } else {
            radius++;
        }
        return null;
    }

    private Heights loadRing(Destination destination) {
        int margin = radius + PADDING;
        int minX = (volume.origin().getX() - margin) >> 4;
        int minZ = (volume.origin().getZ() - margin) >> 4;
        int maxX = (volume.farCorner().getX() + margin) >> 4;
        int maxZ = (volume.farCorner().getZ() + margin) >> 4;
        Heights[][] chunks = new Heights[maxX - minX + 1][maxZ - minZ + 1];
        boolean ready = true;
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                Heights chunk = destination.request().apply(chunkX, chunkZ);
                if (chunk == null)
                    ready = false;
                chunks[chunkX - minX][chunkZ - minZ] = chunk;
            }
        }
        if (!ready)
            return null;
        return (type, blockX, blockZ) -> chunks[(blockX >> 4) - minX][(blockZ >> 4) - minZ].height(type, blockX & 15, blockZ & 15);
    }

    private void consider(Heights terrain, int dx, int dz, int minY, int ceiling) {
        int shift = minY - volume.origin().getY();
        for (BlockPos cell : footprint) {
            int top = terrain.height(Heightmap.Types.WORLD_SURFACE, cell.getX() + dx, cell.getZ() + dz);
            shift = Math.max(shift, top + 1 + PADDING - cell.getY());
        }
        if (volume.farCorner().getY() + shift + PADDING >= ceiling)
            return;
        int floor = ceiling;
        for (int offsetX = -1; offsetX <= 1; offsetX++) {
            for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                floor = Math.min(floor, terrain.height(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + dx + offsetX, center.getZ() + dz + offsetZ));
            }
        }
        if (floor < minY)
            return;
        int drop = center.getY() + shift - (floor + 1);
        int score = Math.abs(dx) + Math.abs(dz) + DROP_PENALTY * Math.max(0, drop - COMFORTABLE_DROP);
        if (score < bestScore) {
            bestScore = score;
            best = volume.origin().offset(dx, shift, dz);
        }
    }

    @FunctionalInterface
    interface Heights {
        int height(Heightmap.Types type, int blockX, int blockZ);
    }

    record Destination(int minY, int ceiling, BiFunction<Integer, Integer, Heights> request) {
        static Destination of(ServerLevel level) {
            var source = level.getChunkSource();
            return new Destination(level.getMinY(), level.getMaxY() + 1, (chunkX, chunkZ) -> {
                LevelChunk chunk = source.getChunkNow(chunkX, chunkZ);
                if (chunk != null)
                    return chunk::getHeight;
                ChunkPos pos = new ChunkPos(chunkX, chunkZ);
                source.addTicketWithRadius(TTTicketTypes.MIDNIGHT_SURFACE.get(), pos, 0);
                return null;
            });
        }
    }
}
