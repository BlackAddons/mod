package org.blackaddons.platform.mixin.font;

import com.mojang.blaze3d.font.GlyphBitmap;
import com.mojang.blaze3d.font.GlyphInfo;
import net.minecraft.client.gui.font.GlyphStitcher;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import org.blackaddons.platform.font.MinecraftGlobalFonts;
import org.blackaddons.platform.font.SmoothGlyphBitmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GlyphStitcher.class)
public abstract class GlyphStitcherMixin {
    @Inject(method = "stitch", at = @At("HEAD"))
    private void blackaddons$rememberGlyphKind(
        GlyphInfo info, GlyphBitmap glyph, CallbackInfoReturnable<BakedSheetGlyph> cir
    ) {
        MinecraftGlobalFonts.setStitchingSmoothGlyph(glyph instanceof SmoothGlyphBitmap);
    }
}
