package me.avinas.tempo.ui.onboarding

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.OnboardingAction
import me.avinas.tempo.data.analytics.OnboardingCompleted
import me.avinas.tempo.data.analytics.OnboardingStepName
import javax.inject.Inject

val Context.dataStore by preferencesDataStore(name = "settings")

enum class OnboardingStep {
    WELCOME,
    HOW_IT_WORKS,
    PRIVACY,
    PERMISSION,
    BATTERY,
    RESTORE,
    COMPLETED,
}

/**
 * The onboarding step machine has no analytics equivalent for COMPLETED — it is the app, not
 * a setup screen — so that step reports nothing.
 */
fun OnboardingStep.toAnalyticsStep(): OnboardingStepName? =
    when (this) {
        OnboardingStep.WELCOME -> OnboardingStepName.WELCOME
        OnboardingStep.HOW_IT_WORKS -> OnboardingStepName.HOW_IT_WORKS
        OnboardingStep.PRIVACY -> OnboardingStepName.PRIVACY
        OnboardingStep.PERMISSION -> OnboardingStepName.PERMISSION
        OnboardingStep.BATTERY -> OnboardingStepName.BATTERY
        OnboardingStep.RESTORE -> OnboardingStepName.RESTORE
        OnboardingStep.COMPLETED -> null
    }

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val tracker: AnalyticsTracker,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    companion object {
        internal const val KEY_CURRENT_STEP = "onboarding_current_step"
        internal const val KEY_SKIPPED_STEPS = "onboarding_skipped_steps"
        internal const val KEY_ONBOARDING_STARTED_AT = "onboarding_started_at"
        internal const val KEY_STEP_STARTED_AT = "onboarding_step_started_at"
    }

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
    private val XIAOMI_GUIDANCE_SHOWN_KEY = booleanPreferencesKey("xiaomi_guidance_shown")

    init {
        val now = System.currentTimeMillis()
        if (!savedStateHandle.contains(KEY_ONBOARDING_STARTED_AT)) {
            savedStateHandle[KEY_ONBOARDING_STARTED_AT] = now
        }
        if (!savedStateHandle.contains(KEY_STEP_STARTED_AT)) {
            savedStateHandle[KEY_STEP_STARTED_AT] = now
        }
        val restoredInitial =
            savedStateHandle.get<String>(KEY_CURRENT_STEP)
                ?.let { name -> runCatching { OnboardingStep.valueOf(name) }.getOrNull() }
                ?.takeIf { it != OnboardingStep.COMPLETED }
                ?: OnboardingStep.WELCOME
        _uiState.value = _uiState.value.copy(currentStep = restoredInitial)

        viewModelScope.launch {
            val onboardingCompleted =
                context.dataStore.data.map { it[ONBOARDING_COMPLETED_KEY] ?: false }.first()
            val xiaomiGuidanceShown =
                context.dataStore.data.map { it[XIAOMI_GUIDANCE_SHOWN_KEY] ?: false }.first()

            val restoredStep =
                savedStateHandle.get<String>(KEY_CURRENT_STEP)
                    ?.let { name -> runCatching { OnboardingStep.valueOf(name) }.getOrNull() }

            val initialStep =
                when {
                    onboardingCompleted -> OnboardingStep.COMPLETED
                    restoredStep != null && restoredStep != OnboardingStep.COMPLETED -> restoredStep
                    else -> OnboardingStep.WELCOME
                }

            savedStateHandle[KEY_CURRENT_STEP] = initialStep.name
            _uiState.value =
                _uiState.value.copy(
                    isLoading = false,
                    isOnboardingCompleted = onboardingCompleted,
                    xiaomiGuidanceShown = xiaomiGuidanceShown,
                    currentStep = initialStep,
                )
        }
    }

    /**
     * Advances or rewinds the onboarding step while persisting progress in [SavedStateHandle]
     * and recording funnel analytics in one place.
     */
    fun goToStep(step: OnboardingStep, action: OnboardingAction) {
        val leaving = _uiState.value.currentStep
        val now = System.currentTimeMillis()
        val stepStartedAt = savedStateHandle.get<Long>(KEY_STEP_STARTED_AT) ?: now

        if (action == OnboardingAction.SKIP) {
            val skipped = savedStateHandle.get<Int>(KEY_SKIPPED_STEPS) ?: 0
            savedStateHandle[KEY_SKIPPED_STEPS] = skipped + 1
        }

        leaving.toAnalyticsStep()?.let { stepName ->
            onStepLeft(
                step = stepName,
                action = action,
                stepMillis = (now - stepStartedAt).coerceAtLeast(0L),
            )
        }

        savedStateHandle[KEY_STEP_STARTED_AT] = now
        savedStateHandle[KEY_CURRENT_STEP] = step.name
        _uiState.value = _uiState.value.copy(currentStep = step)
    }

    /** Marks onboarding complete in DataStore, logs completion, and enters the main app. */
    fun finishOnboarding() {
        val now = System.currentTimeMillis()
        val skippedCount = savedStateHandle.get<Int>(KEY_SKIPPED_STEPS) ?: 0
        val startedAt = savedStateHandle.get<Long>(KEY_ONBOARDING_STARTED_AT) ?: now

        completeOnboarding()
        onOnboardingFinished(
            skippedCount = skippedCount,
            totalMillis = (now - startedAt).coerceAtLeast(0L),
        )
        goToStep(OnboardingStep.COMPLETED, OnboardingAction.NEXT)
        _uiState.value = _uiState.value.copy(isOnboardingCompleted = true)
    }

    /** Re-enters onboarding from Settings -> Replay Onboarding. */
    fun resetToOnboarding() {
        val now = System.currentTimeMillis()
        savedStateHandle[KEY_SKIPPED_STEPS] = 0
        savedStateHandle[KEY_ONBOARDING_STARTED_AT] = now
        savedStateHandle[KEY_STEP_STARTED_AT] = now
        savedStateHandle[KEY_CURRENT_STEP] = OnboardingStep.WELCOME.name
        _uiState.value =
            _uiState.value.copy(
                isOnboardingCompleted = false,
                currentStep = OnboardingStep.WELCOME,
            )
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            context.dataStore.edit { preferences ->
                preferences[ONBOARDING_COMPLETED_KEY] = true
            }
        }
    }

    fun onStepLeft(step: OnboardingStepName, action: OnboardingAction, stepMillis: Long) {
        tracker.track(me.avinas.tempo.data.analytics.OnboardingStep(step = step, action = action, stepMillis = stepMillis))
    }

    fun onOnboardingFinished(skippedCount: Int, totalMillis: Long) {
        tracker.track(OnboardingCompleted(skippedCount = skippedCount, totalMillis = totalMillis))
    }

    fun markXiaomiGuidanceShown() {
        viewModelScope.launch {
            context.dataStore.edit { preferences ->
                preferences[XIAOMI_GUIDANCE_SHOWN_KEY] = true
            }
            _uiState.value = _uiState.value.copy(xiaomiGuidanceShown = true)
        }
    }
}

data class OnboardingUiState(
    val isLoading: Boolean = true,
    val isOnboardingCompleted: Boolean = false,
    val xiaomiGuidanceShown: Boolean = false,
    val currentStep: OnboardingStep = OnboardingStep.WELCOME,
)
