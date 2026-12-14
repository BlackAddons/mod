package org.blackaddons.platform.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.blackaddons.platform.impl.world.SkyReplacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Near the world's bottom vanilla darkens the fog toward black, which our sky fades into at the horizon. */
@Mixin(FogRenderer.class)
public abstract class FogVoidDarknessMixin {

    /* Only the void-darkness clamp: 26.2 also clamps a divisor here, which the 0 below would turn into infinity. */
    @ModifyExpressionValue(method = "computeFogColor", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(FFF)F"))
    private float blackaddons$noVoidDarknessUnderReplacedSky(float darkness, @Local FogType fogType) {
        return fogType == FogType.ATMOSPHERIC && SkyReplacement.horizon() != null ? 0f : darkness;
    }
}
