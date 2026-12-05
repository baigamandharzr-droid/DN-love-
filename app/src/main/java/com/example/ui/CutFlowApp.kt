package com.example.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.screens.ApiAndToolsScreen
import com.example.ui.screens.EditingProgressScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PreviewEditorScreen
import com.example.ui.screens.StudioHomeScreen
import com.example.ui.theme.CyanTeal
import com.example.ui.theme.GraphiteSurface

object CutFlowRoutes {
    const val STUDIO = "studio"
    const val LIBRARY = "library"
    const val APIS = "apis"
    const val PROGRESS = "progress/{projectId}"
    const val PREVIEW = "preview/{projectId}"

    fun progressRoute(projectId: String) = "progress/$projectId"
    fun previewRoute(projectId: String) = "preview/$projectId"
}

private data class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_DESTINATIONS = listOf(
    TopDestination(CutFlowRoutes.STUDIO, "Studio", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    TopDestination(CutFlowRoutes.LIBRARY, "Library", Icons.Rounded.FolderCopy, Icons.Outlined.FolderCopy),
    TopDestination(CutFlowRoutes.APIS, "APIs & Tools", Icons.Rounded.Tune, Icons.Outlined.Tune)
)

@OptIn(UnstableApi::class)
@Composable
fun CutFlowApp(
    studioViewModel: StudioViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: CutFlowRoutes.STUDIO

    val dashboard by studioViewModel.dashboardState.collectAsStateWithLifecycle()
    val pipelineState by studioViewModel.pipelineState.collectAsStateWithLifecycle()
    val exportState by studioViewModel.exportState.collectAsStateWithLifecycle()
    val draftId by studioViewModel.importedDraftProjectId.collectAsStateWithLifecycle()
    val isImporting by studioViewModel.isImporting.collectAsStateWithLifecycle()
    val regeneratingCueId by studioViewModel.regeneratingCueId.collectAsStateWithLifecycle()
    val bannerMessage by studioViewModel.statusBanner.collectAsStateWithLifecycle()

    val isTopLevel = currentRoute in setOf(CutFlowRoutes.STUDIO, CutFlowRoutes.LIBRARY, CutFlowRoutes.APIS)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar(
                        containerColor = GraphiteSurface,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        launchSingleTop = true
                                        restoreState = true
                                        popUpTo(CutFlowRoutes.STUDIO) { saveState = true }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                        tint = if (selected) CyanTeal else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail(containerColor = GraphiteSurface) {
                        TOP_DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        launchSingleTop = true
                                        restoreState = true
                                        popUpTo(CutFlowRoutes.STUDIO) { saveState = true }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = CutFlowRoutes.STUDIO,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(CutFlowRoutes.STUDIO) {
                        val draftProject = dashboard.projects.firstOrNull { it.id == draftId }
                        StudioHomeScreen(
                            dashboard = dashboard,
                            draftProject = draftProject,
                            isImporting = isImporting,
                            bannerMessage = bannerMessage,
                            onDismissBanner = studioViewModel::clearBanner,
                            onVideoPicked = { uri -> studioViewModel.importVideo(uri) },
                            onOneClickAutoEdit = { id ->
                                studioViewModel.runAutoEdit(id)
                                navController.navigate(CutFlowRoutes.progressRoute(id))
                            },
                            onOpenProjectPreview = { id ->
                                navController.navigate(CutFlowRoutes.previewRoute(id))
                            },
                            onLanguageChange = studioViewModel::setLanguageMode,
                            onBrollModeChange = studioViewModel::setBrollMode,
                            onSubtitleStyleChange = studioViewModel::setSubtitleStyle,
                            onMusicMoodChange = studioViewModel::setMusicMood,
                            onToggleAutoSilence = studioViewModel::setAutoRemoveSilences,
                            onOpenApiGuide = {
                                navController.navigate(CutFlowRoutes.APIS) { launchSingleTop = true }
                            },
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }

                    composable(CutFlowRoutes.LIBRARY) {
                        LibraryScreen(
                            projects = dashboard.projects,
                            folders = dashboard.folders,
                            onOpenPreview = { id ->
                                navController.navigate(CutFlowRoutes.previewRoute(id))
                            },
                            onRunAutoEdit = { id ->
                                studioViewModel.runAutoEdit(id)
                                navController.navigate(CutFlowRoutes.progressRoute(id))
                            },
                            onCreateFolder = studioViewModel::createFolder,
                            onRenameProject = studioViewModel::renameProject,
                            onMoveToFolder = studioViewModel::moveProjectToFolder,
                            onToggleFavorite = studioViewModel::toggleFavorite,
                            onDeleteProject = studioViewModel::deleteProject,
                            onGoToStudio = {
                                navController.navigate(CutFlowRoutes.STUDIO) { launchSingleTop = true }
                            },
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }

                    composable(CutFlowRoutes.APIS) {
                        ApiAndToolsScreen(
                            dashboard = dashboard,
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }

                    composable(
                        route = CutFlowRoutes.PROGRESS,
                        arguments = listOf(navArgument("projectId") { type = NavType.StringType })
                    ) { entry ->
                        val projectId = entry.arguments?.getString("projectId").orEmpty()
                        EditingProgressScreen(
                            projectId = projectId,
                            pipelineState = pipelineState,
                            onCompleted = { completedId ->
                                studioViewModel.resetPipelineState()
                                navController.navigate(CutFlowRoutes.previewRoute(completedId)) {
                                    popUpTo(CutFlowRoutes.progressRoute(projectId)) { inclusive = true }
                                }
                            },
                            onRetry = { studioViewModel.runAutoEdit(it) },
                            onCancel = {
                                studioViewModel.cancelAutoEdit()
                                navController.popBackStack()
                            },
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }

                    composable(
                        route = CutFlowRoutes.PREVIEW,
                        arguments = listOf(navArgument("projectId") { type = NavType.StringType })
                    ) { entry ->
                        val projectId = entry.arguments?.getString("projectId").orEmpty()
                        val project by studioViewModel.observeProject(projectId).collectAsState()
                        PreviewEditorScreen(
                            project = project,
                            capabilities = dashboard.capabilities,
                            exportState = exportState,
                            regeneratingCueId = regeneratingCueId,
                            buildPreviewComposition = studioViewModel::buildPreviewComposition,
                            onUpdateTimeline = studioViewModel::updateTimeline,
                            onRegenerateBrollAi = studioViewModel::regenerateBrollVisual,
                            onReRunAiEdit = { id ->
                                studioViewModel.runAutoEdit(id)
                                navController.navigate(CutFlowRoutes.progressRoute(id)) {
                                    popUpTo(CutFlowRoutes.previewRoute(projectId)) { inclusive = true }
                                }
                            },
                            onExportMp4 = studioViewModel::exportProject,
                            onCancelExport = studioViewModel::cancelExport,
                            onDismissExport = studioViewModel::resetExportState,
                            onBack = { navController.popBackStack() },
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }
                }
            }
        }
    }
}
