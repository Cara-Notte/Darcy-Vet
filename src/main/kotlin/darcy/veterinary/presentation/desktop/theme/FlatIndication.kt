package darcy.veterinary.presentation.desktop.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import kotlinx.coroutines.launch

internal const val HOVERED = 0.1f
internal const val PRESSED = 0.2f

/**
 * What is under the mouse, or held down, takes on a little of the colour of its text, at once and as a whole.
 * In place of Material's spreading circle. The keyboard has the focus ring.
 */
internal object FlatIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = FlatIndicationNode(interactionSource)

    override fun hashCode(): Int = System.identityHashCode(this)

    override fun equals(other: Any?): Boolean = other === this
}

private class FlatIndicationNode(private val interactions: InteractionSource) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val presses = mutableSetOf<PressInteraction.Press>()
    private val hovers = mutableSetOf<HoverInteraction.Enter>()

    override fun onAttach() {
        coroutineScope.launch {
            interactions.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses += interaction
                    is PressInteraction.Release -> presses -= interaction.press
                    is PressInteraction.Cancel -> presses -= interaction.press
                    is HoverInteraction.Enter -> hovers += interaction
                    is HoverInteraction.Exit -> hovers -= interaction.enter
                    else -> return@collect
                }
                invalidateDraw()
            }
        }
    }

    override fun onDetach() {
        presses.clear()
        hovers.clear()
    }

    override fun ContentDrawScope.draw() {
        val strength = if (presses.isNotEmpty()) PRESSED else if (hovers.isNotEmpty()) HOVERED else 0f
        // Under the text, so that it stays as easy to read.
        if (strength > 0f) drawRect(currentValueOf(LocalContentColor), alpha = strength)
        drawContent()
    }
}
