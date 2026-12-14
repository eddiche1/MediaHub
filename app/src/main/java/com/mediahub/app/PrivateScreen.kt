package com.mediahub.app

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// Phone fingerprint (any class) or the phone's PIN/pattern/password.
private const val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

@Composable
fun PrivateScreen(
    items: List<MediaFile>,
    actions: MediaActions,
    onOpen: (List<MediaFile>, Int) -> Unit,
) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity() as? FragmentActivity
    val owner = LocalLifecycleOwner.current

    var unlocked by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }

    // FLAG_SECURE: blocks screenshots / screen recording and hides content in "recent apps"
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // Lock again whenever the app goes to the background
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                unlocked = false
                selected = emptySet()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    fun authenticate() {
        if (activity == null) {
            message = "تعذّر فتح نافذة التحقق"
            return
        }
        val can = BiometricManager.from(ctx).canAuthenticate(AUTHENTICATORS)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            message = "فعّل قفل الشاشة (بصمة أو رمز) من إعدادات الهاتف أولاً"
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(ctx),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    message = null
                    unlocked = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    message = errString.toString()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("القسم الخاص")
            .setSubtitle("أكّد هويتك لفتح الملفات الخاصة")
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        prompt.authenticate(info)
    }

    LaunchedEffect(Unit) { if (!unlocked) authenticate() }

    val selectedItems = remember(selected, items) { items.filter { it.key in selected } }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    if (!unlocked) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("🔒", fontSize = 56.sp)
            Text(
                "القسم الخاص مقفل",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            message?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Button(onClick = { authenticate() }, modifier = Modifier.padding(top = 16.dp)) {
                Text("فتح بالبصمة")
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        HubTopBar(
            title = "القسم الخاص (${items.size})",
            selectionCount = selected.size,
            onClearSelection = { selected = emptySet() },
            selectionActions = {
                TextButton(onClick = {
                    actions.restoreFromPrivate(selectedItems)
                    selected = emptySet()
                }) { Text("استعادة للمعرض") }
                TextButton(onClick = { confirmDelete = true }) { Text("حذف") }
            },
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Text(
                "⚠️ هذه الملفات محفوظة داخل التطبيق فقط. حذف التطبيق أو مسح بياناته سيحذفها نهائياً. " +
                    "استعدها إلى المعرض إن أردت الاحتفاظ بها.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        if (items.isEmpty()) {
            EmptyState("🔐", "لا توجد ملفات خاصة بعد.\nمن المعرض: حدّد ملفات ثم اضغط أيقونة القفل.")
        } else {
            FlatMediaGrid(
                items = items,
                selected = selected,
                onClick = { index ->
                    if (selected.isNotEmpty()) selected = selected.toggled(items[index].key)
                    else onOpen(items, index)
                },
                onLongClick = { f -> selected = selected.toggled(f.key) },
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف نهائي؟") },
            text = { Text("سيتم حذف ${selectedItems.size} ملف خاص نهائياً ولا يمكن استرجاعه.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.deletePrivate(selectedItems)
                    selected = emptySet()
                }) { Text("حذف") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } },
        )
    }
}
