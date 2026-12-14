package org.blackaddons.platform.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import org.blackaddons.api.event.EventBus;
import org.blackaddons.api.event.render.TabListVisibilityEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 26.4 moved the tab-list key check out of {@code Hud.extractTabList}, where {@link HudMixin} wraps it on older
 * versions.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayVisibilityMixin {

    /* Optional and a wrap, like HudMixin's: clients that rewrite the HUD must not crash on launch. */
    @WrapOperation(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"),
            require = 0
    )
    private boolean blackaddons$onPlayerListKeyIsDown(KeyMapping keyMapping, Operation<Boolean> original) {
        TabListVisibilityEvent event = new TabListVisibilityEvent(original.call(keyMapping));
        EventBus.INSTANCE.post(event);
        return event.getVisible();
    }
}
