package com.example.myapplication

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ModuleState(
    val name: String,
    val info: String
)

class KpmViewModel : ViewModel() {
    private val SUPERKEY = "wwb12345"  // 修改这里为你设备的实际密钥

    var modules by mutableStateOf<List<ModuleState>>(emptyList())
        private set

    var isConnected by mutableStateOf(false)
        private set

    var statusMessage by mutableStateOf("")

    fun checkConnection(kpmManager: ComposeKpmManager) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val ready = kpmManager.isKernelPatchReady(SUPERKEY)
                    if (ready) {
                        val version = kpmManager.getKernelPatchVersion(SUPERKEY)
                        Pair(true, version)
                    } else {
                        Pair(false, "")
                    }
                } catch (e: Exception) {
                    Pair(false, e.message ?: "Unknown error")
                }
            }

            isConnected = result.first
            statusMessage = if (result.first) {
                "Connected to KernelPatch v${result.second}"
            } else {
                "Not connected"
            }

            if (result.first) {
                refreshModules(kpmManager)
            }
        }
    }

    fun refreshModules(kpmManager: ComposeKpmManager) {
        viewModelScope.launch {
            val moduleList = withContext(Dispatchers.IO) {
                try {
                    val count = kpmManager.getModuleCount(SUPERKEY)
                    if (count > 0) {
                        val list = kpmManager.listModules(SUPERKEY)
                        parseModules(kpmManager, list)
                    } else {
                        emptyList()
                    }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            modules = moduleList
        }
    }

    private fun parseModules(kpmManager: ComposeKpmManager, moduleList: String): List<ModuleState> {
        if (moduleList.isBlank()) return emptyList()

        return moduleList.trim().split("\n").filter { it.isNotBlank() }.map { name ->
            val moduleName = name.trim()
            val description = try {
                val fullInfo = kpmManager.getModuleInfo(SUPERKEY, moduleName)
                if (fullInfo.startsWith("Error:") || fullInfo.isBlank()) {
                    "Kernel module"
                } else {
                    // Parse description from module info
                    val lines = fullInfo.trim().split("\n")
                    val descLine = lines.find { it.contains("description", ignoreCase = true) || it.contains("desc", ignoreCase = true) }
                    if (descLine != null) {
                        descLine.substringAfter("=").substringAfter(":").trim().take(200)
                    } else if (lines.isNotEmpty()) {
                        lines[0].substringAfter("=").substringAfter(":").trim().take(200)
                    } else {
                        "Kernel module"
                    }
                }
            } catch (e: Exception) {
                "Kernel module"
            }
            ModuleState(moduleName, description)
        }
    }

    fun loadModule(kpmManager: ComposeKpmManager, path: String) {
        viewModelScope.launch {
            if (!isConnected) {
                statusMessage = "KernelPatch not connected"
                return@launch
            }

            val result = withContext(Dispatchers.IO) {
                kpmManager.loadModule(SUPERKEY, path, null)
            }

            statusMessage = if (result == 0) {
                refreshModules(kpmManager)
                "Module loaded successfully"
            } else {
                "Failed to load module (code: $result)"
            }
        }
    }

    fun unloadModule(kpmManager: ComposeKpmManager, moduleName: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                kpmManager.unloadModule(SUPERKEY, moduleName)
            }

            statusMessage = if (result == 0) {
                refreshModules(kpmManager)
                "Module unloaded successfully"
            } else {
                "Failed to unload module: $result"
            }
        }
    }

    fun controlModule(kpmManager: ComposeKpmManager, moduleName: String, args: String, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                kpmManager.controlModule(SUPERKEY, moduleName, args)
            }
            onResult(result)
        }
    }
}

class ComposeKpmManager : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            KpmManagerTheme {
                KpmManagerScreen()
            }
        }

        requestStoragePermissions()
    }

    private fun requestStoragePermissions() {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                if (!Environment.isExternalStorageManager()) {
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        intent.data = Uri.parse("package:$packageName")
                        startActivity(intent)
                    } catch (e: Exception) {
                        val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        startActivity(intent)
                    }
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                val permissions = arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
                val needRequest = permissions.any {
                    ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                }
                if (needRequest) {
                    ActivityCompat.requestPermissions(this, permissions, 100)
                }
            }
        }
    }

    fun getPathFromUri(uri: Uri): String? {
        return try {
            when (uri.scheme) {
                "content" -> {
                    contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val columnIndex = cursor.getColumnIndex("_data")
                            if (columnIndex != -1) {
                                return cursor.getString(columnIndex)
                            }
                        }
                    }

                    // Copy to external storage if direct path not available
                    val kpmDir = getExternalFilesDir("kpm") ?: return null
                    if (!kpmDir.exists()) kpmDir.mkdirs()

                    contentResolver.openInputStream(uri)?.use { input ->
                        val tmpFile = java.io.File(kpmDir, "module_${System.currentTimeMillis()}.kpm")
                        tmpFile.outputStream().use { output -> input.copyTo(output) }
                        tmpFile.setReadable(true, false)
                        return tmpFile.canonicalPath
                    }
                    null
                }
                "file" -> uri.path
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    // Native methods
    @JvmName("isKernelPatchReady")
    external fun isKernelPatchReady(key: String): Boolean

    @JvmName("getKernelPatchVersion")
    external fun getKernelPatchVersion(key: String): String

    @JvmName("getModuleCount")
    external fun getModuleCount(key: String): Int

    @JvmName("listModules")
    external fun listModules(key: String): String

    @JvmName("loadModule")
    external fun loadModule(key: String, path: String, args: String?): Int

    @JvmName("unloadModule")
    external fun unloadModule(key: String, name: String): Int

    @JvmName("getModuleInfo")
    external fun getModuleInfo(key: String, name: String): String

    @JvmName("controlModule")
    external fun controlModule(key: String, name: String, ctlArgs: String): String

    @JvmName("getSuperKey")
    external fun getSuperKey(currentKey: String): String

    companion object {
        init {
            System.loadLibrary("myapplication")
        }
    }
}

