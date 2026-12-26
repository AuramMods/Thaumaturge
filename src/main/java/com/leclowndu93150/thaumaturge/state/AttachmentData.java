package com.leclowndu93150.thaumaturge.state;

import com.leclowndu93150.thaumaturge.network.transport.PayloadNetwork;
import com.leclowndu93150.thaumaturge.serialization.stream.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.capabilities.RegisterCapabilitiesEvent;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import org.jspecify.annotations.Nullable;

/** Lifecycle, persistence and synchronization for the mod's Forge state capability. */
public final class AttachmentData {
    private static final ResourceLocation CAP_ID = new ResourceLocation("thaumaturge", "state");
    private static final Capability<AttachmentStorage> CAPABILITY = CapabilityManager.get(new CapabilityToken<>() {});
    private static volatile AttachmentRegistry schemas;

    private AttachmentData() {}

    public static void register(IEventBus modBus, AttachmentRegistry registry) {
        schemas = Objects.requireNonNull(registry);
        modBus.addListener(AttachmentData::registerCapability);
        modBus.addListener(AttachmentData::registerSync);
        MinecraftForge.EVENT_BUS.addGenericListener(Entity.class, AttachmentData::attachEntity);
        MinecraftForge.EVENT_BUS.addGenericListener(Level.class, AttachmentData::attachLevel);
        MinecraftForge.EVENT_BUS.addGenericListener(LevelChunk.class, AttachmentData::attachChunk);
        MinecraftForge.EVENT_BUS.addListener(AttachmentData::clonePlayer);
        MinecraftForge.EVENT_BUS.addListener(AttachmentData::login);
        MinecraftForge.EVENT_BUS.addListener(AttachmentData::respawn);
        MinecraftForge.EVENT_BUS.addListener(AttachmentData::dimensionChanged);
        MinecraftForge.EVENT_BUS.addListener(AttachmentData::startTracking);
    }

    static AttachmentRegistry registry() { return Objects.requireNonNull(schemas, "State schemas are not registered"); }

    /** Looks up state for callbacks that can outlive the owner's capabilities. */
    public static LazyOptional<AttachmentStorage> findStorage(ICapabilityProvider owner) {
        return owner.getCapability(CAPABILITY);
    }

    public static AttachmentStorage storage(Object owner) {
        AttachmentStorage attachments = storageOrNull(owner);
        if (attachments == null) throw new IllegalStateException("Thaumaturge state capability is missing on " + owner);
        return attachments;
    }

    /** Null once the owner is gone. A creature that turns into another one is removed before its death event fires. */
    private static @Nullable AttachmentStorage storageOrNull(Object owner) {
        // Mods can invalidate a dying player's Forge capabilities while that player still joins, ticks or renders.
        if (owner instanceof PlayerAccess player) {
            AttachmentStorage attachments = player.thaumaturge$getAttachments();
            if (attachments != null) return attachments;
        }
        if (!(owner instanceof ICapabilityProvider provider)) {
            throw new IllegalArgumentException("Not a Forge capability owner: " + owner);
        }
        return findStorage(provider).orElse(null);
    }

    /** Forge drops an entity's capabilities when it is removed, but events and explosions can still name it. */
    private static boolean isGone(Object owner) {
        return owner instanceof Entity entity && entity.isRemoved() && storageOrNull(entity) == null;
    }

    /** A removed entity reads as the default. */
    public static <T> T get(Object owner, AttachmentKey<T> key) {
        return isGone(owner) ? key.createDefault() : storage(owner).get(key);
    }

    public static <T> @Nullable T getExistingDataOrNull(Object owner, AttachmentKey<T> key) {
        AttachmentStorage attachments = storageOrNull(owner);
        return attachments == null ? null : attachments.getExisting(key);
    }

    public static boolean has(Object owner, AttachmentKey<?> key) {
        AttachmentStorage attachments = storageOrNull(owner);
        return attachments != null && attachments.has(key);
    }

