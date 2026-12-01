package com.leclowndu93150.thaumaturge.client.particle;

import com.leclowndu93150.thaumaturge.client.render.TTRenderTypes;
import com.leclowndu93150.thaumaturge.mixin.client.particle.ParticleEngineAccessor;
import com.leclowndu93150.thaumaturge.registry.TTParticles;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.particles.ParticleType;
import net.minecraftforge.registries.RegistryObject;

public final class TransformationParticles {
    private record Layer(
            RegistryObject<? extends ParticleType<?>> particle, ParticleSheet sheet, ParticleSheet.Mode mode) {
        private Layer(RegistryObject<? extends ParticleType<?>> particle, ParticleSheet.Mode mode) {
            this(particle, TTParticleSheets.sheet(particle.getId().getPath()), mode);
        }

        private ParticleRenderType engineLayer() {
            return sheet.layer(mode);
        }
    }

    private static final List<Layer> LAYERS = List.of(
            new Layer(TTParticles.PUFF, ParticleSheet.Mode.TRANSLUCENT),
            new Layer(TTParticles.CURLY_WISP, ParticleSheet.Mode.ADDITIVE),
            new Layer(TTParticles.WISPY_MOTE, ParticleSheet.Mode.ADDITIVE_SOFT),
            new Layer(TTParticles.FLASH, ParticleSheet.Mode.ADDITIVE),
            new Layer(TTParticles.SPARKLE, ParticleSheet.Mode.ADDITIVE));
    private static final Set<ParticleSheet> SHEETS =
            LAYERS.stream().map(Layer::sheet).collect(Collectors.toUnmodifiableSet());

    private TransformationParticles() {}

    public static boolean providesFeedback(ParticleType<?> type) {
        return LAYERS.stream().anyMatch(layer -> layer.particle().get() == type);
    }

    static boolean rendersAfterLevel(ParticleSheet sheet) {
        return SHEETS.contains(sheet);
    }

    public static void renderAfterLevel(
            ParticleEngine engine, MultiBufferSource.BufferSource buffers, Camera camera, float partialTick) {
        var queues = ((ParticleEngineAccessor) engine).thaumaturge$particles();
        for (Layer layer : LAYERS) {
            var particles = queues.get(layer.engineLayer());
            if (particles == null || particles.isEmpty()) continue;
            var type = TTRenderTypes.unlitParticle(layer.sheet().texture(), layer.mode().additive);
            var buffer = buffers.getBuffer(type);
            for (var particle : particles) {
                if (particle instanceof TTParticle effect && effect.isAlive()) {
                    effect.renderAfterLevel(buffer, camera, partialTick);
                }
            }
            buffers.endBatch(type);
        }
    }
}
