package org.blackaddons.platform.mixin.font;

import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.resources.Identifier;
import org.blackaddons.platform.font.MinecraftGlobalFonts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(GlyphStitcher.class)
public abstract class GlyphStitcherTextureMixin {
    @ModifyArgs(
        method = "stitch",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/font/FontTexture;<init>(Lnet/minecraft/client/renderer/texture/TextureManager;Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/gui/font/GlyphRenderTypes;Z)V"
        )
    )
    private void blackaddons$drawGlyphsInEmitOrder(Args args) {
        String textureName = args.<Identifier>get(1).toString();
        if (!MinecraftGlobalFonts.useLinearSampling(textureName)) return;
        args.set(2, MinecraftGlobalFonts.inEmitOrder(textureName, args.get(2), args.<Boolean>get(3)));
    }
}
