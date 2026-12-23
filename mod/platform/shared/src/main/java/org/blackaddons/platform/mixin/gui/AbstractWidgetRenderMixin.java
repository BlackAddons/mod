package org.blackaddons.platform.mixin.gui;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import org.blackaddons.platform.impl.gui.ForeignWidgets;
import org.blackaddons.platform.impl.gui.PauseDisconnect;
import org.blackaddons.platform.impl.gui.TitleMenu;
import org.blackaddons.platform.impl.gui.TitleQuickToggles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// After the hover flag is set, so our own drawing can still read it. Skips vanilla's look and tooltip.
@Mixin(AbstractWidget.class)
public abstract class AbstractWidgetRenderMixin {

    @Inject(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractWidget;extractWidgetRenderState"),
            cancellable = true
    )
    private void blackaddons$restyled(CallbackInfo ci, @Local(argsOnly = true) GuiGraphicsExtractor graphics) {
        AbstractWidget widget = (AbstractWidget) (Object) this;
        if (TitleMenu.owns(widget) || TitleQuickToggles.owns(widget) || PauseDisconnect.owns(widget)) ci.cancel();
        else ForeignWidgets.beginArt(widget, graphics);
    }

    @Inject(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/AbstractWidget;extractWidgetRenderState",
                    shift = At.Shift.AFTER
            )
    )
    private void blackaddons$restyledEnd(CallbackInfo ci, @Local(argsOnly = true) GuiGraphicsExtractor graphics) {
        ForeignWidgets.endArt((AbstractWidget) (Object) this, graphics);
    }
}
