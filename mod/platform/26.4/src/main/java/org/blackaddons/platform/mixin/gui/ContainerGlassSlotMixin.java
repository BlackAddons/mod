package org.blackaddons.platform.mixin.gui;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.blackaddons.platform.ui.skin.ContainerGlass;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The slot parts of {@link ContainerGlassMixin}: highlight, hidden filler and its tooltip. Slots are widgets of the
 * open screen.
 */
@Mixin(SlotWidget.class)
public abstract class ContainerGlassSlotMixin {

    @Shadow
    @Final
    private Slot slot;

    @Unique
    private static @Nullable AbstractContainerScreen<?> blackaddons$screen() {
        return Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> screen ? screen : null;
    }

    @ModifyArg(
        method = "extractSlotHighlight",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite"),
        index = 4)
    private int blackaddons$hideHighlight(int width) {
        AbstractContainerScreen<?> screen = blackaddons$screen();
        return screen != null && ContainerGlass.INSTANCE.skinned(screen) ? 0 : width;
    }

    @ModifyExpressionValue(
        method = "extractWidgetRenderState",
        at = @At(value = "INVOKE",
                 target = "Lnet/minecraft/world/inventory/Slot;getItem()Lnet/minecraft/world/item/ItemStack;",
                 ordinal = 0))
    private ItemStack blackaddons$hideFiller(ItemStack original) {
        AbstractContainerScreen<?> screen = blackaddons$screen();
        return screen != null && ContainerGlass.INSTANCE.hides(screen, slot) ? ItemStack.EMPTY : original;
    }

    @ModifyExpressionValue(
        method = "extractTooltipForNextRenderPass",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/Slot;hasItem()Z"))
    private boolean blackaddons$noFillerTooltip(boolean hasItem) {
        AbstractContainerScreen<?> screen = blackaddons$screen();
        return hasItem && (screen == null || !ContainerGlass.INSTANCE.hides(screen, slot));
    }
}
