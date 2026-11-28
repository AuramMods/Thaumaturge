package com.leclowndu93150.thaumaturge.content.research.scan;

import com.leclowndu93150.thaumaturge.api.research.scan.IScannable;
import com.leclowndu93150.thaumaturge.api.research.scan.ScanKeys;
import com.leclowndu93150.thaumaturge.api.research.scan.ScanTarget;
import com.leclowndu93150.thaumaturge.content.entity.EntityFluxRift;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

final class ScanFluxRift implements IScannable {
    @Override
    public boolean matches(Player player, ScanTarget target) {
        return target.creature() instanceof EntityFluxRift rift && !rift.isCollapsing()
                && player.hasLineOfSight(rift);
    }

    @Override
    public ResourceLocation research(Player player, ScanTarget target) {
        return ScanKeys.entity(target.creature().getType());
    }

    @Override
    public boolean rescannable(Player player, ScanTarget target) {
        return true;
    }
}
