package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesomeMosaic
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.db.BotEntity
import com.example.ui.screens.BotControlScreen
import com.example.ui.screens.CodeEditorScreen
import com.example.ui.screens.CreateBotScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.LibraryManagerScreen
import com.example.ui.screens.TemplatesScreen
import com.example.ui.theme.BotFactoryTheme
import com.example.ui.viewmodel.MainViewModel

object AppRoutes {
  const val DASHBOARD = "dashboard"
  const val TEMPLATES = "templates"
  const val LIBRARIES = "libraries"
  const val CREATE_BOT = "create_bot?templateId={templateId}"
  const val BOT_CONTROL = "bot_control/{botId}"
  const val CODE_EDITOR = "code_editor/{botId}?filePath={filePath}"

  fun createBot(templateId: String? = null): String =
    if (templateId != null) "create_bot?templateId=${Uri.encode(templateId)}"
    else "create_bot?templateId="

  fun botControl(botId: String): String = "bot_control/${Uri.encode(botId)}"

  fun codeEditor(botId: String, filePath: String? = null): String =
    if (filePath != null) "code_editor/${Uri.encode(botId)}?filePath=${Uri.encode(filePath)}"
    else "code_editor/${Uri.encode(botId)}?filePath="
}

private data class TopLevelDestination(
  val route: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector
)

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val viewModel: MainViewModel = viewModel()
      val isDarkTheme by viewModel.isDarkTheme.collectAsStateWithLifecycle()

      BotFactoryTheme(darkTheme = isDarkTheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          BotFactoryRoot(viewModel = viewModel, isDarkTheme = isDarkTheme)
        }
      }
    }
  }
}

