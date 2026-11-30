package com.srcreation.appcloner

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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

private data class PhoneApp(
    val label: String,
    val packageName: String,
    val apkPath: String,
    val hasSplits: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val engineState by EngineBootstrap.state.collectAsState()
            var virtualApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
            var phoneApps by remember { mutableStateOf<List<PhoneApp>>(emptyList()) }
            var busyPackage by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("ফোনের ইনস্টলকৃত অ্যাপ বেছে Clone চাপুন, অথবা APK ফাইল যোগ করুন।") }

            suspend fun refreshVirtualApps() {
                virtualApps = withContext(Dispatchers.IO) {
                    runCatching { VirtualCore.get().getInstalledApps(0) }.getOrDefault(emptyList())
                }
            }

            suspend fun refreshPhoneApps() {
                phoneApps = withContext(Dispatchers.IO) {
                    runCatching {
                        packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                            .asSequence()
                            .filter { it.packageName != packageName }
                            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                            .mapNotNull { info ->
                                val launchIntent = packageManager.getLaunchIntentForPackage(info.packageName)
                                if (launchIntent == null || info.sourceDir.isNullOrBlank()) null
                                else PhoneApp(
                                    label = runCatching { info.loadLabel(packageManager).toString() }
                                        .getOrDefault(info.packageName),
                                    packageName = info.packageName,
                                    apkPath = info.sourceDir,
                                    hasSplits = !info.splitSourceDirs.isNullOrEmpty()
                                )
                            }
                            .sortedBy { it.label.lowercase() }
                            .toList()
                    }.getOrDefault(emptyList())
                }
            }

            val apkPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                if (uri != null) {
                    busy = true
                    message = "ভার্চুয়াল স্পেসে APK ইনস্টল হচ্ছে…"
                    val resolver = contentResolver
                    lifecycleScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val file = File(cacheDir, "import-${System.currentTimeMillis()}.apk")
                                try {
                                    resolver.openInputStream(uri).use { input ->
                                        requireNotNull(input) { "নির্বাচিত APK পড়া যাচ্ছে না" }
                                            .copyTo(file.outputStream())
                                    }
                                    val install = VirtualCore.get().installPackage(file.absolutePath, 0)
                                    if (install.isSuccess) "ভার্চুয়াল কপি ইনস্টল হয়েছে: ${install.packageName}"
                                    else "ইনস্টল ব্যর্থ: ${install.error ?: "অজানা সমস্যা"}"
                                } finally {
                                    file.delete()
                                }
                            }.getOrElse { "ইনস্টল ব্যর্থ: ${it.message ?: it.javaClass.simpleName}" }
                        }
                        message = result
                        busy = false
                        refreshVirtualApps()
                    }
                }
            }

            LaunchedEffect(engineState) {
                if (engineState is EngineState.Initialized) {
                    refreshVirtualApps()
                    refreshPhoneApps()
                }
            }

            MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF253EAA))) {
                Scaffold { padding ->
                    Column(
                        Modifier.fillMaxSize().padding(padding).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("SR APP CLONER", style = MaterialTheme.typography.headlineMedium)
                        Text("Virtual app workspace", style = MaterialTheme.typography.titleMedium)
                        when (val state = engineState) {
                            is EngineState.Initialized -> Text("Virtualization engine ready", color = MaterialTheme.colorScheme.primary)
                            is EngineState.Failed -> Text("Engine unavailable: ${state.detail}", color = MaterialTheme.colorScheme.error)
                            else -> Text("Starting VirtualApp engine…")
                        }
                        Button(
                            onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) },
                            enabled = engineState is EngineState.Initialized && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("＋ APK ফাইল যোগ করুন") }
                        Text(message, style = MaterialTheme.typography.bodyMedium)

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("ফোনে ইনস্টলকৃত অ্যাপস", style = MaterialTheme.typography.titleLarge)
                            TextButton(
                                onClick = { lifecycleScope.launch { refreshPhoneApps() } },
                                enabled = engineState is EngineState.Initialized && !busy
                            ) { Text("Refresh") }
                        }
                        Text("ফোনের সাধারণ অ্যাপগুলো এখানে দেখাবে। Clone করলে আলাদা Virtual Space-এ কপি হবে।", style = MaterialTheme.typography.bodySmall)
                        if (phoneApps.isEmpty()) {
                            Text(if (engineState is EngineState.Initialized) "কোনো ব্যবহারকারী-ইনস্টল করা অ্যাপ পাওয়া যায়নি।" else "Engine চালু হলে অ্যাপের তালিকা দেখা যাবে।")
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f, fill = true),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(phoneApps, key = { it.packageName }) { app ->
                                    val alreadyCloned = virtualApps.any { it.packageName == app.packageName }
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(app.label, style = MaterialTheme.typography.titleMedium)
                                            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                                            if (app.hasSplits) {
                                                Text("এই অ্যাপটি Split APK ব্যবহার করে; বর্তমান VirtualApp installer একক APK নেয়।", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                Button(
                                                    enabled = engineState is EngineState.Initialized && !busy && !alreadyCloned && !app.hasSplits,
                                                    onClick = {
                                                        busy = true
                                                        busyPackage = app.packageName
                                                        message = "${app.label} Clone করা হচ্ছে…"
                                                        lifecycleScope.launch {
                                                            val result = withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    val source = File(app.apkPath)
                                                                    require(source.isFile && source.canRead()) { "মূল APK ফাইল পড়া যাচ্ছে না" }
                                                                    val copy = File(cacheDir, "clone-${app.packageName}-${System.currentTimeMillis()}.apk")
                                                                    try {
                                                                        source.inputStream().buffered().use { input ->
                                                                            copy.outputStream().buffered().use { output -> input.copyTo(output) }
                                                                        }
                                                                        val install = VirtualCore.get().installPackage(copy.absolutePath, 0)
                                                                        if (install.isSuccess) "সফলভাবে Clone হয়েছে: ${app.label}"
                                                                        else "Clone ব্যর্থ: ${install.error ?: "VirtualApp install error"}"
                                                                    } finally {
                                                                        copy.delete()
                                                                    }
                                                                }.getOrElse { "Clone ব্যর্থ: ${it.message ?: it.javaClass.simpleName}" }
                                                            }
                                                            message = result
                                                            busy = false
                                                            busyPackage = null
                                                            refreshVirtualApps()
                                                        }
                                                    }
                                                ) {
                                                    Text(
                                                        when {
                                                            alreadyCloned -> "Cloned"
                                                            app.hasSplits -> "Unsupported"
                                                            busyPackage == app.packageName -> "Cloning…"
                                                            else -> "Clone"
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Text("Virtual Space-এ থাকা অ্যাপস", style = MaterialTheme.typography.titleLarge)
                        if (virtualApps.isEmpty()) {
                            Text("এখনো কোনো Virtual App ইনস্টল করা হয়নি।")
                        } else {
                            virtualApps.forEach { app ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                            OutlinedButton(
                                                enabled = !busy,
                                                onClick = {
                                                    busy = true
                                                    lifecycleScope.launch {
                                                        val removed = withContext(Dispatchers.IO) {
                                                            VirtualCore.get().uninstallPackage(app.packageName)
                                                        }
                                                        message = if (removed) "Removed ${app.packageName}" else "Could not remove ${app.packageName}"
                                                        busy = false
                                                        refreshVirtualApps()
                                                    }
                                                }
                                            ) { Text("Remove") }
                                        }
                                    }
                                }
                            }
                        }
                        Text("SR Creation Farm • Developer: Shahriar Rahman", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
