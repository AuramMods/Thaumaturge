package com.leclowndu93150.thaumaturge.client.network;

import com.leclowndu93150.thaumaturge.client.particle.TransformationParticles;
import com.leclowndu93150.thaumaturge.client.space.ClientSpaces;
import com.leclowndu93150.thaumaturge.network.effect.ClientboundSpawnParticlePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import com.leclowndu93150.thaumaturge.network.transport.PayloadContext;

public final class SpawnParticleClientHandler {
    private static final double PARTICLE_RANGE_SQUARED = 32.0 * 32.0;

    private SpawnParticleClientHandler() {}

    public static void handle(ClientboundSpawnParticlePayload payload, PayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Minecraft minecraft = Minecraft.getInstance();
            ClientLevel level = minecraft.level;
            if (level == null) return;
            Vec3 at = ClientSpaces.renderPosition(level, new Vec3(payload.x(), payload.y(), payload.z()));
            // Minimal particles suppress the entire transformation. Force nearby feedback
            // through the same particle engine while keeping vanilla's distance limit.
            boolean force = TransformationParticles.providesFeedback(payload.options().getType())
                    && minecraft.gameRenderer.getMainCamera().getPosition().distanceToSqr(at) <= PARTICLE_RANGE_SQUARED;
            level.addParticle(payload.options(), force, at.x, at.y, at.z, payload.vx(), payload.vy(), payload.vz());
        });
    }
}