@Composable
fun BotFactoryRoot(
  viewModel: MainViewModel,
  isDarkTheme: Boolean
) {
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }

  val allBots by viewModel.allBots.collectAsStateWithLifecycle()
  val recentBots by viewModel.recentBots.collectAsStateWithLifecycle()
  val stats by viewModel.stats.collectAsStateWithLifecycle()
  val liveStates by viewModel.liveStates.collectAsStateWithLifecycle()
  val isAutoSave by viewModel.isAutoSaveEnabled.collectAsStateWithLifecycle()
  val packages by viewModel.packages.collectAsStateWithLifecycle()
  val envInfo by viewModel.envInfo.collectAsStateWithLifecycle()
  val isPackagesLoading by viewModel.isPackagesLoading.collectAsStateWithLifecycle()
  val installProgress by viewModel.installProgress.collectAsStateWithLifecycle()
  val searchResult by viewModel.searchResult.collectAsStateWithLifecycle()
  val packageLogs by viewModel.packageLogs.collectAsStateWithLifecycle()
  val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
  val blockedAttempts by viewModel.blockedAttempts.collectAsStateWithLifecycle()
  val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
  val isTerminalRunning by viewModel.isTerminalRunning.collectAsStateWithLifecycle()
  val pythonVersion by viewModel.pythonVersion.collectAsStateWithLifecycle()
  val nativeCatalog by viewModel.nativeCatalog.collectAsStateWithLifecycle()
  val repositories by viewModel.repositories.collectAsStateWithLifecycle()
  val botDependencyReports by viewModel.botDependencyReports.collectAsStateWithLifecycle()
  val isBotDepsSyncing by viewModel.isBotDepsSyncing.collectAsStateWithLifecycle()
  val hasStoragePermission by viewModel.hasStoragePermission.collectAsStateWithLifecycle()

  var pendingExportBot by remember { mutableStateOf<BotEntity?>(null) }

  val importZipLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      viewModel.importBotFromZip(uri) { imported ->
        navController.navigate(AppRoutes.botControl(imported.id))
      }
    }
  }

  val exportZipLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/zip")
  ) { uri ->
    val target = pendingExportBot
    if (uri != null && target != null) {
      viewModel.exportBotToZip(target, uri)
    }
    pendingExportBot = null
  }

  LaunchedEffect(Unit) {
    viewModel.toastEvents.collect { msg ->
      snackbarHostState.showSnackbar(msg)
    }
  }

  val topDestinations = remember {
    listOf(
      TopLevelDestination(
        route = AppRoutes.DASHBOARD,
        label = "لوحة التحكم",
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard
      ),
      TopLevelDestination(
        route = AppRoutes.TEMPLATES,
        label = "القوالب",
        selectedIcon = Icons.Rounded.AutoAwesomeMosaic,
        unselectedIcon = Icons.Outlined.AutoAwesomeMosaic
      ),
      TopLevelDestination(
        route = AppRoutes.LIBRARIES,
        label = "المكتبات",
        selectedIcon = Icons.Rounded.Inventory2,
        unselectedIcon = Icons.Outlined.Inventory2
      )
    )
  }

  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route
  val showTopLevelNav = currentRoute in topDestinations.map { it.route }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavRail = maxWidth >= 600.dp

    Scaffold(
      contentWindowInsets = if (showTopLevelNav) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0),
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      floatingActionButton = {
        if (currentRoute == AppRoutes.DASHBOARD) {
          FloatingActionButton(
            onClick = { navController.navigate(AppRoutes.createBot()) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.testTag("fab_create_bot")
          ) {
            Icon(Icons.Rounded.Add, contentDescription = "إنشاء روبوت جديد")
          }
        }
      },
      bottomBar = {
        if (showTopLevelNav && !useNavRail) {
          NavigationBar {
            topDestinations.forEach { dest ->
              val selected = currentRoute == dest.route
              NavigationBarItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(AppRoutes.DASHBOARD) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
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
      }
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
      ) {
        if (showTopLevelNav && useNavRail) {
          NavigationRail {
            topDestinations.forEach { dest ->
              val selected = currentRoute == dest.route
              NavigationRailItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(AppRoutes.DASHBOARD) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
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
          startDestination = AppRoutes.DASHBOARD,
          modifier = Modifier.weight(1f)
        ) {
          composable(AppRoutes.DASHBOARD) {
            DashboardScreen(
              bots = allBots,
              recentBots = recentBots,
              stats = stats,
              liveStates = liveStates,
              isDarkTheme = isDarkTheme,
              pythonVersion = pythonVersion,
              hasStoragePermission = hasStoragePermission,
              onRefreshStoragePermission = { viewModel.refreshStoragePermission() },
              onToggleTheme = { viewModel.toggleTheme(it) },
              onCreateBotClick = { navController.navigate(AppRoutes.createBot()) },
              onImportZipClick = {
                importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
              },
              onOpenBotConsole = { botId -> navController.navigate(AppRoutes.botControl(botId)) },
              onOpenCodeEditor = { botId -> navController.navigate(AppRoutes.codeEditor(botId)) },
              onRunBot = { bot ->
                viewModel.runBot(bot)
                navController.navigate(AppRoutes.botControl(bot.id))
              },
              onStopBot = { botId -> viewModel.stopBot(botId) },
              onDuplicateBot = { bot -> viewModel.duplicateBot(bot) },
              onRenameBot = { botId, newName -> viewModel.renameBot(botId, newName) },
              onExportZip = { bot ->
                pendingExportBot = bot
                val safeName = bot.name.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]"), "_")
                exportZipLauncher.launch("${safeName.ifBlank { "bot" }}.zip")
              },
              onDeleteBot = { bot -> viewModel.deleteBot(bot) },
              onTrustAndRunBot = { bot ->
                viewModel.trustBot(bot.id)
                viewModel.runBot(bot.copy(isTrusted = true))
                navController.navigate(AppRoutes.botControl(bot.id))
              }
            )
          }

          composable(AppRoutes.TEMPLATES) {
            TemplatesScreen(
              onUseTemplate = { tpl ->
                navController.navigate(AppRoutes.createBot(tpl.id))
              }
            )
          }

          composable(AppRoutes.LIBRARIES) {
            LibraryManagerScreen(
              pythonVersion = pythonVersion,
              envInfo = envInfo,
              packages = packages,
              nativeCatalog = nativeCatalog,
              repositories = repositories,
              isLoading = isPackagesLoading,
              installProgress = installProgress,
              searchResult = searchResult,
              installLogs = packageLogs,
              auditLogs = auditLogs,
              blockedAttempts = blockedAttempts,
              terminalLines = terminalLines,
              isTerminalRunning = isTerminalRunning,
              onRefresh = { viewModel.refreshPackages() },
              onSearchPyPi = { viewModel.searchPyPi(it) },
              onClearSearchResult = { viewModel.clearSearchResult() },
              onInstallPackage = { viewModel.installPackage(it) },
              onInstallLocalArchive = { viewModel.installLocalArchive(it) },
              onUpdatePackage = { viewModel.updatePackage(it) },
              onCheckUpdates = { viewModel.checkForUpdates() },
              onRepairPackage = { viewModel.repairPackage(it) },
              onInstallRequirements = { viewModel.installRequirements(it) },
              onUninstallPackage = { viewModel.uninstallPackage(it) },
              onResetEnvironment = { viewModel.resetGlobalEnvironment() },
              onClearWheelCache = { viewModel.clearWheelCache() },
              onRunTerminalCommand = { viewModel.runTerminalCommand(it) },
              onClearTerminal = { viewModel.clearTerminal() },
              onClearLogs = { viewModel.clearPackageLogs() },
              onAddRepository = { name, url -> viewModel.addCustomRepository(name, url) },
              onToggleRepository = { id, enabled -> viewModel.toggleRepository(id, enabled) },
              onRemoveRepository = { id -> viewModel.removeRepository(id) }
            )
          }

          composable(
            route = AppRoutes.CREATE_BOT,
            arguments = listOf(navArgument("templateId") {
              type = NavType.StringType
              nullable = true
              defaultValue = null
            })
          ) { entry ->
            val tplId = entry.arguments?.getString("templateId")?.takeIf { it.isNotBlank() }
            CreateBotScreen(
              initialTemplateId = tplId,
              onBack = { navController.popBackStack() },
              onCreateBot = { name, desc, iconKey, accent, lang, tpl ->
                viewModel.createBot(name, desc, iconKey, accent, lang, tpl) { created ->
                  navController.popBackStack()
                  navController.navigate(AppRoutes.botControl(created.id))
                }
              }
            )
          }

          composable(
            route = AppRoutes.BOT_CONTROL,
            arguments = listOf(navArgument("botId") { type = NavType.StringType })
          ) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            val bot by viewModel.observeBot(botId).collectAsStateWithLifecycle(initialValue = null)
            val logs by viewModel.observeLogs(botId).collectAsStateWithLifecycle(initialValue = emptyList())
            bot?.let { currentBot ->
              BotControlScreen(
                bot = currentBot,
                liveState = liveStates[currentBot.id],
                logs = logs,
                dependencyReport = botDependencyReports[currentBot.id],
                isDepsSyncing = isBotDepsSyncing,
                hasStoragePermission = hasStoragePermission,
                onRefreshStoragePermission = { viewModel.refreshStoragePermission() },
                onScanDependencies = { viewModel.scanBotDependencies(it) },
                onAutoInstallDependencies = { viewModel.autoInstallBotDependencies(it) },
                onClearDependencyLogs = { viewModel.clearBotDependencyLogs(it) },
                onBack = { navController.popBackStack() },
                onRunBot = { viewModel.runBot(it) },
                onStopBot = { viewModel.stopBot(it) },
                onRestartBot = { viewModel.restartBot(it) },
                onClearConsole = { viewModel.clearConsole(it) },
                onTrustBot = { viewModel.trustBot(it) },
                onOpenEditor = { id, filePath ->
                  navController.navigate(AppRoutes.codeEditor(id, filePath))
                },
                onUpdateSettings = { id, ep, timeout, json ->
                  viewModel.updateBotSettings(id, ep, timeout, json)
                },
                onClearLogs = { viewModel.clearBotLogs(it) },
                onExportZip = { b ->
                  pendingExportBot = b
                  val safeName = b.name.replace(Regex("[^a-zA-Z0-9\\u0600-\\u06FF_-]"), "_")
                  exportZipLauncher.launch("${safeName.ifBlank { "bot" }}.zip")
                },
                onDeleteBot = { b ->
                  viewModel.deleteBot(b) { navController.popBackStack() }
                },
                onListFiles = { viewModel.listBotFiles(it) },
                onImportFile = { b, uri -> viewModel.importFileIntoBot(b, uri) },
                onExportFile = { b, rel, uri -> viewModel.exportFileFromBot(b, rel, uri) }
              )
            }
          }

          composable(
            route = AppRoutes.CODE_EDITOR,
            arguments = listOf(
              navArgument("botId") { type = NavType.StringType },
              navArgument("filePath") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
              }
            )
          ) { entry ->
            val botId = entry.arguments?.getString("botId") ?: return@composable
            val filePath = entry.arguments?.getString("filePath")?.takeIf { it.isNotBlank() }
            val bot by viewModel.observeBot(botId).collectAsStateWithLifecycle(initialValue = null)
            bot?.let { currentBot ->
              CodeEditorScreen(
                bot = currentBot,
                initialFilePath = filePath,
                isAutoSaveEnabled = isAutoSave,
                dependencyReport = botDependencyReports[currentBot.id],
                isDepsSyncing = isBotDepsSyncing,
                onScanDependencies = { viewModel.scanBotDependencies(it) },
                onAutoInstallDependencies = { viewModel.autoInstallBotDependencies(it) },
                onToggleAutoSave = { viewModel.setAutoSave(it) },
                onListFiles = { viewModel.listBotFiles(it) },
                onReadFile = { b, rel -> viewModel.readBotFile(b, rel) },
                onWriteFile = { b, rel, content -> viewModel.writeBotFile(b, rel, content) },
                onCreateFile = { b, rel -> viewModel.createBotFile(b, rel) },
                onCreateDir = { b, rel -> viewModel.createBotDir(b, rel) },
                onDeleteEntry = { b, rel -> viewModel.deleteBotFileEntry(b, rel) },
                onRenameEntry = { b, oldRel, newName -> viewModel.renameBotFileEntry(b, oldRel, newName) },
                onImportFile = { b, uri -> viewModel.importFileIntoBot(b, uri) },
                onExportFile = { b, rel, uri -> viewModel.exportFileFromBot(b, rel, uri) },
                onRunBot = { b ->
                  viewModel.runBot(b)
                  navController.navigate(AppRoutes.botControl(b.id)) {
                    popUpTo(AppRoutes.botControl(b.id)) { inclusive = true }
                  }
                },
                onBack = { navController.popBackStack() }
              )
            }
          }
        }
      }
    }
  }
}
