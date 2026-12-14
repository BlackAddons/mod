package org.blackaddons.platform.mixin.gui;

import net.minecraft.client.gui.components.inventory.SlotGroup;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The slot widgets 26.4 hit-tests, so a slot the storage overlay moved can move its widget along. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerSlotGroupsAccessor {
    @Accessor("slotGroups")
    List<SlotGroup> blackaddons$getSlotGroups();
}
