package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** {@code hoveredSlot} for the dev copy tool. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerHoverAccessor {
    @Accessor("hoveredSlot")
    Slot blackaddons$getHoveredSlot();
}
