package dev.danzel.paperdroid

import android.content.Context
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Biometric app lock (spec 01 §8.1). Locks on cold start and when the app returns from the
 * background. A short grace period keeps pickers/scanner/custom tabs from re-locking the app
 * on every round trip; the window content is hidden from recents via FLAG_SECURE meanwhile.
 */
class AppLock(private val settings: AppSettings) {
    private val _locked = MutableStateFlow(settings.prefs.value.biometricLock)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()
    private var backgroundedAt = 0L
    private var prompting = false

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                backgroundedAt = SystemClock.elapsedRealtime()
            }

            override fun onStart(owner: LifecycleOwner) {
                if (backgroundedAt != 0L && settings.prefs.value.biometricLock &&
                    SystemClock.elapsedRealtime() - backgroundedAt > GRACE_MS
                ) _locked.value = true
            }
        })
    }

    /** Called when the user turns the lock off; nothing left to unlock. */
    fun disable() { _locked.value = false }

    /** Shows the system prompt if locked. Safe to call repeatedly (onResume). */
    fun prompt(activity: FragmentActivity) {
        if (!_locked.value || prompting) return
        if (!isAvailable(activity)) { _locked.value = false; return } // device lost its credential → don't brick the app
        prompting = true
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                _locked.value = false
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false // stay locked; the lock screen offers a retry button
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(str(R.string.lock_prompt_title))
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build()
        )
    }

    companion object {
        private const val GRACE_MS = 10_000L
        private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        fun isAvailable(context: Context) =
            BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
