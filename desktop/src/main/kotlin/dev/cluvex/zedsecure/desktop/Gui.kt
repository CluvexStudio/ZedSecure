package dev.cluvex.zedsecure.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import dev.cluvex.zedsecure.ui.platform.DesktopBack
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import kotlinx.coroutines.launch
import coil3.compose.setSingletonImageLoaderFactory
import coil3.svg.SvgDecoder
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.domain.model.AppLanguage
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.state_connected
import dev.cluvex.zedsecure.shared.resources.state_connecting
import dev.cluvex.zedsecure.shared.resources.state_disconnecting
import dev.cluvex.zedsecure.shared.resources.state_error
import dev.cluvex.zedsecure.shared.resources.state_idle
import dev.cluvex.zedsecure.shared.resources.action_connect
import dev.cluvex.zedsecure.shared.resources.action_disconnect
import dev.cluvex.zedsecure.shared.resources.tray_server
import dev.cluvex.zedsecure.shared.resources.tray_mode
import dev.cluvex.zedsecure.shared.resources.tray_copy_proxy
import dev.cluvex.zedsecure.shared.resources.tray_show
import dev.cluvex.zedsecure.shared.resources.tray_hide
import dev.cluvex.zedsecure.shared.resources.tray_quit
import dev.cluvex.zedsecure.shared.resources.tray_missing_gnome
import dev.cluvex.zedsecure.shared.resources.tray_missing_minimized
import dev.cluvex.zedsecure.shared.resources.mode_system_proxy
import dev.cluvex.zedsecure.shared.resources.mode_socks
import dev.cluvex.zedsecure.shared.resources.mode_tun
import dev.cluvex.zedsecure.shared.resources.tray_all_servers
import dev.cluvex.zedsecure.shared.resources.ic_tray_connected
import dev.cluvex.zedsecure.shared.resources.ic_tray_connecting
import dev.cluvex.zedsecure.shared.resources.ic_tray_disconnected
import dev.cluvex.zedsecure.shared.resources.ic_zed_mark
import dev.cluvex.zedsecure.shared.resources.zsx_expired
import dev.cluvex.zedsecure.shared.resources.zsx_invalid
import dev.cluvex.zedsecure.shared.resources.zsx_legacy
import dev.cluvex.zedsecure.core.VaultImportBus
import dev.cluvex.zedsecure.crypto.ZsxLegacyException
import org.jetbrains.compose.resources.getString
import dev.cluvex.zedsecure.domain.config.LocalProxy
import dev.cluvex.zedsecure.domain.model.RenderingMode
import dev.cluvex.zedsecure.domain.model.RunMode
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import dev.cluvex.zedsecure.desktop.core.Os
import dev.cluvex.zedsecure.desktop.core.TunMode
import dev.cluvex.zedsecure.desktop.platform.AdminPassword
import dev.cluvex.zedsecure.desktop.platform.DesktopKeyValueStore
import dev.cluvex.zedsecure.desktop.platform.DesktopProbe
import dev.cluvex.zedsecure.desktop.platform.DesktopPlatform
import dev.cluvex.zedsecure.desktop.platform.DesktopSettings
import dev.cluvex.zedsecure.desktop.platform.DesktopVpn
import dev.cluvex.zedsecure.desktop.platform.SingleInstance
import dev.cluvex.zedsecure.domain.model.ThemeMode
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.ui.MainScaffold
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.theme.LocalMotionBudget
import dev.cluvex.zedsecure.ui.theme.MotionBudget
import dev.cluvex.zedsecure.ui.theme.ZedSecureTheme
import androidx.compose.ui.platform.LocalWindowInfo
import java.awt.GraphicsEnvironment

private val configRepository by lazy { ConfigRepository(DesktopKeyValueStore("configs", durable = true)) }
private val desktopSettings by lazy { DesktopSettings(DesktopKeyValueStore("settings")) }

private val WIN_W = 420.dp
private val WIN_H = 860.dp
private val WIN_MIN_H = 480.dp
private val SCREEN_MARGIN = 16.dp

private fun fittedWindowHeight(): Dp {
    val usable = runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.height }
        .getOrNull()?.takeIf { it > 0 } ?: return WIN_H
    return minOf(WIN_H, maxOf(WIN_MIN_H, usable.dp - SCREEN_MARGIN))
}

