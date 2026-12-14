package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.blackaddons.platform.ui.skin.ContainerGlass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The parts of container glass every container shares; each applies only to a screen {@link ContainerGlass} painted. */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerGlassMixin {

    @Unique
    private AbstractContainerScreen<?> blackaddons$self() {
        return (AbstractContainerScreen<?>) (Object) this;
    }

    @ModifyArg(
        method = "extractLabels",
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"),
        index = 4)
    private int blackaddons$labelColor(int color) {
        return ContainerGlass.INSTANCE.labelColor(blackaddons$self(), color);
    }
}
