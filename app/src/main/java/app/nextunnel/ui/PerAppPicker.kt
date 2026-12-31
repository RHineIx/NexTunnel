package app.nextunnel.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nextunnel.R
import app.nextunnel.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
@Composable
internal fun PerAppPicker(onBack: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var selected by remember {
        mutableStateOf(Settings.getStringSet(context, "perAppPackages"))
    }
    var showSystem by remember {
        mutableStateOf(Settings.getBool(context, "perAppShowSystem", false))
    }
    // Loading every installed package + label on the main thread
    // froze the UI for a moment; do it on IO and swap the list in.
    var apps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    // App icons load lazily per visible row and stay cached for scroll-back.
    val iconCache = remember { mutableMapOf<String, ImageBitmap?>() }
    LaunchedEffect(showSystem) {
        loading = true
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val list = if (showSystem) {
                pm.getInstalledApplications(0)
                    .map { it.packageName to pm.getApplicationLabel(it).toString() }
            } else {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(intent, 0)
                    .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            }
            list.distinctBy { it.first }
                .filter { it.first != context.packageName }
                .sortedBy { it.second.lowercase() }
        }
        loading = false
    }
    // Selected-first order is frozen when the list loads (or the search
    // changes): toggling a row must not make it jump away under the finger.
    val orderSnapshot = remember(apps, query) { selected }
    val visible = apps.filter {
        query.isBlank() || it.second.contains(query, true) || it.first.contains(query, true)
    }.sortedWith(
        compareByDescending<Pair<String, String>> { it.first in orderSnapshot }
            .thenBy { it.second.lowercase() },
    )
    // Prune selections for uninstalled packages once the full list is in.
    LaunchedEffect(apps, showSystem) {
        if (apps.isNotEmpty() && showSystem) {
            val present = apps.mapTo(mutableSetOf()) { it.first }
            val pruned = selected intersect present
            if (pruned.size != selected.size) {
                selected = pruned
                Settings.putStringSet(context, "perAppPackages", pruned)
            }
        }
    }
    val navClearance = LocalBottomNavClearance.current
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().hazeContent().statusBarsPadding()
            .padding(horizontal = 18.dp),
    ) {
        RegisterPageHeader {
        CompactScreenTitle(
            title = tr("Select apps"),
            sideWidth = 48.dp,
            leading = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_tabler_x), tr("Back"), tint = NexColors.TextSecondary)
                }
            },
            trailing = {
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            painterResource(R.drawable.ic_tabler_dots_vertical), tr("More"),
                            tint = NexColors.TextSecondary,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        shape = RoundedCornerShape(18.dp),
                        containerColor = NexColors.Surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 12.dp,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, NexColors.Border,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .softClickable {
                                    showSystem = !showSystem
                                    Settings.putBool(context, "perAppShowSystem", showSystem)
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                tr("Show system apps"), fontSize = 14.5.sp,
                                color = NexColors.TextPrimary,
                            )
                            Spacer(Modifier.size(28.dp))
                            val bg by animateColorAsState(
                                if (showSystem) NexColors.Teal else Color.Transparent,
                                tween(220), label = "sysCheckBg",
                            )
                            val border by animateColorAsState(
                                if (showSystem) NexColors.Teal else NexColors.Border,
                                tween(220), label = "sysCheckBorder",
                            )
                            Box(
                                modifier = Modifier.size(22.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(bg)
                                    .border(1.5.dp, border, RoundedCornerShape(7.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val checkAlpha by animateFloatAsState(
                                    if (showSystem) 1f else 0f,
                                    tween(200), label = "sysCheckAlpha",
                                )
                                Icon(
                                    painterResource(R.drawable.ic_tabler_check), null,
                                    tint = NexColors.Background,
                                    modifier = Modifier.size(14.dp)
                                        .graphicsLayer {
                                            alpha = checkAlpha
                                            val sc = 0.6f + 0.4f * checkAlpha
                                            scaleX = sc; scaleY = sc
                                        },
                                )
                            }
                        }
                    }
                }
            },
        )
        }
        Spacer(Modifier.height(CompactHeaderHeight))
        Spacer(Modifier.height(10.dp))
        Text(
            trf(
                "%s selected · reconnects automatically on change while connected",
                selected.size,
            ),
            fontSize = 12.sp, color = NexColors.TextSecondary,
            modifier = Modifier.cardEntrance(0),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text(tr("Search apps"), color = NexColors.TextSecondary) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_tabler_search), null, tint = NexColors.TextSecondary, modifier = Modifier.size(21.dp))
            },
            modifier = Modifier.fillMaxWidth().cardEntrance(0).trackInputFocus(),
            colors = nexTextFieldColors(), shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.height(12.dp))
        if (loading && apps.isNotEmpty()) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = NexColors.Teal,
                trackColor = NexColors.SurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }
        when {
            loading && apps.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .padding(bottom = navClearance),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = NexColors.Teal)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        tr("Loading apps…"), fontSize = 14.sp,
                        color = NexColors.TextSecondary,
                    )
                }
            }
            visible.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).cardEntrance(1)
                        .padding(bottom = navClearance),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_tabler_search), null,
                        tint = NexColors.TextSecondary,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        tr("No apps found"), fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (query.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            trf("Nothing matches \"%s\"", query),
                            fontSize = 12.5.sp, color = NexColors.TextSecondary,
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = navClearance + 16.dp),
                ) {
                    itemsIndexed(visible, key = { _, item -> item.first }) { index, (pkg, label) ->
                        val isOn = pkg in selected
                        val rowPress = remember(pkg) { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .cardEntrance(index + 1)
                                .clip(RoundedCornerShape(16.dp))
                                .pressFeedback(rowPress)
                                .toggleable(
                                    value = isOn,
                                    interactionSource = rowPress,
                                    indication = androidx.compose.material3.ripple(
                                        color = NexColors.AccentSoft.copy(alpha = 0.35f),
                                    ),
                                    role = Role.Switch,
                                ) { on ->
                                    selected = if (on) selected + pkg else selected - pkg
                                    Settings.putStringSet(context, "perAppPackages", selected)
                                }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val appIcon by produceState(iconCache[pkg], pkg) {
                                if (value == null) {
                                    value = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val drawable =
                                                context.packageManager.getApplicationIcon(pkg)
                                            val bmp = Bitmap.createBitmap(
                                                96, 96, Bitmap.Config.ARGB_8888,
                                            )
                                            val canvas = android.graphics.Canvas(bmp)
                                            drawable.setBounds(0, 0, 96, 96)
                                            drawable.draw(canvas)
                                            bmp.asImageBitmap()
                                        }.getOrNull()
                                    }
                                    iconCache[pkg] = value
                                }
                            }
                            Box(
                                modifier = Modifier.size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(NexColors.SurfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (appIcon != null) {
                                    Image(
                                        bitmap = appIcon!!, contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                    )
                                } else {
                                    Icon(
                                        painterResource(R.drawable.ic_tabler_apps), null,
                                        tint = NexColors.TextSecondary,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.size(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(pkg, fontSize = 11.sp, color = NexColors.TextSecondary)
                            }
                            // Row carries the toggle semantics; keep the
                            // switch visual/touch-only to avoid a duplicate
                            // accessibility toggle inside the merged row.
                            Box(modifier = Modifier.clearAndSetSemantics { }) {
                                NexSwitch(isOn) { on ->
                                    selected = if (on) selected + pkg else selected - pkg
                                    Settings.putStringSet(context, "perAppPackages", selected)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/* ---------------- Shared screen titles ---------------- */