private const val TRAY_SERVERS = 30
private const val TRAY_HOST_RETRIES = 24
private const val TRAY_HOST_RETRY_MS = 5_000L
private const val TRAY_HOST_PATIENCE = 6
private const val START_IN_TRAY = "--tray"
private const val TRAY_SPEED_MS = 5_000L

fun main(args: Array<String>) {
    if (args.firstOrNull() == dev.cluvex.zedsecure.desktop.core.WindowsHelper.FLAG) {
        dev.cluvex.zedsecure.desktop.core.WindowsHelper.serve(args.drop(1))
        return
    }
    if (args.firstOrNull() == "--version") {
        println("ZedSecure $BUILD_VERSION")
        return
    }
    if (!SingleInstance.claim()) {
        println("ZedSecure is already running; its window was brought to the front")
        return
    }
    AppInfo.versionName = BUILD_VERSION
    dev.cluvex.zedsecure.desktop.core.PrivateDirs.dropSharedLeftover()
    dev.cluvex.zedsecure.core.SshHostKeys.attach(DesktopKeyValueStore("ssh-keys", durable = true))
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { DesktopVpn.shutdown() } })

    val rendering = DesktopRendering.apply(
        runCatching { desktopSettings.settings.value.renderingMode }.getOrDefault(RenderingMode.Auto),
        args,
    )
    LogBus.append(
        "I/Desktop rendering: ${if (rendering.software) "software" else "graphics card"} " +
            "(${rendering.source.name.lowercase()}, automatic would pick ${rendering.automatic.name})",
    )

    runCatching {
        desktopSettings.settings.value.language.tag?.let {
            java.util.Locale.setDefault(latinDigits(it))
        }
    }

    val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    wireDesktopServices(configRepository, desktopSettings, background)
    DesktopVpn.repairLeftovers()
    val startHidden = desktopSettings.settings.value.startInTray || START_IN_TRAY in args
    if (desktopSettings.settings.value.autoConnectOnBoot && configRepository.activeProfile() != null) {
        LogBus.append("I/Desktop connecting at start")
        DesktopVpn.toggle(configRepository)
    }

    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
        while (true) {
            val s = desktopSettings.settings.value
            runCatching { dev.cluvex.zedsecure.data.config.SubscriptionAutoUpdate.runDue(configRepository, s) }
            kotlinx.coroutines.delay(15 * 60 * 1000L)
        }
    }
    if (Os.current == Os.LINUX) LinuxDesktop.claimWindowClass()
    application {
        setSingletonImageLoaderFactory { ctx ->
            ImageLoader.Builder(ctx).components { add(SvgDecoder.Factory()) }.build()
        }

        var nativeTrayHost by remember {
            mutableStateOf(
                when (Os.current) {
                    Os.LINUX -> LinuxDesktop.trayHostAvailable() && LinuxDesktop.nativeTrayLoads()
                    Os.WINDOWS -> WindowsDesktop.nativeTrayLoads()
                    else -> false
                },
            )
        }
        var trayMissing by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (nativeTrayHost) return@LaunchedEffect
            if (Os.current != Os.LINUX) {
                trayMissing = true
                return@LaunchedEffect
            }
            repeat(TRAY_HOST_RETRIES) { attempt ->
                if (attempt == TRAY_HOST_PATIENCE) trayMissing = true
                kotlinx.coroutines.delay(TRAY_HOST_RETRY_MS)
                val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    LinuxDesktop.trayHostAvailable() && LinuxDesktop.nativeTrayLoads()
                }
                if (found) {
                    nativeTrayHost = true
                    return@LaunchedEffect
                }
            }
        }
        var nativeTrayFailed by remember { mutableStateOf(false) }
        val nativeTray = nativeTrayHost && !nativeTrayFailed
        val trayAvailable = remember(nativeTray) {
            nativeTray || java.awt.SystemTray.isSupported() && runCatching {
                val st = java.awt.SystemTray.getSystemTray()
                val img = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                val probe = java.awt.TrayIcon(img)
                st.add(probe); st.remove(probe); true
            }.getOrDefault(false)
        }
        var windowVisible by remember { mutableStateOf(!startHidden) }
        LaunchedEffect(trayMissing, trayAvailable) {
            if (trayMissing && !trayAvailable) windowVisible = true
        }
        var raiseWindow by remember { mutableStateOf(0) }
        val noTrayNotice = stringResource(Res.string.tray_missing_minimized)
        val noTrayGnomeHint = stringResource(Res.string.tray_missing_gnome)
        var noTrayNoticeShown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            SingleInstance.showRequests.collect {
                windowVisible = true
                raiseWindow++
            }
        }
        val status by remember {
            VpnManager.status.map { RootStatus(it.state, it.serverName, it.error) }.distinctUntilChanged()
        }.collectAsState(VpnManager.status.value.let { RootStatus(it.state, it.serverName, it.error) })
        val passwordWanted by AdminPassword.request.collectAsState()
        LaunchedEffect(passwordWanted) {
            if (passwordWanted != null) {
                windowVisible = true
                raiseWindow++
            }
        }
        val connecting = status.state == ConnectionState.Connecting || status.state == ConnectionState.Disconnecting
        val connected = status.state == ConnectionState.Connected
        val trayScope = rememberCoroutineScope()

        fun reconnectIfRunning() {
            val state = VpnManager.status.value.state
            if (state != ConnectionState.Connected && state != ConnectionState.Connecting) return
            trayScope.launch {
                DesktopVpn.stop()
                kotlinx.coroutines.withTimeoutOrNull(15_000) {
                    VpnManager.status.first { it.state == ConnectionState.Idle }
                } ?: return@launch
                DesktopVpn.toggle(configRepository)
            }
        }

        fun importLockedConfig() {
            trayScope.launch {
                val pick = DesktopPlatform.pickFileBytes() ?: return@launch
                val peeked = runCatching { configRepository.peekLocked(pick.bytes) }
                val meta = peeked.getOrNull()
                when {
                    meta == null -> DesktopPlatform.toast(
                        getString(
                            if (peeked.exceptionOrNull() is ZsxLegacyException) Res.string.zsx_legacy
                            else Res.string.zsx_invalid,
                        ),
                    )
                    meta.isExpired -> DesktopPlatform.toast(getString(Res.string.zsx_expired))
                    else -> VaultImportBus.request(pick.bytes, meta)
                }
            }
        }

        if (trayAvailable) {
            val trayState = rememberTrayState()
            val profiles by configRepository.profiles.collectAsState()
            val activeId by configRepository.activeId.collectAsState()
            val settings by desktopSettings.settings.collectAsState()
            var previous by remember { mutableStateOf(status.state) }
            LaunchedEffect(status.state) {
                val was = previous
                previous = status.state
                val notice = when {
                    status.state == ConnectionState.Connected && was != ConnectionState.Connected ->
                        Notification("ZedSecure", "Connected · ${status.serverName ?: "tunnel up"}", Notification.Type.Info)
                    status.state == ConnectionState.Error ->
                        Notification(
                            "ZedSecure",
                            "Could not connect" + (status.error?.takeIf { it.isNotBlank() }?.let { ": ${it.take(140)}" } ?: ""),
                            Notification.Type.Error,
                        )
                    status.state == ConnectionState.Idle && was == ConnectionState.Disconnecting ->
                        Notification("ZedSecure", "Disconnected", Notification.Type.None)
                    else -> null
                }
                notice?.let {
                    when {
                        !nativeTray -> trayState.sendNotification(it)
                        Os.current == Os.WINDOWS -> WindowsDesktop.notify(it.title, it.message)
                        else -> LinuxDesktop.notify(it.title, it.message)
                    }
                }
            }
            val stateConnected = stringResource(Res.string.state_connected)
            val stateConnecting = stringResource(Res.string.state_connecting)
            val stateDisconnecting = stringResource(Res.string.state_disconnecting)
            val stateError = stringResource(Res.string.state_error)
            val stateIdle = stringResource(Res.string.state_idle)
            val labelConnect = stringResource(Res.string.action_connect)
            val labelDisconnect = stringResource(Res.string.action_disconnect)
            val labelServer = stringResource(Res.string.tray_server)
            val labelMode = stringResource(Res.string.tray_mode)
            val labelCopyProxy = stringResource(Res.string.tray_copy_proxy)
            val labelShow = stringResource(Res.string.tray_show)
            val labelHide = stringResource(Res.string.tray_hide)
            val labelQuit = stringResource(Res.string.tray_quit)
            val modeSystem = stringResource(Res.string.mode_system_proxy)
            val modeSocks = stringResource(Res.string.mode_socks)
            val modeTun = stringResource(Res.string.mode_tun)
            val allServers = stringResource(Res.string.tray_all_servers, profiles.size)
            val statusLine = when {
                connected -> listOfNotNull(stateConnected, status.serverName?.takeIf { it.isNotBlank() }).joinToString(" · ")
                status.state == ConnectionState.Connecting -> stateConnecting
                status.state == ConnectionState.Disconnecting -> stateDisconnecting
                status.state == ConnectionState.Error -> stateError
                else -> stateIdle
            }
            var speeds by remember { mutableStateOf("") }
            LaunchedEffect(connected) {
                if (!connected) {
                    speeds = ""
                    return@LaunchedEffect
                }
                while (true) {
                    val live = VpnManager.status.value
                    speeds = "↓ ${humanBps(live.downloadBps)}   ↑ ${humanBps(live.uploadBps)}"
                    kotlinx.coroutines.delay(TRAY_SPEED_MS)
                }
            }
            val tip = buildString {
                append("ZedSecure · ").append(statusLine)
                if (connected && speeds.isNotEmpty()) append("\n").append(speeds)
            }
            val active = profiles.firstOrNull { it.id == activeId }
            val shown = (listOfNotNull(active) + profiles.filter { it.id != activeId }).take(TRAY_SERVERS)
            val proxyPort = VpnManager.activeSocksPort ?: LocalProxy.SOCKS_PORT
            val entries = buildList {
                add(TrayEntry.Action(statusLine, enabled = false))
                if (connected && speeds.isNotEmpty()) add(TrayEntry.Action(speeds, enabled = false))
                add(TrayEntry.Separator)
                add(
                    TrayEntry.Action(
                        if (connected || connecting) labelDisconnect else labelConnect,
                        enabled = status.state != ConnectionState.Disconnecting,
                    ) { DesktopVpn.toggle(configRepository) },
                )
                if (profiles.isNotEmpty()) {
                    add(
                        TrayEntry.Sub(
                            labelServer,
                            shown.map { profile ->
                                TrayEntry.Check(profile.name.take(48), checked = profile.id == activeId) {
                                    if (profile.id != activeId) {
                                        configRepository.setActive(profile.id)
                                        reconnectIfRunning()
                                    }
                                }
                            } + if (profiles.size > shown.size) {
                                listOf(
                                    TrayEntry.Separator,
                                    TrayEntry.Action(allServers) { windowVisible = true; raiseWindow++ },
                                )
                            } else {
                                emptyList()
                            },
                        ),
                    )
                }
                add(
                    TrayEntry.Sub(
                        labelMode,
                        listOfNotNull(
                            RunMode.SystemProxy to modeSystem,
                            RunMode.ProxyOnly to modeSocks,
                            (RunMode.Vpn to modeTun).takeIf { TunMode.supported() },
                        ).map { (mode, label) ->
                            TrayEntry.Check(label, checked = settings.runMode == mode) {
                                if (settings.runMode != mode) {
                                    desktopSettings.update { it.copy(runMode = mode) }
                                    reconnectIfRunning()
                                }
                            }
                        },
                    ),
                )
                add(TrayEntry.Action("$labelCopyProxy · 127.0.0.1:$proxyPort") {
                    DesktopPlatform.copyToClipboard("127.0.0.1:$proxyPort")
                })
                add(TrayEntry.Separator)
                add(TrayEntry.Action(if (windowVisible) labelHide else labelShow) {
                    windowVisible = !windowVisible
                    if (windowVisible) raiseWindow++
                })
                add(TrayEntry.Action(labelQuit) { DesktopVpn.shutdown(); exitApplication() })
            }
            val trayIconKey = when {
                connected -> "connected"
                connecting -> "connecting"
                else -> "disconnected"
            }
            val trayIcon = painterResource(
                when (trayIconKey) {
                    "connected" -> Res.drawable.ic_tray_connected
                    "connecting" -> Res.drawable.ic_tray_connecting
                    else -> Res.drawable.ic_tray_disconnected
                },
            )
            if (nativeTray) {
                NativeTray(
                    iconKey = trayIconKey,
                    icon = trayIcon,
                    tooltip = tip,
                    onOpen = { windowVisible = true; raiseWindow++ },
                    onFailure = { nativeTrayFailed = true },
                    entries = entries,
                )
            } else {
                Tray(
                    state = trayState,
                    icon = trayIcon,
                    tooltip = tip,
                    onAction = { windowVisible = true; raiseWindow++ },
                    menu = { awtEntries(entries) },
                )
            }
        }

        val windowState = rememberWindowState(width = WIN_W, height = fittedWindowHeight(), position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = {
                val live = VpnManager.status.value.state
                when {
                    trayAvailable -> windowVisible = false
                    live == ConnectionState.Connected || live == ConnectionState.Connecting -> {
                        windowState.isMinimized = true
                        if (!noTrayNoticeShown) {
                            noTrayNoticeShown = true
                            LogBus.append("W/Desktop there is no system tray here; the window was minimized because a connection is open")
                            if (Os.current == Os.LINUX) {
                                val gnome = System.getenv("XDG_CURRENT_DESKTOP").orEmpty().contains("GNOME", ignoreCase = true)
                                LinuxDesktop.notify("ZedSecure", if (gnome) "$noTrayNotice $noTrayGnomeHint" else noTrayNotice)
                            }
                        }
                    }
                    else -> { DesktopVpn.shutdown(); exitApplication() }
                }
            },
            visible = windowVisible,
            title = "ZedSecure",
            icon = painterResource(Res.drawable.ic_zed_mark),
            resizable = false,
            state = windowState,
            onKeyEvent = { event ->
                event.type == KeyEventType.KeyUp && event.key == Key.Escape && DesktopBack.dispatch()
            },
        ) {
            DisposableEffect(Unit) {
                val listener = java.awt.event.AWTEventListener { event ->
                    if (event is java.awt.event.MouseEvent && event.id == java.awt.event.MouseEvent.MOUSE_PRESSED &&
                        event.button == MOUSE_BACK_BUTTON
                    ) {
                        DesktopBack.dispatch()
                    }
                }
                java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(listener, java.awt.AWTEvent.MOUSE_EVENT_MASK)
                onDispose { java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
            }
            LaunchedEffect(raiseWindow) {
                if (raiseWindow > 0) {
                    window.isMinimized = false
                    window.toFront()
                    window.requestFocus()
                }
            }
            val settings by desktopSettings.settings.collectAsState()
            val dark = when (settings.themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            val langTag = languageTagFor(settings.language)

            ProvideAppLanguage(langTag) {
                ZedSecureTheme(
                    darkTheme = dark,
                    dynamicColor = false,
                    accentColor = settings.accentColor,
                    amoledBlack = settings.amoledBlack,
                    colorStyle = settings.colorStyle,
                    colorContrast = settings.colorContrast,
                    design = settings.appDesign,
                    bento = settings.bento,
                    glass = settings.glass,
                    noir = settings.noir,
                    reduceMotion = settings.reduceMotion,
                    animateColors = !settings.reduceMotion,
                    languageTag = langTag,
                    fontScale = settings.uiFontScale.scale,
                    font = settings.uiFont,
                    uiScale = settings.uiScale,
                ) {
                    val focused = LocalWindowInfo.current.isWindowFocused
                    val onScreen = windowVisible && !windowState.isMinimized
                    LaunchedEffect(onScreen) { dev.cluvex.zedsecure.desktop.platform.DesktopMeter.foreground = onScreen }
                    val motion = if (windowVisible && !windowState.isMinimized && focused) {
                        MotionBudget.Throttled
                    } else {
                        MotionBudget.Paused
                    }
                    CompositionLocalProvider(LocalPlatform provides DesktopPlatform, LocalMotionBudget provides motion) {
                        val dropScope = rememberCoroutineScope()
                        val dropTarget = remember { fileDropTarget(dropScope) }
                        androidx.compose.foundation.layout.Box(
                            androidx.compose.ui.Modifier
                                .fillMaxSize()
                                .dragAndDropTarget(shouldStartDragAndDrop = ::carriesFiles, target = dropTarget),
                            propagateMinConstraints = true,
                        ) {
                            MainScaffold(
                                settings = settings,
                                configRepository = configRepository,
                                onToggleConnection = { DesktopVpn.toggle(configRepository) },
                                onImportZsx = { importLockedConfig() },
                                onActiveServerChanged = { reconnectIfRunning() },
                                onUpdateSettings = { transform -> desktopSettings.update(transform) },
                                onLanguage = { lang -> desktopSettings.update { it.copy(language = lang) } },
                            )
                        }
                        passwordWanted?.let { request ->
                            AdminPasswordDialog(
                                request.retry,
                                offerRemember = dev.cluvex.zedsecure.desktop.core.Os.current == dev.cluvex.zedsecure.desktop.core.Os.LINUX,
                            ) { AdminPassword.answer(request, it) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun carriesFiles(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean =
    event.dragData() is androidx.compose.ui.draganddrop.DragData.FilesList

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun fileDropTarget(scope: kotlinx.coroutines.CoroutineScope) =
    object : androidx.compose.ui.draganddrop.DragAndDropTarget {
        override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
            val paths = (event.dragData() as? androidx.compose.ui.draganddrop.DragData.FilesList)
                ?.readFiles().orEmpty()
            if (paths.isEmpty()) return false
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { DesktopPlatform.acceptDropped(paths) }
            return true
        }
    }

internal fun wireDesktopServices(
    configRepository: ConfigRepository,
    desktopSettings: DesktopSettings,
    background: kotlinx.coroutines.CoroutineScope,
) {
    DesktopVpn.settingsProvider = { desktopSettings.settings.value }

    DesktopVpn.ruleOutboundsProvider = { configRepository.resolveRuleOutbounds(it) }
    DesktopVpn.ruleGroupsProvider = {
        configRepository.resolveRuleGroups(it, desktopSettings.settings.value.autoSelectExcludedCountries.toSet())
    }
    DesktopVpn.chainConfigProvider = { profile, options ->
        runCatching { configRepository.buildChainConfig(profile, options) }.getOrNull()
    }

    dev.cluvex.zedsecure.core.CoreProbe.measureDelay = { url -> DesktopProbe.measureDelay(url) }

    dev.cluvex.zedsecure.ui.servers.Ikev2CertBridge.systemEngineAvailable = {
        dev.cluvex.zedsecure.desktop.core.DesktopIkev2.availableHere()
    }
    dev.cluvex.zedsecure.core.AutoSelect.readStatus = {
        dev.cluvex.zedsecure.desktop.platform.DesktopStats.latestAutoSelect
    }

    VpnManager.deviceVpnProbe = { dev.cluvex.zedsecure.desktop.platform.DesktopVpnDetector.anyVpn() }
    dev.cluvex.zedsecure.core.CoreProbe.measureOutboundDelay = { cfg, url ->
        DesktopProbe.measureOutboundDelay(cfg, url)
    }
    dev.cluvex.zedsecure.data.net.PingService.probeOptions = {
        dev.cluvex.zedsecure.domain.config.XrayJsonBuilder.BuildOptions(useSystemCa = desktopSettings.settings.value.useSystemCa)
    }

    dev.cluvex.zedsecure.domain.config.RoutingMigration
        .matchGeoSource(desktopSettings.settings.value, System.getProperty("user.country"))
        ?.let { matched -> desktopSettings.update { matched } }
    dev.cluvex.zedsecure.data.assets.GeoAutoFetch.start(
        background,
        dev.cluvex.zedsecure.desktop.core.DesktopGeoAssets,
        desktopSettings.settings,
    )
    background.launch {
        dev.cluvex.zedsecure.data.assets.GeoAutoFetch.ready.collect { DesktopVpn.reconnect(configRepository) }
    }
}

private val systemLanguageTag: String =
    java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY).language
        .takeIf { tag -> AppLanguage.entries.any { it.tag == tag } } ?: "en"

internal fun languageTagFor(language: AppLanguage): String = language.tag ?: systemLanguageTag

private fun latinDigits(tag: String): java.util.Locale =
    runCatching { java.util.Locale.Builder().setLanguageTag(tag).setUnicodeLocaleKeyword("nu", "latn").build() }
        .getOrElse { java.util.Locale.forLanguageTag(tag) }

@Composable
internal fun ProvideAppLanguage(langTag: String, content: @Composable () -> Unit) {
    val locale = remember(langTag) {
        latinDigits(langTag).also { java.util.Locale.setDefault(it) }
    }
    val direction = if (java.awt.ComponentOrientation.getOrientation(locale).isLeftToRight) LayoutDirection.Ltr else LayoutDirection.Rtl
    CompositionLocalProvider(LocalLayoutDirection provides direction, content = content)
}

private fun humanBps(bps: Long): String {
    if (bps <= 0) return "0 B/s"
    val units = arrayOf("B/s", "KB/s", "MB/s", "GB/s")
    var v = bps.toDouble(); var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return (if (v >= 100 || i == 0) "%.0f".format(java.util.Locale.ROOT, v) else "%.1f".format(java.util.Locale.ROOT, v)) + " " + units[i]
}

private const val MOUSE_BACK_BUTTON = 4

private data class RootStatus(val state: ConnectionState, val serverName: String?, val error: String?)
