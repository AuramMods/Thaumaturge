package com.leclowndu93150.thaumaturge.client.toast;

import com.leclowndu93150.thaumaturge.TTIds;
import com.leclowndu93150.thaumaturge.api.capability.PlayerResearchAccess;
import com.leclowndu93150.thaumaturge.api.capability.ResearchFlag;
import com.leclowndu93150.thaumaturge.api.research.IResearchEntry;
import com.leclowndu93150.thaumaturge.client.render.research.EntryIconRenderer;
import com.leclowndu93150.thaumaturge.network.ServerboundClearResearchFlagsPayload;
import com.leclowndu93150.thaumaturge.network.transport.PayloadNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TickEvent.ClientTickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

@EventBusSubscriber(modid = TTIds.MODID, value = Dist.CLIENT)
public final class ResearchToastEvents {
    private static final int CHECK_INTERVAL_TICKS = 20;
    private static final int MAX_PENDING_TOASTS = 5;
    private static final List<ResourceLocation> PENDING_TOASTS = new ArrayList<>(MAX_PENDING_TOASTS);
    private static int tickCounter;

    private ResearchToastEvents() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isRemoved() || mc.level == null
                || !ResearchToast.canShow(mc) || ++tickCounter < CHECK_INTERVAL_TICKS) {
            return;
        }
        tickCounter = 0;
        var toasts = mc.getToasts();
        PENDING_TOASTS.removeIf(id -> toasts.getToast(ResearchToast.class, id) == null);
        var knowledge = PlayerResearchAccess.of(mc.player);
        var entries = mc.level.registryAccess().lookup(IResearchEntry.REGISTRY_KEY);
        for (ResourceLocation research : knowledge.knownEntries()) {
            if (!knowledge.hasFlag(research, ResearchFlag.POPUP)) {
                continue;
            }
            if (PENDING_TOASTS.size() < MAX_PENDING_TOASTS && !PENDING_TOASTS.contains(research)) {
                entries.flatMap(lookup -> lookup.get(ResourceKey.create(IResearchEntry.REGISTRY_KEY, research)))
                        .ifPresent(holder -> {
                            toasts.addToast(new ResearchToast(
                                    research,
                                    Component.translatable("gui.thaumaturge.research.complete"),
                                    Component.translatable(holder.value().nameKey()),
                                    EntryIconRenderer.resolveIcon(holder.value(), mc.player.tickCount)));
                            PENDING_TOASTS.add(research);
                        });
            }
            // Consume overflow too, so it cannot refill the queue on the next poll.
            knowledge.removeFlag(research, ResearchFlag.POPUP);
            PayloadNetwork.sendToServer(
                    new ServerboundClearResearchFlagsPayload(research, List.of(ResearchFlag.POPUP)));
        }
    }
}
