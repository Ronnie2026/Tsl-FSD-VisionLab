package com.tsl.fsd.visionlab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.ui.DatasetsScreen
import com.tsl.fsd.visionlab.ui.DriveScreen
import com.tsl.fsd.visionlab.ui.GatewayScreen
import com.tsl.fsd.visionlab.ui.HelpDialog
import com.tsl.fsd.visionlab.ui.ScenesScreen
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.VisionLabTheme

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appContainer = AppContainer(applicationContext)
        setContent {
            VisionLabTheme {
                VisionLabApp(appContainer)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VisionLabApp(container: AppContainer) {
    val tabs = remember {
        listOf(
            NavTab("检测", Icons.Default.Videocam),
            NavTab("场景", Icons.Default.Route),
            NavTab("数据集", Icons.Default.VideoLibrary),
            NavTab("设置", Icons.Default.Settings)
        )
    }
    var currentTab by remember { mutableIntStateOf(0) }
    var showHelp by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark),
                title = {
                    Text("Tsl-FSD-VisionLab", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                },
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "帮助", tint = AccentCyan)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                tabs.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = currentTab == idx,
                        onClick = { currentTab = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (currentTab) {
                0 -> DriveScreen(container = container, onNavigateToScenes = { currentTab = 1 })
                1 -> ScenesScreen(container)
                2 -> DatasetsScreen(container)
                else -> GatewayScreen(container)
            }
        }
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }
}
