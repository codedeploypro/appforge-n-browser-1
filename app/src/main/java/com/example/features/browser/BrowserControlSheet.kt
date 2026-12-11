package com.example.features.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ChromeReaderMode
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.browser.engine.ReaderArticle
import com.example.core.common.QrCodeGenerator
import com.example.core.designsystem.DarkSurface
import com.example.core.designsystem.MintAccent
import com.example.core.designsystem.PrivateAccent
import com.example.core.designsystem.ReaderDarkBackground
import com.example.core.designsystem.ReaderDarkOnSurface
import com.example.core.designsystem.ReaderLightBackground
import com.example.core.designsystem.ReaderLightOnSurface
import com.example.core.designsystem.ReaderSepiaBackground
import com.example.core.designsystem.ReaderSepiaOnSurface
import com.example.core.designsystem.ReaderSepiaSurface

private data class ControlActionTile(
    val label: String,
    val icon: ImageVector,
    val tint: Color? = null,
    val testTag: String? = null,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserControlCenterSheet(
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    isReaderMode: Boolean,
    isNightPageMode: Boolean,
    textZoomPercent: Int,
    supportsPiP: Boolean,
    onDismiss: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleReaderMode: () -> Unit,
    onToggleNightPageMode: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onAdjustZoom: (Int) -> Unit,
    onResetZoom: () -> Unit,
    onFindInPage: () -> Unit,
    onOpenAiAssistant: () -> Unit,
    onTranslatePage: () -> Unit,
    onShowQrCode: () -> Unit,
    onSharePage: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    onSaveOfflinePage: () -> Unit,
    onPrintPage: () -> Unit,
    onEnterPiP: () -> Unit,
    onOpenExternalApp: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Quick State Toggles Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickTogglePill(
                    label = if (isBookmarked) "Saved" else "Bookmark",
                    icon = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    active = isBookmarked,
                    onClick = { onDismiss(); onToggleBookmark() },
                    modifier = Modifier.weight(1f)
                )
                QuickTogglePill(
                    label = "Desktop",
                    icon = Icons.Default.DesktopWindows,
                    active = isDesktopMode,
                    onClick = { onDismiss(); onToggleDesktopMode() },
                    modifier = Modifier.weight(1f)
                )
                QuickTogglePill(
                    label = "Reader",
                    icon = Icons.AutoMirrored.Filled.ChromeReaderMode,
                    active = isReaderMode,
                    onClick = { onDismiss(); onToggleReaderMode() },
                    modifier = Modifier.weight(1f)
                )
                QuickTogglePill(
                    label = "Night Web",
                    icon = Icons.Default.DarkMode,
                    active = isNightPageMode,
                    onClick = { onToggleNightPageMode() },
                    modifier = Modifier.weight(1f).testTag("sheet_night_web_btn")
                )
                QuickTogglePill(
                    label = "Private",
                    icon = Icons.Outlined.VisibilityOff,
                    active = false,
                    activeTint = PrivateAccent,
                    onClick = { onDismiss(); onNewPrivateTab() },
                    modifier = Modifier.weight(1f)
                )
            }

            // Live Text Zoom Bar
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Page Zoom",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = { onAdjustZoom(-10) },
                            enabled = textZoomPercent > 75,
                            modifier = Modifier.testTag("sheet_zoom_out_btn")
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Zoom out")
                        }
                        Surface(
                            onClick = onResetZoom,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = "$textZoomPercent%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = { onAdjustZoom(10) },
                            enabled = textZoomPercent < 200,
                            modifier = Modifier.testTag("sheet_zoom_in_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Zoom in")
                        }
                    }
                }
            }

            // Page Tools Grid
            val tools = buildList {
                add(ControlActionTile("Find", Icons.Default.FindInPage) { onDismiss(); onFindInPage() })
                add(ControlActionTile("N Assistant", Icons.Default.AutoAwesome, MintAccent) { onDismiss(); onOpenAiAssistant() })
                add(ControlActionTile("Translate", Icons.Default.Translate) { onDismiss(); onTranslatePage() })
                add(ControlActionTile("QR Code", Icons.Default.QrCode2, MaterialTheme.colorScheme.primary, "sheet_qr_code_btn") {
                    onDismiss(); onShowQrCode()
                })
                add(ControlActionTile("Share", Icons.Default.Share) { onDismiss(); onSharePage() })
                add(ControlActionTile("Screenshot", Icons.Default.Screenshot) { onDismiss(); onCaptureScreenshot() })
                add(ControlActionTile("Save MHT", Icons.Default.SaveAlt) { onDismiss(); onSaveOfflinePage() })
                add(ControlActionTile("Print / PDF", Icons.Default.Print) { onDismiss(); onPrintPage() })
                if (supportsPiP) {
                    add(ControlActionTile("PiP", Icons.Default.PictureInPictureAlt) { onDismiss(); onEnterPiP() })
                }
                add(ControlActionTile("External App", Icons.Default.OpenInBrowser) { onDismiss(); onOpenExternalApp() })
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tools.chunked(4).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { item ->
                            ControlGridTile(item = item, modifier = Modifier.weight(1f))
                        }
                        repeat(4 - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            HorizontalDivider()

            // Browser Destinations Row
            val destinations = listOf(
                ControlActionTile("Extensions", Icons.Default.Extension, MintAccent) { onDismiss(); onOpenExtensions() },
                ControlActionTile("Downloads", Icons.Default.Download) { onDismiss(); onOpenDownloads() },
                ControlActionTile("Bookmarks", Icons.Default.Bookmark) { onDismiss(); onOpenBookmarks() },
                ControlActionTile("History", Icons.Default.History) { onDismiss(); onOpenHistory() },
                ControlActionTile("Settings", Icons.Default.Settings) { onDismiss(); onOpenSettings() }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                destinations.forEach { dest ->
                    ControlGridTile(item = dest, modifier = Modifier.weight(1f))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun QuickTogglePill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    activeTint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (active) activeTint.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val fg = if (active) activeTint else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = bg,
        border = if (active) BorderStroke(1.dp, activeTint.copy(alpha = 0.45f)) else null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ControlGridTile(
    item: ControlActionTile,
    modifier: Modifier = Modifier
) {
    val tint = item.tint ?: MaterialTheme.colorScheme.onSurface
    val baseMod = if (item.testTag != null) modifier.testTag(item.testTag) else modifier
    Surface(
        onClick = item.onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        modifier = baseMod
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun PageQrCodeDialog(
    url: String,
    title: String,
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit
) {
    val context = LocalContext.current
    val qrBitmap = remember(url) { QrCodeGenerator.generateUrlQrBitmap(url, sizePx = 560) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share via QR Code") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (qrBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        tonalElevation = 2.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR code for $url",
                            modifier = Modifier
                                .size(220.dp)
                                .padding(12.dp)
                        )
                    }
                }
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("URL", url))
                            onCopied("Link copied")
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy")
                    }
                    Button(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, title)
                                putExtra(Intent.EXTRA_TEXT, url)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share webpage"))
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

private enum class ReaderPaperTheme(
    val label: String,
    val background: Color,
    val surface: Color,
    val text: Color
) {
    LIGHT("Light", ReaderLightBackground, Color.White, ReaderLightOnSurface),
    SEPIA("Sepia", ReaderSepiaBackground, ReaderSepiaSurface, ReaderSepiaOnSurface),
    DARK("Dark", ReaderDarkBackground, DarkSurface, ReaderDarkOnSurface)
}

@Composable
fun ReaderModeOverlay(
    article: ReaderArticle,
    onExit: () -> Unit
) {
    var paperTheme by remember { mutableStateOf(ReaderPaperTheme.SEPIA) }
    var fontSizeSp by remember { mutableIntStateOf(17) }
    val estMinutes = remember(article.wordCount) {
        (article.wordCount / 200).coerceAtLeast(1)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = paperTheme.background,
        contentColor = paperTheme.text
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Reader Toolbar
            Surface(
                color = paperTheme.surface,
                contentColor = paperTheme.text
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReaderPaperTheme.entries.forEach { theme ->
                            FilterChip(
                                selected = paperTheme == theme,
                                onClick = { paperTheme = theme },
                                label = { Text(theme.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { fontSizeSp = (fontSizeSp - 2).coerceAtLeast(14) }
                        ) {
                            Text("A-", fontWeight = FontWeight.SemiBold, color = paperTheme.text)
                        }
                        IconButton(
                            onClick = { fontSizeSp = (fontSizeSp + 2).coerceAtMost(26) }
                        ) {
                            Text("A+", fontWeight = FontWeight.Bold, color = paperTheme.text)
                        }
                        IconButton(onClick = onExit) {
                            Icon(Icons.Default.Close, contentDescription = "Exit Reader", tint = paperTheme.text)
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Reader Mode • $estMinutes min read (${article.wordCount} words)",
                    style = MaterialTheme.typography.labelMedium,
                    color = paperTheme.text.copy(alpha = 0.7f)
                )
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = paperTheme.text
                )
                if (article.byline.isNotBlank()) {
                    Text(
                        text = article.byline,
                        style = MaterialTheme.typography.labelLarge,
                        color = paperTheme.text.copy(alpha = 0.72f)
                    )
                }
                HorizontalDivider(color = paperTheme.text.copy(alpha = 0.16f))
                article.contentParagraphs.forEach { para ->
                    Text(
                        text = para,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.55f).sp,
                        color = paperTheme.text
                    )
                }
            }
        }
    }
}
