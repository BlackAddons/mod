package org.blackaddons.core.ui.screen.actions.fields

import org.blackaddons.api.input.InputBinding
import org.blackaddons.api.input.Keys
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.widget.Button
import org.blackaddons.api.ui.widget.InputTarget
import org.blackaddons.api.ui.widget.KeyInput
import org.blackaddons.api.ui.widget.MouseButtonInput
import org.blackaddons.core.ui.screen.actions.actionTr
import org.blackaddons.core.ui.screen.actions.modals.bindingLabel

internal class BindingButton(binding: InputBinding, private val label: (String) -> String) : InputTarget {

    var binding: InputBinding = binding
        private set(value) {
            field = value
            listening = false
        }

    private var listening = false
    private val button = Button("") { listening = true }
    private val unbind = Button(actionTr("shortcut.unbind", "Unbind")) { this.binding = InputBinding.NONE }

    val keyLabel: String
        get() = if (listening) actionTr("shortcut.press_key", "Press a key / click...") else bindingLabel(binding)

    fun render(x: Float, y: Float, w: Float, h: Float, mouseX: Float, mouseY: Float) {
        button.label = label(keyLabel)
        button.render(x, y, w - UNBIND_W - Theme.PADDING_SMALL, h, mouseX, mouseY)
        unbind.render(x + w - UNBIND_W, y, UNBIND_W, h, mouseX, mouseY)
    }

    override val isOverlaying: Boolean get() = listening

    override fun mouseClicked(mouse: MouseButtonInput): Boolean {
        if (unbind.mouseClicked(mouse)) return true
        if (!listening) return button.mouseClicked(mouse)
        binding = InputBinding.mouse(mouse.button)
        return true
    }

    override fun keyPressed(key: KeyInput): Boolean {
        if (!listening) return false
        binding = when (key.code) {
            Keys.ESCAPE, Keys.DELETE, Keys.BACKSPACE -> InputBinding.NONE
            else -> InputBinding.keyboard(key.code)
        }
        return true
    }

    private companion object {
        const val UNBIND_W = 80f
    }
}
