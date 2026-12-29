package com.aether.agent

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aether.agent.ui.AetherViewModel
import com.aether.agent.ui.screens.ActivityTimelineScreen
import com.aether.agent.ui.screens.CommandCenterScreen
import com.aether.agent.ui.screens.ModelManagerScreen
import com.aether.agent.ui.screens.PermissionsWizardScreen
import com.aether.agent.ui.theme.AetherAgentTheme
import com.aether.agent.ui.theme.ObsidianBg
import com.aether.agent.ui.theme.SlateSurface

private sealed class NavTab(val route: String, val label: String) {
    data object Command : NavTab("command", "Command")
    data object Activity : NavTab("activity", "Activity")
    data object Models : NavTab("models", "Models")
    data object Setup : NavTab("setup", "Setup")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AetherAgentTheme {
                val navController = rememberNavController()
                val vm: AetherViewModel = viewModel()
                val backStack by navController.currentBackStackEntryAsState()
                val currentRoute = backStack?.destination?.route

                val tabs = listOf(NavTab.Command, NavTab.Activity, NavTab.Models, NavTab.Setup)

                Scaffold(
                    containerColor = ObsidianBg,
                    bottomBar = {
                        NavigationBar(containerColor = SlateSurface) {
                            tabs.forEach { tab ->
                                val icon = when (tab) {
                                    NavTab.Command -> Icons.Default.Mic
                                    NavTab.Activity -> Icons.Default.History
                                    NavTab.Models -> Icons.Default.Build
                                    NavTab.Setup -> Icons.Default.Checklist
                                }
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(NavTab.Command.route) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = NavTab.Command.route,
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable(NavTab.Command.route) {
                            CommandCenterScreen(
                                viewModel = vm,
                                onOpenPermissionsWizard = { navController.navigate(NavTab.Setup.route) }
                            )
                        }
                        composable(NavTab.Activity.route) {
                            ActivityTimelineScreen(viewModel = vm)
                        }
                        composable(NavTab.Models.route) {
                            ModelManagerScreen(viewModel = vm)
                        }
                        composable(NavTab.Setup.route) {
                            PermissionsWizardScreen(viewModel = vm)
                        }
                    }
                }
            }
        }
    }
}
