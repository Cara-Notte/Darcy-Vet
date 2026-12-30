package darcy.veterinary.presentation.desktop.settings

import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.presentation.desktop.components.ChoiceRow
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme

/** The language and the appearance. A choice works at once. */
@Composable
fun AppearanceScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val strings = LocalStrings.current

    SettingsPage(strings.languageTitle, onBack) {
        Text(strings.languageLabel, style = DarcyTheme.pixelType.heading)
        ChoiceRow(AppLanguage.entries, viewModel.settings.language, strings::languageName, viewModel::setLanguage)
        Text(strings.appearanceLabel, style = DarcyTheme.pixelType.heading)
        ChoiceRow(
            AppAppearance.entries, viewModel.settings.appearance, strings::appearanceName, viewModel::setAppearance
        )
        viewModel.message?.let { Text(strings.message(it), color = DarcyTheme.colors.warning) }
    }
}
