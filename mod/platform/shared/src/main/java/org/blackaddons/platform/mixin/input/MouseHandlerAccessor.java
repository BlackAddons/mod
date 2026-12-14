package org.blackaddons.platform.mixin.input;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 26.4 made the cursor position private. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
    @Accessor("xpos")
    double blackaddons$getXpos();

    @Accessor("ypos")
    double blackaddons$getYpos();
}
