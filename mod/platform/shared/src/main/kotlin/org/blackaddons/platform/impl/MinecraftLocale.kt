package org.blackaddons.platform.impl

import net.minecraft.client.Minecraft
import org.blackaddons.api.host.LocaleHost

object MinecraftLocale : LocaleHost {
    override val current: String
        get() = Minecraft.getInstance().options.languageCode
}
