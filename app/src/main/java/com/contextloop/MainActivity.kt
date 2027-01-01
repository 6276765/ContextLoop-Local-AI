package com.contextloop

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.contextloop.feature.dashboard.DashboardScreen
import com.contextloop.feature.dashboard.DashboardViewModel
import com.contextloop.feature.lessons.LessonDetailScreen
import com.contextloop.feature.lessons.LessonDetailViewModel
import com.contextloop.feature.player.PlayerScreen
import com.contextloop.feature.player.PlayerViewModel
import com.contextloop.feature.settings.SettingsScreen
import com.contextloop.feature.settings.SettingsViewModel
import com.contextloop.ui.theme.ContextLoopTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ContextLoopApp).container

        setContent {
            ContextLoopTheme {
                RequestNotificationPermissionIfNeeded()
                ContextLoopNavHost(container)
            }
        }
    }
}

@Composable
private fun RequestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

private object Routes {
    const val DASHBOARD = "dashboard"
    const val LESSON_DETAIL = "lesson/{lessonId}"
    const val PLAYER = "player/{lessonId}"
    const val SETTINGS = "settings"

    fun lessonDetail(lessonId: String) = "lesson/$lessonId"
    fun player(lessonId: String) = "player/$lessonId"
}

@Composable
private fun ContextLoopNavHost(container: AppContainer) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.DASHBOARD) {
        composable(Routes.DASHBOARD) {
            val vm: DashboardViewModel = viewModel(
                factory = DashboardViewModel.factory(container.lessonRepository)
            )
            val state by vm.uiState.collectAsStateWithLifecycle()

            DashboardScreen(
                state = state,
                onCreateLesson = { name ->
                    vm.createLesson(name) { newId ->
                        navController.navigate(Routes.lessonDetail(newId))
                    }
                },
                onRenameLesson = vm::renameLesson,
                onDuplicateLesson = vm::duplicateLesson,
                onDeleteLesson = vm::deleteLesson,
                onLoadSample = vm::loadSampleLesson,
                onConsumeSnack = vm::consumeSnack,
                onOpenLesson = { id -> navController.navigate(Routes.lessonDetail(id)) },
                onPlayLesson = { id -> navController.navigate(Routes.player(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }

        composable(
            route = Routes.LESSON_DETAIL,
            arguments = listOf(navArgument("lessonId") { type = NavType.StringType })
        ) { entry ->
            val lessonId = entry.arguments?.getString("lessonId").orEmpty()
            val vm: LessonDetailViewModel = viewModel(
                factory = LessonDetailViewModel.factory(
                    lessonId = lessonId,
                    repository = container.lessonRepository,
                    aiProvider = container.aiProvider,
                    validator = container.sentenceValidator,
                    settingsStore = container.settingsStore
                )
            )
            val state by vm.uiState.collectAsStateWithLifecycle()

            LessonDetailScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onPlay = { navController.navigate(Routes.player(lessonId)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onAddVocab = vm::addVocabulary,
                onImportBulk = vm::importBulk,
                onUpdateVocab = vm::updateVocabulary,
                onDeleteVocab = vm::deleteVocabulary,
                onMoveVocab = vm::moveVocabulary,
                onAddManualSentence = vm::addManualSentence,
                onDeleteSentence = vm::deleteSentence,
                onGenerateForItem = vm::generateForItem,
                onGenerateMissing = vm::generateMissingForLesson,
                onResetProgress = vm::resetProgress,
                onConsumeSnack = vm::consumeSnack
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument("lessonId") { type = NavType.StringType })
        ) { entry ->
            val lessonId = entry.arguments?.getString("lessonId").orEmpty()
            val vm: PlayerViewModel = viewModel(
                factory = PlayerViewModel.factory(
                    lessonId = lessonId,
                    playbackController = container.playbackManager,
                    settingsStore = container.settingsStore
                )
            )
            val state by vm.uiState.collectAsStateWithLifecycle()

            PlayerScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onTogglePlayPause = vm::togglePlayPause,
                onNext = vm::next,
                onPrevious = vm::previous,
                onToggleTranslation = vm::toggleTranslation,
                onSelectMode = vm::setMode,
                onChangeSpeed = vm::updateSpeed,
                onChangePauseMs = vm::updatePauseMs
            )
        }

        composable(Routes.SETTINGS) {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    settingsStore = container.settingsStore,
                    aiProvider = container.aiProvider,
                    audioEngine = container.audioEngine,
                    localModelManager = container.localModelManager
                )
            )
            val state by vm.uiState.collectAsStateWithLifecycle()

            SettingsScreen(
                state = state,
                onBack = { navController.popBackStack() },
                onSaveAi = vm::saveAiConfig,
                onTestAi = vm::testAiConnection,
                onDownloadLocalModel = vm::downloadLocalModel,
                onUpdateAudio = vm::saveAudio,
                onPreviewVoice = vm::previewVoice,
                onUpdateContent = vm::saveContentPolicy,
                onConsumeSnack = vm::consumeSnack
            )
        }
    }
}
