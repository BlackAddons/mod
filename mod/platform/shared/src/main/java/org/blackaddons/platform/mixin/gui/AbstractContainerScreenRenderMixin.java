package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.blackaddons.platform.impl.gui.MinecraftContainerOverlays;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hides the vanilla container GUI under a storage overlay. The world background is extracted inside extractContents, so
 * the rest of that call gets cancelled right after. Carried item and tooltip are skipped too. The overlay redraws what
 * it needs. The version-specific half is {@code AbstractContainerScreenHideMixin}.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenRenderMixin {

    @Unique
    private boolean blackaddons$hidden() {
        return MinecraftContainerOverlays.INSTANCE.suppressesVanilla((AbstractContainerScreen<?>) (Object) this);
    }

    @Inject(method = "extractCarriedItem", at = @At("HEAD"), cancellable = true)
    private void blackaddons$hideCarried(CallbackInfo ci) {
        if (blackaddons$hidden()) ci.cancel();
    }

    /**
     * The overlay parks real slots under its grid, possibly outside the chest rect. Vanilla would treat clicks there as
     * outside and drop the item.
     */
    @Inject(method = "hasClickedOutside", at = @At("HEAD"), cancellable = true)
    private void blackaddons$neverOutside(CallbackInfoReturnable<Boolean> cir) {
        if (blackaddons$hidden()) cir.setReturnValue(false);
    }
}
