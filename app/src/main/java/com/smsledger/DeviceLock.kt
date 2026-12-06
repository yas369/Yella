package com.smsledger

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

internal object DeviceLock {
    private fun prefs(context: Context) = context.getSharedPreferences("device-lock",Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled",false)
    fun set(context: Context,on: Boolean) = prefs(context).edit().putBoolean("enabled",on).commit()
    fun authenticate(host: FragmentActivity, done: (Boolean) -> Unit) {
        val mode = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(host).canAuthenticate(mode) != BiometricManager.BIOMETRIC_SUCCESS) { done(false); return }
        val prompt = BiometricPrompt(host, ContextCompat.getMainExecutor(host), object: BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { done(true) }
            override fun onAuthenticationError(code: Int, message: CharSequence) { done(false) }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Yella").setAllowedAuthenticators(mode).build())
    }
}
