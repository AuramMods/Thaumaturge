package com.leclowndu93150.thaumaturge.mixin.network;

import com.leclowndu93150.thaumaturge.serialization.RegistryContext;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraftforge.network.filters.VanillaPacketFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.BiConsumer;

/** Forge may serialize a recipe packet while deciding whether to split it, before PacketEncoder. */
@Mixin(value = VanillaPacketFilter.class, remap = false)
abstract class ForgeRecipePacketRegistryContextMixin {
    @WrapOperation(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;Ljava/util/List;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/function/BiConsumer;accept(Ljava/lang/Object;Ljava/lang/Object;)V"))
    private void thaumaturge$splitRecipesWithConnectionRegistries(BiConsumer<Packet<?>, List<Object>> consumer,
            Object packet, Object output, Operation<Void> process, @Local(argsOnly = true) ChannelHandlerContext context) {
        if (packet instanceof ClientboundUpdateRecipesPacket) {
            Connection connection = context.pipeline().get(Connection.class);
            if (connection != null && connection.getPacketListener() instanceof ServerGamePacketListenerImpl listener) {
                RegistryContext.withRegistries(listener.getPlayer().serverLevel().registryAccess(),
                        () -> process.call(consumer, packet, output));
                return;
            }
        }
        process.call(consumer, packet, output);
    }
}
