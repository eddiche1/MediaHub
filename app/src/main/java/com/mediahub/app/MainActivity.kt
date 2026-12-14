package com.mediahub.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

// FragmentActivity (not plain ComponentActivity) is required by BiometricPrompt.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HubTheme {
                // The UI is Arabic, so always lay it out right-to-left
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppRoot()
                    }
                }
            }
        }
    }
}

@Composable
fun HubTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFF7BD4B0))
        else -> lightColorScheme(primary = Color(0xFF1E6B52))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun mediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun computeAccess(ctx: Context): Access {
    fun granted(p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 -> when {
            granted(Manifest.permission.READ_MEDIA_IMAGES) &&
                granted(Manifest.permission.READ_MEDIA_VIDEO) -> Access.FULL
            Build.VERSION.SDK_INT >= 34 &&
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.PARTIAL
            else -> Access.NONE
        }
        else -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.FULL else Access.NONE
    }
}

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val items by vm.items.collectAsStateWithLifecycle()
    val trashed by vm.trashed.collectAsStateWithLifecycle()
    val privateItems by vm.privateItems.collectAsStateWithLifecycle()
    val dup by vm.dup.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(0) }
    var viewer by remember { mutableStateOf<Pair<List<MediaFile>, Int>?>(null) }
    var access by remember { mutableStateOf(computeAccess(ctx)) }

    // ---------- Permissions ----------
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        access = computeAccess(ctx)
        vm.refresh()
    }
    // Re-check when coming back (e.g. from the app settings page)
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                access = computeAccess(ctx)
                vm.refresh()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val requestAccess = { permLauncher.launch(mediaPermissions()) }
    val openSettings = {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
        )
    }

    // ---------- System confirmation dialogs (trash / restore / delete) ----------
    var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val senderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val cb = pending
        pending = null
        cb?.invoke(result.resultCode == Activity.RESULT_OK)
        vm.refresh()
    }
    fun launchSystemRequest(sender: IntentSender, cb: (Boolean) -> Unit) {
        pending = cb
        try {
            senderLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } catch (e: Exception) {
            pending = null
            cb(false)
        }
    }

    val actions = remember(vm) {
        MediaActions(
            trash = { list, cb ->
                if (list.isEmpty()) cb(false)
                else launchSystemRequest(vm.repo.trashSender(list, true), cb)
            },
            restore = { list, cb ->
                if (list.isEmpty()) cb(false)
                else launchSystemRequest(vm.repo.trashSender(list, false), cb)
            },
            deleteForever = { list, cb ->
                if (list.isEmpty()) cb(false)
                else launchSystemRequest(vm.repo.deleteSender(list), cb)
            },
            moveToPrivate = { list, cb ->
                scope.launch {
                    // 1) copy into private storage  2) ask the system to trash the originals
                    val copied = vm.copyToPrivate(list)
                    if (copied.size < list.size) {
                        Toast.makeText(
                            ctx,
                            "تعذّر نسخ ${list.size - copied.size} ملف، ولن يتم نقله",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    if (copied.isEmpty()) {
                        cb(false)
                    } else {
                        launchSystemRequest(vm.repo.trashSender(copied.map { it.first }, true)) { ok ->
                            // User refused the system prompt -> remove the copies we made
                            if (!ok) vm.discardCopies(copied.map { it.second })
                            cb(ok)
                        }
                    }
                }
            },
            restoreFromPrivate = { list -> vm.restoreFromPrivate(list) },
            deletePrivate = { list -> vm.deletePrivate(list) },
        )
    }

    val onOpen: (List<MediaFile>, Int) -> Unit = { list, index ->
        if (list.isNotEmpty()) viewer = list to index
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0, onClick = { tab = 0 },
                        icon = { Icon(Icons.Default.Home, null) }, label = { Text("المعرض") },
                    )
                    NavigationBarItem(
                        selected = tab == 1, onClick = { tab = 1 },
                        icon = { Icon(Icons.Default.List, null) }, label = { Text("المكررات") },
                    )
                    NavigationBarItem(
                        selected = tab == 2, onClick = { tab = 2 },
                        icon = { Icon(Icons.Default.Lock, null) }, label = { Text("خاص") },
                    )
                    NavigationBarItem(
                        selected = tab == 3, onClick = { tab = 3 },
                        icon = { Icon(Icons.Default.Delete, null) }, label = { Text("المهملات") },
                    )
                }
            },
        ) { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .consumeWindowInsets(inner),
            ) {
                if (access == Access.NONE && tab != 2) {
                    EmptyState("📂", "يحتاج التطبيق إلى إذن الوصول إلى الصور والفيديوهات ليعرضها لك.") {
                        Button(onClick = { requestAccess() }) { Text("السماح بالوصول") }
                    }
                } else {
                    when (tab) {
                        0 -> GalleryScreen(
                            items = items,
                            access = access,
                            actions = actions,
                            onOpen = onOpen,
                            onRequestAccess = { requestAccess() },
                            onOpenSettings = { openSettings() },
                        )
                        1 -> DuplicatesScreen(
                            state = dup,
                            actions = actions,
                            onScan = { vm.scanDuplicates() },
                            onCancel = { vm.cancelScan() },
                            onOpen = onOpen,
                        )
                        2 -> PrivateScreen(items = privateItems, actions = actions, onOpen = onOpen)
                        else -> TrashScreen(items = trashed, actions = actions, onOpen = onOpen)
                    }
                }
            }
        }

        viewer?.let { (list, index) ->
            ViewerScreen(items = list, startIndex = index, onClose = { viewer = null })
        }

        busy?.let { text ->
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 16.dp))
                        Text(text)
                    }
                },
            )
        }
    }
}
