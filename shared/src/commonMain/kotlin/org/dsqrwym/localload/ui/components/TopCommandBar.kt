package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.composefluent.ExperimentalFluentApi
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.FlyoutPlacement
import io.github.composefluent.component.Icon
import io.github.composefluent.component.MenuFlyoutContainer
import io.github.composefluent.component.MenuFlyoutItem
import io.github.composefluent.component.SegmentedButton
import io.github.composefluent.component.SegmentedControl
import io.github.composefluent.component.SubtleButton
import io.github.composefluent.component.TeachingTipContainer
import io.github.composefluent.component.Text
import io.github.composefluent.component.TooltipBox
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.BranchCompare
import io.github.composefluent.icons.regular.Checkmark
import io.github.composefluent.icons.regular.DarkTheme
import io.github.composefluent.icons.regular.Document
import io.github.composefluent.icons.regular.Gauge
import io.github.composefluent.icons.regular.History
import io.github.composefluent.icons.regular.Info
import io.github.composefluent.icons.regular.LocalLanguage
import io.github.composefluent.icons.regular.WeatherMoon
import io.github.composefluent.icons.regular.WeatherSunny
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.app_subtitle
import org.dsqrwym.localload.shared.resources.app_title
import org.dsqrwym.localload.shared.resources.guide_body
import org.dsqrwym.localload.shared.resources.guide_title
import org.dsqrwym.localload.shared.resources.hint_engine_prefix
import org.dsqrwym.localload.shared.resources.language_en
import org.dsqrwym.localload.shared.resources.language_es
import org.dsqrwym.localload.shared.resources.language_label
import org.dsqrwym.localload.shared.resources.language_system
import org.dsqrwym.localload.shared.resources.language_zh
import org.dsqrwym.localload.shared.resources.tab_compare
import org.dsqrwym.localload.shared.resources.tab_history
import org.dsqrwym.localload.shared.resources.tab_report
import org.dsqrwym.localload.shared.resources.tab_runner
import org.dsqrwym.localload.shared.resources.theme_dark
import org.dsqrwym.localload.shared.resources.theme_label
import org.dsqrwym.localload.shared.resources.theme_light
import org.dsqrwym.localload.shared.resources.theme_system
import org.dsqrwym.localload.shared.resources.tooltip_language
import org.dsqrwym.localload.shared.resources.tooltip_quick_guide
import org.dsqrwym.localload.shared.resources.tooltip_theme
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.viewmodel.AppTab
import org.jetbrains.compose.resources.stringResource

@Composable
fun FluentDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(FluentTheme.colors.stroke.divider.default)
    )
}

@OptIn(ExperimentalFluentApi::class, ExperimentalFoundationApi::class)
@Composable
fun FluentTooltip(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        tooltip = {
            Text(
                text = text,
                style = FluentTheme.typography.caption,
            )
        },
        modifier = modifier,
        content = content,
    )
}

@Composable
fun InfoTipIcon(
    text: String,
    modifier: Modifier = Modifier,
) {
    FluentTooltip(text = text, modifier = modifier) {
        Icon(
            imageVector = Icons.Regular.Info,
            contentDescription = text,
            tint = FluentTheme.colors.text.text.tertiary,
            modifier = Modifier.size(14.dp),
        )
    }
}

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
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FluentTheme.colors.background.layer.default)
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
                for ((mode, label, icon) in themeOptions) {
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
                for ((lang, label) in languageOptions) {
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
