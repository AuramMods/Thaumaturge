package com.leclowndu93150.thaumaturge.api.research.scan;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** A successful server-side scan of a living subject, including repeat examinations of a rescannable subject. */
public final class ScanExaminedEvent extends Event {
    private final ServerPlayer player;
    private final ScanTarget target;

    public ScanExaminedEvent(ServerPlayer player, ScanTarget target) {
        this.player = player;
        this.target = target;
    }

    public ServerPlayer player() {
        return player;
    }

    public ScanTarget target() {
        return target;
    }
}
