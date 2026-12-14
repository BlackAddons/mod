package org.blackaddons.platform.mixin.gui;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.friends.FriendEntry;
import net.minecraft.resources.Identifier;
import org.blackaddons.platform.ui.skin.GuiSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** 26.4 social screen rows: the glass profile button lights itself, so vanilla's grey hover goes. */
@Mixin(FriendEntry.class)
public abstract class FriendEntryGlassMixin {

    @Unique
    private static final Identifier BLACKADDONS$PROFILE = Identifier.withDefaultNamespace("friends/profile");

    @WrapWithCondition(
        method = "extractWidgetRenderState",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"))
    private boolean blackaddons$profileHover(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, int color) {
        return !GuiSkin.INSTANCE.skins(BLACKADDONS$PROFILE);
    }
}
