package org.blackaddons.platform.mixin.compat.xeno;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.blackaddons.platform.features.impl.visual.fme.FmeBlockRemapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.xeno.client.common.render.chunk.XenoSectionCompiler", remap = false)
public abstract class XenoSectionCompilerMixin {
    @WrapOperation(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/xeno/client/common/render/chunk/XenoSectionCompiler;unpackBlockSection(Lnet/minecraft/world/level/chunk/PalettedContainer;[I[Lnet/minecraft/world/level/block/state/BlockState;[Lnet/minecraft/world/level/block/state/BlockState;)Z"
            ),
            remap = false
    )
    private boolean blackaddons$remapFmeStates(
            PalettedContainer<BlockState> container,
            int[] outIds,
            BlockState[] outStates,
            BlockState[] paletteCache,
            Operation<Boolean> original,
            @Local(argsOnly = true) SectionPos sectionPos,
            @Local(argsOnly = true) RenderSectionRegion region
    ) {
        if (!original.call(container, outIds, outStates, paletteCache)) {
            return false;
        }
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return true;
        }
        int minX = sectionPos.minBlockX();
        int minY = sectionPos.minBlockY();
        int minZ = sectionPos.minBlockZ();
        int idx = 0;
        for (int relY = 0; relY < 16; relY++) {
            int y = minY + relY;
            for (int relZ = 0; relZ < 16; relZ++) {
                int z = minZ + relZ;
                for (int relX = 0; relX < 16; relX++) {
                    outStates[idx] = FmeBlockRemapper.remap(outStates[idx], minX + relX, y, z, region, level);
                    idx++;
                }
            }
        }
        return true;
    }
}