    /** Writes to a removed entity are dropped. A live owner without the capability is still an error. */
    public static <T> @Nullable T set(Object owner, AttachmentKey<T> key, T value) {
        if (isGone(owner)) return null;
        T previous = storage(owner).set(key, value);
        sync(owner, key);
        return previous;
    }

    public static <T> @Nullable T remove(Object owner, AttachmentKey<T> key) {
        if (isGone(owner)) return null;
        T previous = storage(owner).remove(key);
        sync(owner, key);
        return previous;
    }

    public static <T> void sync(Object owner, AttachmentKey<T> key) {
        if (key.syncCodec() == null || !(owner instanceof Entity entity) || entity.level().isClientSide) return;
        AttachmentSyncPayload payload = syncPayload(entity, key);
        if (key.ownerOnly()) {
            if (entity instanceof ServerPlayer player) PayloadNetwork.sendToPlayer(player, payload);
        } else {
            PayloadNetwork.sendToPlayersTrackingEntityAndSelf(entity, payload);
        }
    }

    private static void registerCapability(RegisterCapabilitiesEvent event) { event.register(AttachmentStorage.class); }

    private static void registerSync(FMLCommonSetupEvent event) {
        PayloadNetwork.registrar().playToClient(AttachmentSyncPayload.TYPE, AttachmentSyncPayload.STREAM_CODEC,
                (payload, context) -> ClientAttachmentState.apply(payload));
    }

    private static void attachEntity(AttachCapabilitiesEvent<Entity> event) {
        Entity owner = event.getObject();
        AttachmentStorage attachments = attach(event, () -> owner.level().registryAccess(), () -> {});
        if (owner instanceof PlayerAccess player) player.thaumaturge$setAttachments(attachments);
    }

    private static void attachLevel(AttachCapabilitiesEvent<Level> event) {
        attach(event, event.getObject()::registryAccess, () -> {});
    }

    static void attachChunk(AttachCapabilitiesEvent<LevelChunk> event) {
        LevelChunk owner = event.getObject();
        attach(event, () -> owner.getLevel().registryAccess(), () -> owner.setUnsaved(true));
    }

    private static AttachmentStorage attach(
            AttachCapabilitiesEvent<?> event, Supplier<RegistryAccess> registries, Runnable changed) {
        var attachments = new AttachmentStorage(registry(), registries, changed);
        var provider = new AttachmentCapabilityProvider(CAPABILITY, attachments);
        event.addCapability(CAP_ID, provider);
        event.addListener(provider::invalidate);
        return attachments;
    }

    private static void clonePlayer(PlayerEvent.Clone event) {
        storage(event.getOriginal()).copyPersistentTo(storage(event.getEntity()), event.isWasDeath());
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) { syncSelf(event); }
    private static void respawn(PlayerEvent.PlayerRespawnEvent event) { syncSelf(event); }
    private static void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) { syncSelf(event); }

    private static void syncSelf(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncPresent(player, player);
    }

    private static void startTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player) syncPresent(event.getTarget(), player);
    }

    private static void syncPresent(Entity owner, ServerPlayer recipient) {
        AttachmentStorage attachments = storageOrNull(owner);
        if (attachments == null) return; // A mob discarded while it joins the level is still tracked.
        for (AttachmentKey<?> key : attachments.presentKeys()) {
            if (key.syncCodec() != null && (!key.ownerOnly() || owner == recipient)) {
                PayloadNetwork.sendToPlayer(recipient, syncPayload(owner, key));
            }
        }
    }

    private static <T> AttachmentSyncPayload syncPayload(Entity owner, AttachmentKey<T> key) {
        T value = storage(owner).getExisting(key);
        if (value == null) return new AttachmentSyncPayload(owner.getId(), key.id(), Optional.empty());
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), owner.level().registryAccess());
        try {
            key.syncCodec().encode(buffer, value);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return new AttachmentSyncPayload(owner.getId(), key.id(), Optional.of(bytes));
        } finally {
            buffer.release();
        }
    }

    public interface PlayerAccess {
        @Nullable AttachmentStorage thaumaturge$getAttachments();

        void thaumaturge$setAttachments(AttachmentStorage storage);
    }
}
