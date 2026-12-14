package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The hovered slot for the dev copy tool. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerHoverAccessor {
    @Invoker("getHoveredSlot")
    SlotWidget blackaddons$getHoveredSlot();
}
