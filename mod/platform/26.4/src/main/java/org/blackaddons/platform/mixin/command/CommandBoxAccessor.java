package org.blackaddons.platform.mixin.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CommandBox.class)
public interface CommandBoxAccessor<C> {
    @Accessor("dispatcher")
    CommandDispatcher<C> blackaddons$getDispatcher();
}
