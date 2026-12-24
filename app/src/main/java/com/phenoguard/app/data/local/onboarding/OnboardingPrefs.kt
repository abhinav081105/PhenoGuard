package com.phenoguard.app.data.local.onboarding

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class UserRole {
    /** Device belongs to the child — no PIN, no parent surfaces. */
    CHILD,

    /** Parent device; the child has a separate device we pair with a code. */
    PARENT_PAIRED,

    /** Parent device; the child uses THIS device under Child Mode sessions. */
    PARENT_SINGLE_DEVICE
}

sealed interface OnboardingState {
    data object NotDone : OnboardingState
    data class Done(val role: UserRole) : OnboardingState
}

/**
 * Small role/onboarding store. Backed by SharedPreferences (offline-safe build —
 * no DataStore artifact available); API mirrors a DataStore-backed design:
 * a [StateFlow] of [OnboardingState] plus suspend [complete] / [reset].
 *
 * The singleton instance is shared by the routing gate and the survey ViewModel
 * so completion propagates immediately.
 */
class OnboardingPrefs private constructor(context: Context) {

    companion object {
        private const val PREFS = "phenoguard_onboarding"
        private const val ROLE_KEY = "user_role"
        private const val DONE_KEY = "onboarding_complete"

        @Volatile
        private var instance: OnboardingPrefs? = null

        fun get(context: Context): OnboardingPrefs =
            instance ?: synchronized(this) {
                instance ?: OnboardingPrefs(context.applicationContext).also { instance = it }
            }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Starts as null and is filled from disk on a worker thread.
     *
     * The first read of a SharedPreferences file is a synchronous disk hit; on a
     * cold, busy device that alone can exceed the ANR window. The routing gate
     * already renders a neutral canvas for the null state, so resolving the role
     * asynchronously costs nothing and keeps the main thread free.
     */
    private val _onboardingState = MutableStateFlow<OnboardingState?>(null)
    val onboardingState: StateFlow<OnboardingState?> = _onboardingState.asStateFlow()

    init {
        Thread({
            runCatching {
                val resolved = initialState(prefs)
                _onboardingState.value = resolved
            }
        }, "pheno-onboarding-read").apply { isDaemon = true }.start()
    }

    private fun initialState(p: SharedPreferences): OnboardingState? {
        if (!p.getBoolean(DONE_KEY, false)) return OnboardingState.NotDone
        val stored = p.getString(ROLE_KEY, null) ?: return OnboardingState.NotDone
        val role = runCatching { UserRole.valueOf(stored) }.getOrNull() ?: return OnboardingState.NotDone
        return OnboardingState.Done(role)
    }

    suspend fun complete(role: UserRole) {
        withContext(Dispatchers.IO) {
            prefs.edit()
                .putString(ROLE_KEY, role.name)
                .putBoolean(DONE_KEY, true)
                .apply()
        }
        _onboardingState.value = OnboardingState.Done(role)
    }

    /** Forces re-onboarding on the next launch (tie into the profile-wipe path). */
    suspend fun reset() {
        withContext(Dispatchers.IO) {
            prefs.edit()
                .remove(DONE_KEY)
                .remove(ROLE_KEY)
                .apply()
        }
        _onboardingState.value = OnboardingState.NotDone
    }
}