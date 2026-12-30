package darcy.veterinary.presentation.desktop.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import darcy.veterinary.presentation.desktop.text.Strings

/** What is on the open page, as far as the Pomeranian needs it. Set by each screen, cleared when it is left. */
sealed interface PageFacts {
    /** [waiting] has waited longest of those here; [waitingMinutes] is null when its arrival was not saved. */
    data class Today(val waiting: String?, val waitingMinutes: Long?, val open: Int, val finished: Int) : PageFacts
    data class Pay(val methodChosen: Boolean, val payable: Boolean) : PageFacts

    /** Each of [alerts] is said after the name: see [Strings.allergyAlert] and [Strings.conditionAlert]. */
    data class Pet(val name: String, val alerts: List<String>) : PageFacts
    data class Reports(val unpaid: Int) : PageFacts
}

/** In letters and emoji. A longer name is cut, so that the sentence around it is said whole. */
private const val SAID_NAME = 20

/** A longer warning is only counted: half of it could say something else than the page does. */
private const val SAID_ALERT = 40

/** At most one short sentence about the open page, which only repeats or sums up what is on it. Null: no bubble. */
fun Strings.pomeranianSays(facts: PageFacts?): String? = sentence(facts)?.let {
    // A sentence that ends in a name that was cut gets no full stop after it.
    if (it.endsWith("….")) it.dropLast(1) else it
}

private fun Strings.sentence(facts: PageFacts?): String? = when (facts) {
    null -> null
    is PageFacts.Today -> when {
        facts.waiting != null -> pomeranianWaiting(said(facts.waiting), facts.waitingMinutes?.takeIf { it >= 1 })
        facts.open == 0 && facts.finished > 0 -> pomeranianAllDone
        else -> null
    }
    is PageFacts.Pay -> if (facts.payable) pomeranianPay(facts.methodChosen) else null
    is PageFacts.Pet -> {
        val only = facts.alerts.singleOrNull()
        when {
            facts.alerts.isEmpty() -> null
            only != null && only.length <= SAID_ALERT -> pomeranianAlert(said(facts.name), only.trimEnd('.', ' '))
            else -> pomeranianAlerts(said(facts.name), facts.alerts.size)
        }
    }
    is PageFacts.Reports -> if (facts.unpaid > 0) pomeranianUnpaid(facts.unpaid) else null
}

private fun said(name: String): String =
    if (name.codePointCount(0, name.length) <= SAID_NAME) {
        name
    } else {
        name.substring(0, name.offsetByCodePoints(0, SAID_NAME - 1)).trimEnd(' ', '\u200D') + "…"
    }

/** What the open page says about itself. Each page gets a new one, so nothing carries over to the next. */
internal class PageFactsHolder {
    var facts: PageFacts? by mutableStateOf(null)
}

internal val LocalPageFacts: ProvidableCompositionLocal<PageFactsHolder> = staticCompositionLocalOf { PageFactsHolder() }

/**
 * For a screen to say what is on it, at most once on a page. Give null while it shows that something went wrong.
 * Taken back when the call leaves the screen.
 */
@Composable
internal fun ShowPageFacts(facts: PageFacts?) {
    val holder = LocalPageFacts.current
    SideEffect { holder.facts = facts }
    DisposableEffect(holder) { onDispose { holder.facts = null } }
}
