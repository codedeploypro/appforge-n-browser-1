package com.example.features.passwords

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.database.SavedCredential
import com.example.core.designsystem.DangerRed
import com.example.core.designsystem.EmptyStatePanel
import com.example.core.designsystem.SecureGreen
import com.example.core.security.BiometricAuthHelper
import com.example.data.repository.PasswordRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordManagerScreen(
    credentials: List<SavedCredential>,
    passwordRepository: PasswordRepository,
    onNavigateBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isVaultUnlocked by remember { mutableStateOf(false) }
    var revealedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingCredential by remember { mutableStateOf<SavedCredential?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showExportConfirm by remember { mutableStateOf(false) }
    var originInput by remember { mutableStateOf("https://") }
    var usernameInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showDialogPassword by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = passwordRepository.exportEncryptedReportJson(includePlaintextAfterBiometric = true)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                }.onSuccess {
                    onShowMessage("Credentials exported")
                }.onFailure {
                    onShowMessage("Export failed: ${it.localizedMessage}")
                }
            }
        }
    }

    fun requestUnlock(onUnlocked: () -> Unit) {
        if (BiometricAuthHelper.canAuthenticate(context)) {
            BiometricAuthHelper.authenticate(
                context = context,
                title = "Unlock N Browser Vault",
                subtitle = "Verify your identity to access hardware-encrypted passwords",
                onSuccess = {
                    isVaultUnlocked = true
                    onUnlocked()
                },
                onError = { msg -> onShowMessage(msg) }
            )
        } else {
            isVaultUnlocked = true
            onUnlocked()
            onShowMessage("Device screen lock not enrolled; local Keystore encryption remains active.")
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Password Manager") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (credentials.isNotEmpty()) {
                        IconButton(
                            onClick = { showExportConfirm = true },
                            modifier = Modifier.testTag("passwords_export_btn")
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Export passwords")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingCredential = null
                    originInput = "https://"
                    usernameInput = ""
                    passwordInput = ""
                    showDialogPassword = false
                    showAddDialog = true
                },
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("passwords_add_btn")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add password")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = if (isVaultUnlocked) Icons.Default.Key else Icons.Default.Lock,
                            contentDescription = null,
                            tint = if (isVaultUnlocked) SecureGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isVaultUnlocked) "Vault Unlocked" else "Hardware AES-256-GCM Encrypted",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Passwords stay encrypted locally with Android Keystore and are never synced.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!isVaultUnlocked) {
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { requestUnlock {} },
                            modifier = Modifier.testTag("passwords_unlock_btn")
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Unlock")
                        }
                    }
                }
            }

            if (credentials.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Key,
                    title = "No saved passwords",
                    subtitle = "Save credentials when signing in on websites or tap + to add an encrypted login."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(credentials, key = { it.id }) { cred ->
                        val isRevealed = isVaultUnlocked && cred.id in revealedIds
                        val decrypted = remember(cred, isRevealed) {
                            if (isRevealed) passwordRepository.decryptCredential(cred).getOrNull()?.password else null
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cred.domain,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = cred.username,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = {
                                            if (!isVaultUnlocked) {
                                                requestUnlock { revealedIds = revealedIds + cred.id }
                                            } else {
                                                revealedIds = if (cred.id in revealedIds) {
                                                    revealedIds - cred.id
                                                } else {
                                                    revealedIds + cred.id
                                                }
                                            }
                                        }) {
                                            Icon(
                                                imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = if (isRevealed) "Hide password" else "Reveal password"
                                            )
                                        }
                                        IconButton(onClick = {
                                            val copyBlock = {
                                                val plain = passwordRepository.decryptCredential(cred).getOrNull()?.password
                                                if (plain != null) {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("Password", plain))
                                                    onShowMessage("Password copied")
                                                } else {
                                                    onShowMessage("Unable to decrypt credential")
                                                }
                                            }
                                            if (isVaultUnlocked) copyBlock() else requestUnlock(copyBlock)
                                        }) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy password")
                                        }
                                        IconButton(onClick = {
                                            val editBlock = {
                                                val plain = passwordRepository.decryptCredential(cred).getOrNull()?.password.orEmpty()
                                                editingCredential = cred
                                                originInput = cred.originUrl
                                                usernameInput = cred.username
                                                passwordInput = plain
                                                showDialogPassword = false
                                                showAddDialog = true
                                            }
                                            if (isVaultUnlocked) editBlock() else requestUnlock(editBlock)
                                        }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit password")
                                        }
                                        IconButton(onClick = {
                                            scope.launch {
                                                passwordRepository.deleteCredential(cred.id)
                                                onShowMessage("Credential deleted")
                                            }
                                        }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete password", tint = DangerRed)
                                        }
                                    }
                                }
                                Text(
                                    text = if (isRevealed && decrypted != null) "Password: $decrypted" else "Password: ••••••••••••",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isRevealed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        val editing = editingCredential
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(if (editing == null) "Save Credential" else "Edit Credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = originInput,
                        onValueChange = { originInput = it },
                        label = { Text("Website URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it },
                        label = { Text("Username / Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showDialogPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showDialogPassword = !showDialogPassword }) {
                                Icon(
                                    if (showDialogPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle password visibility"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        passwordRepository.saveCredential(
                            id = editing?.id,
                            originUrl = originInput,
                            username = usernameInput,
                            plaintextPassword = passwordInput
                        ).onSuccess {
                            showAddDialog = false
                            onShowMessage("Credential encrypted & saved")
                        }.onFailure {
                            onShowMessage(it.localizedMessage ?: "Invalid credential fields")
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showExportConfirm) {
        AlertDialog(
            onDismissRequest = { showExportConfirm = false },
            title = { Text("Export Passwords?") },
            text = {
                Text("Exported JSON contains readable passwords for backup portability. Store the file safely and delete it after migration.")
            },
            confirmButton = {
                Button(onClick = {
                    showExportConfirm = false
                    requestUnlock {
                        exportLauncher.launch("nbrowser_passwords_backup.json")
                    }
                }) { Text("Authenticate & Export") }
            },
            dismissButton = {
                TextButton(onClick = { showExportConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
