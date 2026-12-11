package me.avinas.tempo.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.analytics.AnalyticsCatalog
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.Disclosure
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SettingsPageScaffold
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * The single "Data & diagnostics" surface: optional anonymous app-health reports, and a
 * local diagnostics summary for this device — one card each, both collapsed until opened.
 *
 * The first card renders [AnalyticsCatalog] alongside the live reporting status for this build
 * and user preference. The diagnostics card builds a local-only status report that never
 * leaves the device unless the user taps Share report.
 */
@Composable
fun YourDataScreen(
    onNavigateBack: () -> Unit,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    YourDataContent(
        uiState = uiState,
        onBack = onNavigateBack,
        onRefresh = viewModel::refresh,
    )
}

@Composable
internal fun YourDataContent(
    uiState: DiagnosticsUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = Tempo.colors
    val context = LocalContext.current
    val shareSubject = stringResource(R.string.diagnostics_share_subject)

    SettingsPageScaffold(
        title = stringResource(R.string.settings_data_diagnostics),
        onBack = onBack,
        lead = stringResource(R.string.your_data_intro),
    ) {
        GroupStack {
            Disclosure(
                title = stringResource(R.string.what_we_collect_title),
                description = stringResource(
                    when {
                        !uiState.analyticsConfigured -> R.string.what_we_collect_status_inactive
                        uiState.analyticsEnabled -> R.string.what_we_collect_status_on
                        else -> R.string.what_we_collect_status_off
                    },
                ),
            ) {
                BodyText(stringResource(R.string.what_we_collect_intro))
                Spacer(Modifier.height(10.dp))
                BodyText(stringResource(R.string.what_we_collect_properties), color = c.textTertiary)
                Spacer(Modifier.height(8.dp))

                AnalyticsCatalog.entries.forEachIndexed { index, entry ->
                    if (index > 0) HairlineDivider()
                    Column(Modifier.padding(vertical = 12.dp)) {
                        Text(entry.event, style = TempoType.bodyStrong.copy(fontFamily = FontFamily.Monospace), color = c.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        BodyText(entry.what)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.what_we_collect_fields, entry.properties.joinToString(" · ")),
                            style = TempoType.caption.copy(fontFamily = FontFamily.Monospace),
                            color = c.textTertiary,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.what_we_collect_footer), style = TempoType.caption, color = c.textTertiary)
            }

            Disclosure(
                title = stringResource(R.string.diagnostics_title),
                description = stringResource(R.string.diagnostics_intro),
                onExpand = onRefresh,
            ) {
                val report = uiState.report
                when {
                    uiState.isLoading -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        TempoSpinner()
                    }

                    report == null -> BodyText(stringResource(R.string.diagnostics_failed))

                    else -> {
                        SelectionContainer {
                            Text(
                                text = report,
                                style = TempoType.caption.copy(fontFamily = FontFamily.Monospace, lineHeight = 18.sp),
                                color = c.textSecondary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(TempoShapes.md)
                                    .background(c.surface2)
                                    .padding(14.dp),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SecondaryButton(
                                text = stringResource(R.string.diagnostics_refresh),
                                onClick = onRefresh,
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.isLoading,
                            )
                            PrimaryButton(
                                text = stringResource(R.string.diagnostics_share),
                                onClick = {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, shareSubject)
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    context.startActivity(Intent.createChooser(intent, null))
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
