package com.example.features.privacy

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.browser.performance.PerformanceSnapshot
import com.example.core.common.TimeUtils
import com.example.core.database.BrowserSettings
import com.example.core.designsystem.SecureGreen
import com.example.data.repository.HistoryRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.TabRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySecurityScreen(
    settings: BrowserSettings,
    perfSnapshot: PerformanceSnapshot,
    settingsRepository: SettingsRepository,
    historyRepository: HistoryRepository,
    tabRepository: TabRepository,
    onClearCookies: () -> Unit,
    onClearCache: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onNavigateBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Privacy, Security & Health") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column {
                        Image(
                            painter = painterResource(id = R.drawable.img_privacy_shield),
                            contentDescription = "N Browser privacy shield illustration",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Zero-Bypass TLS & Active Shield",
                                style = MaterialTheme.typography.titleMedium,
                                color = SecureGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Invalid SSL certificates can never be bypassed silently. Mixed HTTP connections prompt explicit fallback approval when HTTPS-First is enabled.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Network & Engine Protections", style = MaterialTheme.typography.titleMedium)
                        PrivacyToggleRow(
                            title = "HTTPS-First Mode",
                            subtitle = "Automatically upgrade HTTP requests to HTTPS",
                            checked = settings.httpsFirst,
                            testTag = "privacy_https_first_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(httpsFirst = checked) } }
                        }
                        PrivacyToggleRow(
                            title = "Safe Browsing Checks",
                            subtitle = "Block deceptive, phishing, and malware endpoints",
                            checked = settings.safeBrowsingEnabled,
                            testTag = "privacy_safebrowsing_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(safeBrowsingEnabled = checked) } }
                        }
                        PrivacyToggleRow(
                            title = "Tracking Protection",
                            subtitle = "Block known third-party tracker scripts and pixels",
                            checked = settings.trackingProtection,
                            testTag = "privacy_tracking_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(trackingProtection = checked) } }
                        }
                        PrivacyToggleRow(
                            title = "Block Pop-ups & Forced Windows",
                            subtitle = "Prevent scripts from spawning unwanted tabs",
                            checked = settings.blockPopups,
                            testTag = "privacy_popups_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(blockPopups = checked) } }
                        }
                        PrivacyToggleRow(
                            title = "Third-Party Cookies",
                            subtitle = "Allow cross-site cookies (recommended OFF)",
                            checked = settings.thirdPartyCookiesEnabled,
                            testTag = "privacy_cookies_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(thirdPartyCookiesEnabled = checked) } }
                        }
                        PrivacyToggleRow(
                            title = "JavaScript Execution",
                            subtitle = "Required by most modern web apps",
                            checked = settings.javascriptEnabled,
                            testTag = "privacy_js_switch"
                        ) { checked ->
                            scope.launch { settingsRepository.updateSettings { it.copy(javascriptEnabled = checked) } }
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Site Permissions Policy", style = MaterialTheme.typography.titleMedium)
                        SitePolicySelector("Camera", settings.cameraSitePermission) { pol ->
                            scope.launch { settingsRepository.updateSettings { it.copy(cameraSitePermission = pol) } }
                        }
                        SitePolicySelector("Microphone", settings.microphoneSitePermission) { pol ->
                            scope.launch { settingsRepository.updateSettings { it.copy(microphoneSitePermission = pol) } }
                        }
                        SitePolicySelector("Location", settings.locationSitePermission) { pol ->
                            scope.launch { settingsRepository.updateSettings { it.copy(locationSitePermission = pol) } }
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Clear Browsing Data", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onClearCookies,
                                modifier = Modifier.weight(1f)
                            ) { Text("Clear Cookies") }
                            OutlinedButton(
                                onClick = onClearCache,
                                modifier = Modifier.weight(1f)
                            ) { Text("Clear Cache") }
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    onClearCookies()
                                    onClearCache()
                                    historyRepository.clearRange(null)
                                    tabRepository.purgeAllPrivateTabs()
                                    onShowMessage("Cleared cookies, cache, history, and private sessions")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("privacy_clear_all_btn")
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null)
                            Spacer(modifier = Modifier.padding(4.dp))
                            Text("Wipe All Browsing Data")
                        }
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Runtime Telemetry", style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = onRefreshTelemetry) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh telemetry")
                            }
                        }
                        HorizontalDivider()
                        TelemetryRow("Cold startup latency", "${perfSnapshot.coldStartMs} ms")
                        TelemetryRow("Last / Avg page load", "${perfSnapshot.lastPageLoadMs} ms / ${perfSnapshot.avgPageLoadMs} ms")
                        TelemetryRow(
                            "JVM Heap",
                            String.format("%.1f / %.1f MB", perfSnapshot.javaHeapUsedMb, perfSnapshot.javaHeapMaxMb)
                        )
                        TelemetryRow("Native Heap", String.format("%.1f MB", perfSnapshot.nativeHeapMb))
                        TelemetryRow("Active download rate", TimeUtils.formatSpeed(perfSnapshot.activeDownloadSpeedBps))
                        TelemetryRow("Renderer crash recoveries", perfSnapshot.rendererCrashCount.toString())
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SitePolicySelector(
    label: String,
    currentPolicy: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ASK", "ALLOW", "BLOCK").forEach { option ->
                FilterChip(
                    selected = currentPolicy == option,
                    onClick = { onSelect(option) },
                    label = { Text(option) }
                )
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}
