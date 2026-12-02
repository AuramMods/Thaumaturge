package com.leclowndu93150.thaumaturge.mixin.server.level;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ServerChunkCache.class)
public interface ServerChunkCacheInvoker {
    @Invoker("getVisibleChunkIfPresent")
    @Nullable ChunkHolder thaumaturge$getVisibleChunkIfPresent(long pos);
}
