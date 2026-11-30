package com.srcreation.appcloner

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.lody.virtual.client.core.VirtualCore
import com.lody.virtual.client.ipc.VActivityManager
import com.lody.virtual.remote.InstalledAppInfo
import com.srcreation.appcloner.engine.EngineBootstrap
import com.srcreation.appcloner.engine.EngineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val engineState by EngineBootstrap.state.collectAsState()
            var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
            var busy by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("Choose an APK file to install a virtual copy.") }

            suspend fun refreshApps() {
                apps = withContext(Dispatchers.IO) {
                    runCatching { VirtualCore.get().getInstalledApps(0) }.getOrDefault(emptyList())
                }
            }

            val apkPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) {
                    busy = true
                    message = "Installing APK in the virtual environment…"
                    val resolver = this@MainActivity.contentResolver
                    lifecycleScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = File(cacheDir, "import-${System.currentTimeMillis()}.apk")
                                resolver.openInputStream(uri).use { input ->
                                    requireNotNull(input) { "Cannot read selected APK" }.copyTo(file.outputStream())
                                }
                                val install = VirtualCore.get().installPackage(file.absolutePath, 0)
                                file.delete()
                                if (install.isSuccess) "Installed virtual copy: ${install.packageName}"
                                else "Install failed: ${install.error ?: "Unknown error"}"
                            }.getOrElse { "Install failed: ${it.message ?: it.javaClass.simpleName}" }
                        }
                        message = result
                        busy = false
                        refreshApps()
                    }
                }
            }

            LaunchedEffect(engineState) {
                if (engineState is EngineState.Initialized) refreshApps()
            }

            MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF253EAA))) {
                Scaffold { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("SR APP CLONER", style = MaterialTheme.typography.headlineMedium)
                        Text("Virtual app workspace", style = MaterialTheme.typography.titleMedium)
                        when (val state = engineState) {
                            is EngineState.Initialized -> Text("Virtualization engine ready", color = MaterialTheme.colorScheme.primary)
                            is EngineState.Failed -> Text("Engine unavailable: ${state.detail}", color = MaterialTheme.colorScheme.error)
                            else -> Text("Starting VirtualApp engine…")
                        }
                        Button(onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }, enabled = engineState is EngineState.Initialized && !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(if (busy) "Please wait…" else "＋ Add APK to virtual space")
                        }
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Text("Virtual copies", style = MaterialTheme.typography.titleLarge)
                        if (apps.isEmpty()) {
                            Text("No virtual apps installed yet. Add an APK to create the first virtual copy.")
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(apps, key = { it.packageName }) { app ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val label = runCatching {
                                                app.getPackageInfo(0)?.applicationInfo?.loadLabel(packageManager)?.toString()
                                            }.getOrNull() ?: app.packageName
                                            Text(label, style = MaterialTheme.typography.titleMedium)
                                            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(onClick = {
                                                    runCatching {
                                                        val intent = VirtualCore.get().getLaunchIntent(app.packageName, 0)
                                                            ?: error("No launcher activity found")
                                                        val code = VActivityManager.get().startActivity(intent, 0)
                                                        message = if (code == 0) "Launching ${app.packageName}" else "Launch returned status $code"
                                                    }.onFailure { message = "Launch failed: ${it.message}" }
                                                }) { Text("Launch") }
                                                OutlinedButton(onClick = {
                                                    busy = true
                                                    lifecycleScope.launch {
                                                        val removed = withContext(Dispatchers.IO) { VirtualCore.get().uninstallPackage(app.packageName) }
                                                        message = if (removed) "Removed ${app.packageName}" else "Could not remove ${app.packageName}"
                                                        busy = false
                                                        refreshApps()
                                                    }
                                                }) { Text("Remove") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("SR Creation Farm • Developer: Shahriar Rahman", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
