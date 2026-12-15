package com.jmreader.android

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.jmreader.android.core.LocalStore
import com.jmreader.android.ui.JMReaderApp

class MainActivity : FragmentActivity() {
    private lateinit var store: LocalStore
    private var isLocked by mutableStateOf(false)
    private var clipboardCode by mutableStateOf<String?>(null)
    private var lastPromptedCode: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        store = LocalStore(applicationContext)
        if (store.settings.value.enableAppLock) {
            isLocked = true
        }

        setContent {
            JMReaderApp(
                store = store,
                detectedClipboardCode = clipboardCode,
                onClearClipboardCode = { clipboardCode = null },
                isLocked = isLocked,
                onUnlockRequest = { authenticateUser() }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        checkClipboardForCode()
    }

    override fun onStop() {
        super.onStop()
        store.flushSave()
        if (store.settings.value.enableAppLock) {
            isLocked = true
        }
    }

    private fun checkClipboardForCode() {
        if (!store.settings.value.clipboardCodeDetect || isLocked) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return
        if (text.length > 32) return
        val match = Regex("""^(?:jm|JM)?(\d{5,8})$""").find(text) ?: return
        val digits = match.groupValues[1]
        if (digits == lastPromptedCode) return
        lastPromptedCode = digits
        clipboardCode = digits
    }

    private fun authenticateUser() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val manager = BiometricManager.from(this)
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            isLocked = false
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    isLocked = false
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁禁漫阅读器")
            .setSubtitle("验证指纹、面容或锁屏密码以继续阅读")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}