@Composable
fun KpmManagerTheme(content: @Composable () -> Unit) {
    val lightColors = lightColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFF2196F3),
        onPrimary = androidx.compose.ui.graphics.Color.White,
        primaryContainer = androidx.compose.ui.graphics.Color(0xFFBBDEFB),
        onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF1565C0),
        secondary = androidx.compose.ui.graphics.Color(0xFF90CAF9),
        onSecondary = androidx.compose.ui.graphics.Color.Black,
        secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE3F2FD),
        onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF1976D2),
        background = androidx.compose.ui.graphics.Color(0xFFFAFAFA),
        onBackground = androidx.compose.ui.graphics.Color.Black,
        surface = androidx.compose.ui.graphics.Color.White,
        onSurface = androidx.compose.ui.graphics.Color.Black,
        surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEEEEEE),
        onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF757575),
        error = androidx.compose.ui.graphics.Color(0xFFB00020),
        errorContainer = androidx.compose.ui.graphics.Color(0xFFFFDAD6),
        onErrorContainer = androidx.compose.ui.graphics.Color(0xFF410002)
    )
    MaterialTheme(
        colorScheme = lightColors,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KpmManagerScreen(viewModel: KpmViewModel = viewModel()) {
    val context = LocalContext.current as ComposeKpmManager
    val snackbarHostState = remember { SnackbarHostState() }

    // File picker launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            val path = context.getPathFromUri(it)
            if (path != null) {
                viewModel.loadModule(context, path)
            } else {
                viewModel.statusMessage = "Failed to get file path"
            }
        }
    }

    // Auto-check connection on first launch
    LaunchedEffect(Unit) {
        viewModel.checkConnection(context)
    }

    // Show snackbar when status message changes
    LaunchedEffect(viewModel.statusMessage) {
        if (viewModel.statusMessage.isNotEmpty()) {
            snackbarHostState.showSnackbar(viewModel.statusMessage)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("KPM Manager") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color(0xFF1976D2),
                    titleContentColor = androidx.compose.ui.graphics.Color.White
                )
            )
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Refresh FAB
                FloatingActionButton(
                    onClick = { viewModel.checkConnection(context) },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Check Status")
                }

                // Load Module FAB
                FloatingActionButton(
                    onClick = { filePickerLauncher.launch(arrayOf("*/*")) }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Load Module")
                }
            }
        }
    ) { padding ->
        ModuleList(
            modules = viewModel.modules,
            onUnload = { module ->
                viewModel.unloadModule(context, module.name)
            },
            onControl = { module ->
                // Show control dialog
            },
            modifier = Modifier.padding(padding)
        )
    }
}

@Composable
fun ModuleList(
    modules: List<ModuleState>,
    onUnload: (ModuleState) -> Unit,
    onControl: (ModuleState) -> Unit,
    modifier: Modifier = Modifier
) {
    if (modules.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No modules loaded",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(modules) { module ->
                ModuleCard(
                    module = module,
                    onUnload = { onUnload(module) },
                    onControl = { onControl(module) }
                )
            }
        }
    }
}

@Composable
fun ModuleCard(
    module: ModuleState,
    onUnload: () -> Unit,
    onControl: () -> Unit
) {
    var showUnloadDialog by remember { mutableStateOf(false) }
    var showControlDialog by remember { mutableStateOf(false) }

    if (showUnloadDialog) {
        AlertDialog(
            onDismissRequest = { showUnloadDialog = false },
            title = { Text("Unload Module") },
            text = { Text("Are you sure you want to unload module '${module.name}'?") },
            confirmButton = {
                TextButton(onClick = {
                    onUnload()
                    showUnloadDialog = false
                }) {
                    Text("Unload")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnloadDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showControlDialog) {
        ModuleControlDialog(
            moduleName = module.name,
            onDismiss = { showControlDialog = false },
            onConfirm = { args ->
                // Handle control
                showControlDialog = false
            }
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = androidx.compose.ui.graphics.Color.White
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            androidx.compose.ui.graphics.Color(0xFFE0E0E0)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = module.name,
                style = MaterialTheme.typography.titleMedium,
                color = androidx.compose.ui.graphics.Color(0xFF1565C0)
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = module.info,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showControlDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Control")
                }

                Button(
                    onClick = { showUnloadDialog = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Text("Unload")
                }
            }
        }
    }
}

@Composable
fun ModuleControlDialog(
    moduleName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var args by remember { mutableStateOf("") }
    val context = LocalContext.current as ComposeKpmManager
    val viewModel: KpmViewModel = viewModel()
    var resultText by remember { mutableStateOf("") }
    var showResult by remember { mutableStateOf(false) }

    if (showResult) {
        AlertDialog(
            onDismissRequest = { showResult = false },
            title = { Text("Control Result") },
            text = { Text(resultText) },
            confirmButton = {
                TextButton(onClick = { showResult = false }) {
                    Text("OK")
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Control Module") },
        text = {
            Column {
                Text("Module: $moduleName", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = args,
                    onValueChange = { args = it },
                    label = { Text("Control arguments") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (args.isNotEmpty()) {
                    viewModel.controlModule(context, moduleName, args) { result ->
                        resultText = result
                        showResult = true
                    }
                    onDismiss()
                }
            }) {
                Text("Send")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
