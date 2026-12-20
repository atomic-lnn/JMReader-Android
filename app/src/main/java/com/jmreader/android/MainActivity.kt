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

object ClipboardPromptHistory {
    private const val PREFS_NAME = "jmreader_clipboard"
    private const val KEY_LAST_TIMESTAMP = "last_clip_timestamp"
    private const val KEY_LAST_HANDLED_CODE = "last_handled_code"

    fun lastTimestamp(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_TIMESTAMP, -1L)

    fun lastHandledCode(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_HANDLED_CODE, null)

    fun updateTimestamp(context: Context, timestamp: Long) {
        if (timestamp > 0L) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_TIMESTAMP, timestamp)
                .apply()
        }
    }

    fun markHandled(context: Context, code: String, timestamp: Long = -1L) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        editor.putString(KEY_LAST_HANDLED_CODE, code)
        if (timestamp > 0L) {
            editor.putLong(KEY_LAST_TIMESTAMP, timestamp)
        }
        editor.apply()
    }
}

class MainActivity : FragmentActivity() {
    private lateinit var store: LocalStore
    private var isLocked by mutableStateOf(false)
    private var clipboardCode by mutableStateOf<String?>(null)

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
        val desc = cm.primaryClipDescription
        val clipTimestamp = desc?.timestamp ?: -1L
        if (clipTimestamp > 0L && clipTimestamp == ClipboardPromptHistory.lastTimestamp(applicationContext)) {
            return
        }
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: return
        ClipboardPromptHistory.updateTimestamp(applicationContext, clipTimestamp)
        if (text.length > 40) return
        val match = Regex("""(?:^|[^0-9])(?:JM|jm)?(\d{5,8})(?:$|[^0-9])""").find(text) ?: return
        val digits = match.groupValues[1]
        if (digits == ClipboardPromptHistory.lastHandledCode(applicationContext)) return
        ClipboardPromptHistory.markHandled(applicationContext, digits, clipTimestamp)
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
