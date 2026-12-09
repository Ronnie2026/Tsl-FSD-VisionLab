package com.tsl.fsd.visionlab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.ui.AnnotateScreen
import com.tsl.fsd.visionlab.ui.DriveScreen
import com.tsl.fsd.visionlab.ui.GatewayScreen
import com.tsl.fsd.visionlab.ui.HelpDialog
import com.tsl.fsd.visionlab.ui.HelpGuideContent
import com.tsl.fsd.visionlab.ui.RoutesScreen
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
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
            NavTab("行车", Icons.Default.DirectionsCar),
            NavTab("标注", Icons.Default.EditNote),
            NavTab("设置", Icons.Default.Settings),
            NavTab("路线", Icons.Default.Route)
        )
    }
    var currentTab by remember { mutableIntStateOf(0) }
    var showHelp by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark),
                title = {
                    Column {
                        Text("Tsl-FSD-VisionLab", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(HelpGuideContent.GUIDE_VERSION, color = TextSecondary, fontSize = 11.sp)
                    }
                },
                actions = {
                    TextButton(onClick = { showHelp = true }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "帮助说明", tint = AccentCyan)
                            Spacer(Modifier.width(4.dp))
                            Text("帮助", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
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
                0 -> DriveScreen(container)
                1 -> AnnotateScreen(container)
                2 -> GatewayScreen(container)
                else -> RoutesScreen(container)
            }
        }
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }
}
