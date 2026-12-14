package org.blackaddons.platform.mixin.compat.malilib;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.WindowRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/*
 * malilib builds GUI elements with its own scissor instead of the clamped scissor stack, so one can reach past the
 * window's left or top edge. Vanilla only clamps right and bottom, and the render pass throws on anything outside the
 * window, so a scissor fully off-screen skips its draw and a partial one is clamped.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererScissorMixin {

    /* Coerced because Draw is private and RenderPass lives in a different package per version. */
    @Inject(method = "executeDraw", at = @At("HEAD"), cancellable = true)
    private void blackaddons$skipOffscreenScissor(@Coerce Object draw, @Coerce Object renderPass, CallbackInfo ci) {
        ScreenRectangle s = ((GuiRendererDrawAccessor) draw).blackaddons$getScissorArea();
        if (s == null) return;
        WindowRenderState window = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState;
        if (s.right() <= 0 || s.bottom() <= 0 || s.left() * window.guiScale >= window.width || s.top() * window.guiScale >= window.height) {
            ci.cancel();
        }
    }

    @ModifyVariable(method = {"enableScissor", "tryEnableScissor"}, at = @At("HEAD"), argsOnly = true)
    private ScreenRectangle blackaddons$clampScissor(ScreenRectangle s) {
        if (s.left() >= 0 && s.top() >= 0) return s;
        int left = Math.max(0, s.left());
        int top = Math.max(0, s.top());
        return new ScreenRectangle(left, top, s.right() - left, s.bottom() - top);
    }
}
