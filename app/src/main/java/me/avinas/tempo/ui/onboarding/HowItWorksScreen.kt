package me.avinas.tempo.ui.onboarding

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.theme.Tempo

/**
 * Step 1 of 3. The scene does the explaining (a notification turns into a play), the headline
 * names it, and four pills answer the privacy questions in a few words each. The one honest
 * caveat (anonymous app-health stats) stays as a small line under them.
 */
@Composable
fun HowItWorksScreen(
    onNext: () -> Unit,
    onBack: () -> Unit,
) {
    OnboardingPage(
        step = 1,
        stage = { NowPlayingScene() },
        headline = serifHeadline(stringResource(R.string.onb_how_headline), stringResource(R.string.onb_how_serif)),
        lead = stringResource(R.string.onb_how_lead),
        onBack = onBack,
        primaryLabel = stringResource(R.string.onb_continue),
        onPrimary = onNext,
    ) {
        Reveal(3) {
            FactPills(
                listOf(
                    Icons.Rounded.NoAccounts to stringResource(R.string.onb_fact_no_account),
                    Icons.Rounded.PhoneAndroid to stringResource(R.string.onb_fact_on_phone),
                    Icons.Rounded.NotificationsOff to stringResource(R.string.onb_fact_ignores),
                    Icons.Rounded.Code to stringResource(R.string.onb_fact_open_source),
                ),
            )
        }
        Spacer(Modifier.height(14.dp))
        Reveal(4) {
            Text(
                stringResource(R.string.onb_how_footnote),
                style = TempoType.caption,
                color = Tempo.colors.textTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }
}
