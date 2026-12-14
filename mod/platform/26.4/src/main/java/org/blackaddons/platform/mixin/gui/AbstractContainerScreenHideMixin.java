package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.blackaddons.platform.impl.gui.MinecraftContainerOverlays;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The version-specific half of {@link AbstractContainerScreenRenderMixin}: cancels the rest of extractContents after
 * the world background. Slot widgets draw their own tooltips, so that goes too; the hovered slot is read from the
 * mouse.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenHideMixin {

    @Inject(
        method = "extractContents",
        at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                 target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"),
        cancellable = true)
    private void blackaddons$hideContents(CallbackInfo ci) {
        if (MinecraftContainerOverlays.INSTANCE.suppressesVanilla((AbstractContainerScreen<?>) (Object) this)) ci.cancel();
    }
}
