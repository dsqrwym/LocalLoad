package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.*
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.*
import org.dsqrwym.localload.shared.resources.*
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.viewmodel.AppTab
import org.jetbrains.compose.resources.stringResource

@Composable
fun TopCommandBar(
    selectedTab: AppTab,
    engineName: String,
    themeMode: AppThemeMode,
    language: AppLanguage,
    compact: Boolean,
    onSelectTab: (AppTab) -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        if (compact) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppBranding(engineName = engineName)
                    IconPreferenceButtons(
                        themeMode = themeMode,
                        language = language,
                        onThemeChange = onThemeChange,
                        onLanguageChange = onLanguageChange,
                    )
                }
                NavigationTabs(selectedTab = selectedTab, onSelectTab = onSelectTab)
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AppBranding(engineName = engineName)
                NavigationTabs(selectedTab = selectedTab, onSelectTab = onSelectTab)
                IconPreferenceButtons(
                    themeMode = themeMode,
                    language = language,
                    onThemeChange = onThemeChange,
                    onLanguageChange = onLanguageChange,
                )
            }
        }
        FluentDivider()
    }
}

@Composable
private fun IconPreferenceButtons(
    themeMode: AppThemeMode,
    language: AppLanguage,
    onThemeChange: (AppThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
) {
    val themeIcon = when (themeMode) {
        AppThemeMode.SYSTEM -> Icons.Regular.DarkTheme
        AppThemeMode.LIGHT -> Icons.Regular.WeatherSunny
        AppThemeMode.DARK -> Icons.Regular.WeatherMoon
    }

    val themeOptions = listOf(
        Triple(AppThemeMode.SYSTEM, stringResource(Res.string.theme_system), Icons.Regular.DarkTheme),
        Triple(AppThemeMode.LIGHT, stringResource(Res.string.theme_light), Icons.Regular.WeatherSunny),
        Triple(AppThemeMode.DARK, stringResource(Res.string.theme_dark), Icons.Regular.WeatherMoon),
    )

    val languageOptions = listOf(
        AppLanguage.SYSTEM to stringResource(Res.string.language_system),
        AppLanguage.EN to stringResource(Res.string.language_en),
        AppLanguage.ZH to stringResource(Res.string.language_zh),
        AppLanguage.ES to stringResource(Res.string.language_es),
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TeachingTipContainer(
            teachingTip = {
                TeachingTip(
                    title = { Text(stringResource(Res.string.guide_title)) },
                    icon = { Icon(Icons.Regular.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    placement = FlyoutPlacement.BottomAlignedEnd,
                    dismissOnClickOutside = true,
                ) {
                    Text(
                        text = stringResource(Res.string.guide_body),
                        style = FluentTheme.typography.body,
                    )
                }
            },
        ) {
            FluentTooltip(text = stringResource(Res.string.tooltip_quick_guide)) {
                SubtleButton(
                    onClick = { isTeachingTipVisible = !isTeachingTipVisible },
                    iconOnly = true,
                ) {
                    Icon(
                        imageVector = Icons.Regular.Info,
                        contentDescription = stringResource(Res.string.tooltip_quick_guide),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        MenuFlyoutContainer(
            placement = FlyoutPlacement.BottomAlignedEnd,
            flyout = {
                for ([mode, label, icon] in themeOptions) {
                    MenuFlyoutItem(
                        selected = themeMode == mode,
                        onSelectedChanged = {
                            onThemeChange(mode)
                            isFlyoutVisible = false
                        },
                        text = { Text(label) },
                        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailing = if (themeMode == mode) {
                            { Icon(Icons.Regular.Checkmark, contentDescription = null, modifier = Modifier.size(14.dp)) }
                        } else {
                            null
                        },
                    )
                }
            },
        ) {
            FluentTooltip(text = stringResource(Res.string.tooltip_theme)) {
                SubtleButton(
                    onClick = { isFlyoutVisible = !isFlyoutVisible },
                    iconOnly = true,
                    modifier = Modifier.flyoutAnchor(),
                ) {
                    Icon(
                        imageVector = themeIcon,
                        contentDescription = stringResource(Res.string.theme_label),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        MenuFlyoutContainer(
            placement = FlyoutPlacement.BottomAlignedEnd,
            flyout = {
                for ([lang, label] in languageOptions) {
                    MenuFlyoutItem(
                        selected = language == lang,
                        onSelectedChanged = {
                            onLanguageChange(lang)
                            isFlyoutVisible = false
                        },
                        text = { Text(label) },
                        trailing = if (language == lang) {
                            { Icon(Icons.Regular.Checkmark, contentDescription = null, modifier = Modifier.size(14.dp)) }
                        } else {
                            null
                        },
                    )
                }
            },
        ) {
            FluentTooltip(text = stringResource(Res.string.tooltip_language)) {
                SubtleButton(
                    onClick = { isFlyoutVisible = !isFlyoutVisible },
                    iconOnly = true,
                    modifier = Modifier.flyoutAnchor(),
                ) {
                    Icon(
                        imageVector = Icons.Regular.LocalLanguage,
                        contentDescription = stringResource(Res.string.language_label),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppBranding(engineName: String) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.app_title),
                style = FluentTheme.typography.subtitle,
                color = FluentTheme.colors.text.text.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(Res.string.app_subtitle),
                style = FluentTheme.typography.caption,
                color = FluentTheme.colors.text.text.secondary,
            )
        }
        Text(
            text = "${stringResource(Res.string.hint_engine_prefix)} $engineName",
            style = FluentTheme.typography.caption,
            color = FluentTheme.colors.text.accent.primary,
        )
    }
}

@Composable
private fun NavigationTabs(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
) {
    SegmentedControl {
        SegmentedButton(
            checked = selectedTab == AppTab.RUNNER,
            onCheckedChanged = { onSelectTab(AppTab.RUNNER) },
        ) {
            Icon(Icons.Regular.Gauge, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.tab_runner))
        }
        SegmentedButton(
            checked = selectedTab == AppTab.REPORT,
            onCheckedChanged = { onSelectTab(AppTab.REPORT) },
        ) {
            Icon(Icons.Regular.Document, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.tab_report))
        }
        SegmentedButton(
            checked = selectedTab == AppTab.HISTORY,
            onCheckedChanged = { onSelectTab(AppTab.HISTORY) },
        ) {
            Icon(Icons.Regular.History, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.tab_history))
        }
        SegmentedButton(
            checked = selectedTab == AppTab.COMPARE,
            onCheckedChanged = { onSelectTab(AppTab.COMPARE) },
        ) {
            Icon(Icons.Regular.BranchCompare, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.tab_compare))
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun TopCommandBarPreview() {
    LocalLoadPreviewSurface {
        TopCommandBar(
            selectedTab = AppTab.RUNNER,
            engineName = "Netty 4",
            themeMode = AppThemeMode.DARK,
            language = AppLanguage.EN,
            compact = false,
            onSelectTab = {},
            onThemeChange = {},
            onLanguageChange = {},
        )
    }
}
