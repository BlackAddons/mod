package org.blackaddons.platform.mixin.gui;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.realmsclient.gui.screens.RealmsNotificationsScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import org.blackaddons.platform.impl.gui.TitleMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The Realms badges half of {@link TitleScreenMixin}. */
@Mixin(TitleScreen.class)
public abstract class TitleScreenRealmsMixin {

    @WrapWithCondition(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lcom/mojang/realmsclient/gui/screens/RealmsNotificationsScreen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V")
    )
    private boolean blackaddons$realmsBadges(RealmsNotificationsScreen realms, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        return TitleMenu.showVanillaExtras();
    }
}
