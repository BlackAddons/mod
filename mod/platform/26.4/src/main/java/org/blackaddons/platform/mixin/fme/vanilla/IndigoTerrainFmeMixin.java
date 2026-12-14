package org.blackaddons.platform.mixin.fme.vanilla;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import org.blackaddons.platform.features.impl.visual.fme.FmeIndigoQuads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Indigo 10's terrain renderer overrides {@code transform} without the base tint step that
 * {@link IndigoBlockRendererMixin} hooks, and writes the tint straight into vanilla's quad instance.
 */
@Pseudo
@Mixin(targets = "net.fabricmc.fabric.impl.client.indigo.renderer.render.TerrainAltModelBlockRendererImpl", remap = false)
public abstract class IndigoTerrainFmeMixin {

    @Inject(
            method = "transform",
            at = @At(value = "INVOKE", target = "Lnet/fabricmc/fabric/impl/client/indigo/renderer/render/TerrainAltModelBlockRendererImpl;fillQuadInstance(Lnet/fabricmc/fabric/impl/client/indigo/renderer/mesh/MutableQuadViewImpl;ZZZ)V"),
            remap = false
    )
    private void blackaddons$retextureFmeQuad(MutableQuadView quad, CallbackInfoReturnable<Boolean> cir) {
        ((FmeIndigoQuads) this).blackaddons$retexture(quad);
    }

    @ModifyArg(
            method = "fillQuadInstance",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/QuadInstance;setColor(I)V"),
            remap = false
    )
    private int blackaddons$applyFmeTint(int color) {
        return ((FmeIndigoQuads) this).blackaddons$tint(color);
    }
}
