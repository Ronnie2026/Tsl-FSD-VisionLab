package com.tsl.fsd.visionlab

import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.ui.DatasetsScreen
import com.tsl.fsd.visionlab.ui.DriveScreen
import com.tsl.fsd.visionlab.ui.GatewayScreen
import com.tsl.fsd.visionlab.ui.HelpDialog
import com.tsl.fsd.visionlab.ui.ScenesScreen
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.AppTheme
import com.tsl.fsd.visionlab.ui.theme.Moonlight
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.VisionLabTheme
import com.tsl.fsd.visionlab.ui.theme.glassSurface

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        appContainer = AppContainer(applicationContext)
        val appearance = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(AppTheme.fromKey(appearance.getString("theme", null))) }
            LaunchedEffect(theme) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = theme == AppTheme.MOON
                    isAppearanceLightNavigationBars = theme == AppTheme.MOON
                }
            }
            VisionLabTheme(theme) {
                VisionLabApp(appContainer) { selected ->
                    theme = selected
                    appearance.edit().putString("theme", selected.key).apply()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::appContainer.isInitialized) {
            appContainer.release()
        }
    }
}

@Composable
private fun VisionLabApp(container: AppContainer, onThemeChange: (AppTheme) -> Unit) {
    val tabs = remember {
        listOf(
            NavTab("识别", Icons.Outlined.Videocam),
            NavTab("场景", Icons.Outlined.Route),
            NavTab("设置", Icons.Outlined.Settings)
        )
    }
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var showHelp by remember { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(if (Moonlight)
                listOf(Color(0xFFE5EFFC), BgDark, Color(0xFFEAF0FA))
                else listOf(Color(0xFF17243B), BgDark, Color(0xFF101C2F))))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        containerColor = Color.Transparent,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 12.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("VisionLab", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (landscape) FloatingNavigation(tabs, currentTab, compact = true) { currentTab = it }
                }
                if (currentTab == tabs.lastIndex) {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "帮助", tint = TextSecondary)
                    }
                } else if (landscape) {
                    Box(Modifier.width(48.dp))
                }
            }
        },
        bottomBar = {
            if (!landscape) FloatingNavigation(tabs, currentTab) { currentTab = it }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (currentTab) {
                0 -> DriveScreen(container = container, onNavigateToScenes = { currentTab = 1 })
                1 -> RoutesWorkspace(container)
                else -> GatewayScreen(container, onThemeChange)
            }
        }
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }
}

@Composable
private fun RoutesWorkspace(container: AppContainer) {
    var parentRoute by remember { mutableStateOf<OrbRoutePack?>(null) }
    var recordingScene by remember { mutableStateOf<SceneRecord?>(null) }
    var editingPack by remember { mutableStateOf<OrbRoutePack?>(null) }
    var showLibrary by rememberSaveable { mutableStateOf(false) }
    val scene = recordingScene
    if (scene != null || editingPack != null || showLibrary) {
        DatasetsScreen(container, recordingScene = scene, parentRoute = parentRoute, editingPack = editingPack, onExit = {
            recordingScene = null
            parentRoute = null
            editingPack = null
            showLibrary = false
        })
    } else {
        ScenesScreen(
            container,
            onRecord = { target, parent -> recordingScene = target; parentRoute = parent },
            onEdit = { editingPack = it },
            onOpenLibrary = { showLibrary = true }
        )
    }
}

@Composable
private fun FloatingNavigation(
    tabs: List<NavTab>,
    currentTab: Int,
    compact: Boolean = false,
    onSelect: (Int) -> Unit
) {
    val selection by animateFloatAsState(
        targetValue = currentTab.toFloat(),
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 430f),
        label = "Navigation selection"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (compact) Modifier else Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = if (compact) 360.dp else 420.dp)
                .fillMaxWidth()
                .glassSurface(radius = 24.dp, elevation = 12.dp)
                .padding(3.dp)
                .selectableGroup()
        ) {
            val tabWidth = maxWidth / tabs.size
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = tabWidth * selection)
                    .width(tabWidth)
                    .height(40.dp)
                    .padding(horizontal = 3.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0x507EB0F1), Color(0x2083B3F2))),
                        CircleShape
                    )
                    .border(1.dp, Color(0x3EB8D7FF), CircleShape)
            )
            Row(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, tab ->
                    val selected = currentTab == index
                    val tint = if (selected) AccentCyan else TextSecondary
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(CircleShape)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                        Text(tab.label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
}
