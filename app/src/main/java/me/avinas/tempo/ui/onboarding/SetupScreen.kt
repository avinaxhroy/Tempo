package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.permissions.isNotificationListenerEnabled
import me.avinas.tempo.ui.permissions.openAppDetailsSettings
import me.avinas.tempo.ui.permissions.openNotificationListenerSettings
import me.avinas.tempo.utils.OemBackgroundHelper

/** Which of the two system settings the setup page is asking for right now. */
enum class SetupStep { Notifications, Background }

/** What went wrong on the last trip to system Settings, shown as one [Notice] above the checklist. */
enum class SetupProblem { NotificationsStillOff, BackgroundStillOff, BatterySettingsUnavailable }

/**
 * Step 2 of 3: notification access and background running as one checklist. The page stays
 * put while the user goes to Settings and back; each row reads its real state on resume, the
 * current row's preview shows what Android will display, and the button always names the
 * next thing to switch on. Granting notification access moves the flow on to [SetupStep.Background]
 * on the same page; if it was skipped, its row keeps a "Turn on" button so it isn't forgotten.
 */
@Composable
fun SetupScreen(
    step: SetupStep,
    onNotificationsGranted: () -> Unit,
    onSkipNotifications: () -> Unit,
    onBackgroundAllowed: () -> Unit,
    onSkipBackground: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    var notificationsOn by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var backgroundAllowed by remember { mutableStateOf(isBatteryOptimizationDisabled(context)) }
    var openedNotificationSettings by rememberSaveable { mutableStateOf(false) }
    var openedBatterySettings by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<SetupProblem?>(null) }

    val currentStep by rememberUpdatedState(step)
    val granted by rememberUpdatedState(onNotificationsGranted)
    val allowed by rememberUpdatedState(onBackgroundAllowed)

    LaunchedEffect(step) {
        when {
            step == SetupStep.Notifications && isNotificationListenerEnabled(context) -> granted()
            step == SetupStep.Background && isBatteryOptimizationDisabled(context) -> allowed()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            notificationsOn = isNotificationListenerEnabled(context)
            backgroundAllowed = isBatteryOptimizationDisabled(context)
            when (currentStep) {
                SetupStep.Notifications -> when {
                    notificationsOn -> { problem = null; granted() }
                    openedNotificationSettings -> problem = SetupProblem.NotificationsStillOff
                }
                SetupStep.Background -> when {
                    backgroundAllowed -> { problem = null; allowed() }
                    openedBatterySettings && problem != SetupProblem.BatterySettingsUnavailable -> problem = SetupProblem.BackgroundStillOff
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openNotifications = {
        openedNotificationSettings = true
        openNotificationListenerSettings(context)
    }

    SetupContent(
        step = step,
        notificationsOn = notificationsOn,
        backgroundAllowed = backgroundAllowed,
        problem = problem?.takeIf { (it == SetupProblem.NotificationsStillOff) == (step == SetupStep.Notifications) },
        onBack = onBack,
        onPrimary = {
            when (step) {
                SetupStep.Notifications -> openNotifications()
                SetupStep.Background -> {
                    openedBatterySettings = true
                    if (!requestBatteryOptimizationExemption(context)) problem = SetupProblem.BatterySettingsUnavailable
                }
            }
        },
        onSecondary = if (step == SetupStep.Notifications) onSkipNotifications else onSkipBackground,
        onTurnOnNotifications = openNotifications,
        onFixProblem = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            when (problem) {
                SetupProblem.NotificationsStillOff -> openAppDetailsSettings(context)
                SetupProblem.BackgroundStillOff, SetupProblem.BatterySettingsUnavailable -> {
                    openedBatterySettings = true
                    val opened = OemBackgroundHelper.openOemBatterySettings(context) || OemBackgroundHelper.openAppBatterySettings(context)
                    if (!opened) problem = SetupProblem.BatterySettingsUnavailable
                }
                null -> Unit
            }
        },
    )
}

/** Stateless setup page, so every state can be rendered in a screenshot test. */
@Composable
fun SetupContent(
    step: SetupStep,
    notificationsOn: Boolean,
    backgroundAllowed: Boolean,
    problem: SetupProblem?,
    onBack: () -> Unit,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    onTurnOnNotifications: () -> Unit,
    onFixProblem: () -> Unit,
) {
    val onNotifications = step == SetupStep.Notifications
    OnboardingPage(
        step = 2,
        stage = {
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(tween(460, delayMillis = 60, easing = EmphasizedDecelerate)) { dir * it / 3 } + fadeIn(tween(260, delayMillis = 60))) togetherWith
                        (slideOutHorizontally(tween(200, easing = EmphasizedAccelerate)) { -dir * it / 4 } + fadeOut(tween(160)))
                },
                label = "setupPreview",
            ) { shown ->
                MockupStage(onClick = null) {
                    if (shown == SetupStep.Notifications) NotificationAccessMockup() else BatteryUsageMockup()
                }
            }
        },
        headline = serifHeadline(stringResource(R.string.onb_setup_headline), stringResource(R.string.onb_setup_serif)),
        lead = stringResource(if (onNotifications) R.string.onb_setup_lead_notif else R.string.onb_setup_lead_battery),
        onBack = onBack,
        primaryLabel = stringResource(if (onNotifications) R.string.onb_setup_notif_cta else R.string.onb_setup_battery_cta),
        onPrimary = onPrimary,
        secondaryLabel = stringResource(if (onNotifications) R.string.onb_later else R.string.onb_skip_for_now),
        onSecondary = onSecondary,
    ) {
        var shownProblem by remember { mutableStateOf(problem) }
        if (problem != null) shownProblem = problem
        AnimatedVisibility(
            visible = problem != null,
            enter = expandVertically(tween(360, easing = EmphasizedDecelerate)) + fadeIn(tween(240, delayMillis = 80)),
            exit = shrinkVertically(tween(240, easing = EmphasizedAccelerate)) + fadeOut(tween(140)),
        ) {
            Column {
                shownProblem?.let { SetupProblemNotice(it, onFixProblem) }
                Spacer(Modifier.height(12.dp))
            }
        }
        Reveal(3) {
            RowGroup {
                val notificationState = when {
                    notificationsOn -> MarkerState.Done
                    onNotifications -> MarkerState.Current
                    else -> MarkerState.Missed
                }
                Divider(indent = 60.dp)
                SettingsRow(
                    title = stringResource(R.string.onb_setup_notif_title),
                    subtitle = stringResource(if (notificationState == MarkerState.Missed) R.string.onb_setup_notif_off_desc else R.string.onb_setup_notif_desc),
                    leading = { StepMarker(1, notificationState) },
                    value = if (notificationState == MarkerState.Done) stringResource(R.string.onb_status_on) else null,
                    showChevron = notificationState == MarkerState.Missed,
                    onClick = if (notificationState == MarkerState.Missed) onTurnOnNotifications else null,
                )
                val backgroundState = when {
                    backgroundAllowed -> MarkerState.Done
                    !onNotifications -> MarkerState.Current
                    else -> MarkerState.Waiting
                }
                Divider(indent = 60.dp)
                SettingsRow(
                    title = stringResource(R.string.onb_setup_battery_title),
                    subtitle = stringResource(R.string.onb_setup_battery_desc),
                    leading = { StepMarker(2, backgroundState) },
                    value = if (backgroundState == MarkerState.Done) stringResource(R.string.onb_status_allowed) else null,
                    showChevron = false,
                )
            }
        }
    }
}

@Composable
private fun SetupProblemNotice(problem: SetupProblem, onFix: () -> Unit) {
    when (problem) {
        SetupProblem.NotificationsStillOff -> Notice(
            title = stringResource(R.string.perm_not_granted_title),
            text = stringResource(R.string.perm_not_granted_body),
            icon = Icons.Rounded.WarningAmber,
            tone = NoticeTone.Warning,
            actionLabel = stringResource(R.string.perm_open_app_info),
            onAction = onFix,
        )
        SetupProblem.BackgroundStillOff, SetupProblem.BatterySettingsUnavailable -> Notice(
            title = stringResource(R.string.battery_not_granted_title),
            text = stringResource(if (problem == SetupProblem.BackgroundStillOff) R.string.battery_not_granted_body else R.string.battery_open_settings_failed),
            icon = Icons.Rounded.WarningAmber,
            tone = NoticeTone.Warning,
            actionLabel = stringResource(R.string.battery_open_settings),
            onAction = onFix,
        )
    }
}
