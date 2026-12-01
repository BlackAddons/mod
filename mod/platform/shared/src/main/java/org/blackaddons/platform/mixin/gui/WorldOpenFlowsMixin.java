package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.blackaddons.api.event.EventBus;
import org.blackaddons.api.event.render.ExperimentalWorldWarningEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldOpenFlows.class)
public class WorldOpenFlowsMixin {

    @Inject(method = "askForBackup", at = @At("HEAD"), cancellable = true)
    private void blackaddons$skipExperimentalBackup(LevelStorageSource.LevelStorageAccess levelAccess, boolean oldCustomized, Runnable proceedCallback, Runnable cancelCallback, CallbackInfo ci) {
        // Old customized worlds can break, i'd rather not.
        if (oldCustomized) return;
        ExperimentalWorldWarningEvent event = new ExperimentalWorldWarningEvent(false);
        EventBus.INSTANCE.post(event);
        if (event.getCancelled()) {
            proceedCallback.run();
            ci.cancel();
        }
    }
}
