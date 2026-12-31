package com.cuts.editor

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cuts.editor.ui.editor.EditorScreen
import com.cuts.editor.ui.home.HomeScreen
import com.cuts.editor.ui.settings.SettingsScreen
import com.cuts.editor.ui.templates.TemplatesScreen
import com.cuts.editor.ui.theme.CutsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Lets a shortcut, a notification or a test jump straight into a draft.
        val openProject = intent?.getStringExtra(EXTRA_PROJECT_ID)
        // A template or project file tapped in another app. Only on a fresh start: when the
        // screen is rebuilt after a rotation the file has been dealt with already.
        val openFile = intent?.takeIf { savedInstanceState == null && it.action == Intent.ACTION_VIEW }?.data
        setContent { CutsTheme { CutsNav(openProject, openFile) } }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "com.cuts.editor.PROJECT_ID"
    }
}

@Composable
private fun CutsNav(openProject: String?, openFile: Uri?) {
    val nav = rememberNavController()
    // A file handed over by another app is dealt with once, however often the templates
    // screen is visited afterwards.
    var incoming by remember { mutableStateOf(openFile) }
    LaunchedEffect(openProject) {
        if (openProject != null) nav.navigate("editor/$openProject") { launchSingleTop = true }
    }
    LaunchedEffect(openFile) {
        if (openFile != null) nav.navigate("templates") { launchSingleTop = true }
    }
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpen = { id -> nav.navigate("editor/$id") { launchSingleTop = true } },
                onSettings = { nav.navigate("settings") { launchSingleTop = true } },
                onTemplates = { nav.navigate("templates") { launchSingleTop = true } },
            )
        }
        composable("templates") {
            TemplatesScreen(
                openUri = incoming,
                onOpened = { incoming = null },
                onBack = { nav.popBackStack("home", inclusive = false) },
                onOpenProject = { id ->
                    nav.navigate("editor/$id") {
                        launchSingleTop = true
                        // Back from the new project goes to the drafts, where it now is.
                        popUpTo("home")
                    }
                },
            )
        }
        composable("settings") { SettingsScreen(onBack = { nav.popBackStack("home", inclusive = false) }) }
        composable("editor/{id}") { entry ->
            val id = entry.arguments?.getString("id") ?: return@composable
            EditorScreen(projectId = id, onClose = { nav.popBackStack("home", inclusive = false) })
        }
    }
}
