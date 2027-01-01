package com.azhan.music.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.azhan.music.MusicApp
import com.azhan.music.ui.common.CryptoRequest
import com.azhan.music.ui.common.UnlockSongsCoordinator
import com.azhan.music.ui.common.rememberCryptoUiState
import com.azhan.music.ui.favorites.FavoritesScreen
import com.azhan.music.ui.home.HomeScreen
import com.azhan.music.ui.lyrics.LyricsScreen
import com.azhan.music.ui.player.PlayerScreen
import com.azhan.music.ui.playlist.PlaylistScreen
import com.azhan.music.ui.search.SearchScreen
import com.azhan.music.ui.settings.SettingsScreen

object Routes {
    const val HOME = "home"
    const val PLAYLIST = "playlist"
    const val FAVORITES = "favorites"
    const val SEARCH = "search"
    const val PLAYER = "player"
    const val LYRICS = "lyrics"
    const val SETTINGS = "settings"
}

private const val NAV_ANIM_MS = 280

@Composable
fun AppRoot(app: MusicApp) {
    val navController = rememberNavController()
    // 用普通 state 传「当前打开的目录」，避免把 content:// 的 tree uri 塞进路由参数
    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }

    val player = app.player
    val playlists by app.library.playlists.collectAsStateWithLifecycle()
    val prefs by app.library.prefs.collectAsStateWithLifecycle()
    val unlockUi = rememberCryptoUiState()

    // 播放队列里有「单曲加密但未解锁」的歌时，弹目录密码框；解锁成功后重试播放
    player.onNeedUnlock = { playlistId, retry ->
        val target = app.library.playlist(playlistId)
        if (target != null) unlockUi.open(CryptoRequest.UnlockSongs(target, retry))
    }

    // 设置页的「到点动作」要在本次会话内生效（播放页里也能临时改）
    LaunchedEffect(prefs.sleepAction) { player.sleepAction = prefs.sleepAction }

    // 「播放出错自动跳过」开关同步到播放控制器
    LaunchedEffect(prefs.skipOnError) { player.skipOnError = prefs.skipOnError }

    // 记住最后播放的歌，供下次启动恢复
    LaunchedEffect(player.currentSongId) {
        player.currentSongId?.let { app.library.rememberLastSong(it) }
    }

    // 启动时按设置把上次那首歌装回播放器（只装载、不自动播放）。只做一次。
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(playlists, prefs.autoResume, prefs.lastSongId) {
        if (restored || playlists.isEmpty() || player.currentSongId != null) return@LaunchedEffect
        val lastId = prefs.lastSongId ?: return@LaunchedEffect
        val playlist = playlists.firstOrNull { list -> list.songs.any { it.id == lastId } }
            ?: run { restored = true; return@LaunchedEffect }
        restored = true
        if (!prefs.autoResume) return@LaunchedEffect
        val index = playlist.songs.indexOfFirst { it.id == lastId }
        player.prepare(playlist.songs, index)
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        enterTransition = {
            slideInHorizontally(
                animationSpec = tween(NAV_ANIM_MS, easing = FastOutSlowInEasing),
                initialOffsetX = { it / 6 },
            ) + fadeIn(tween(NAV_ANIM_MS))
        },
        exitTransition = {
            slideOutHorizontally(
                animationSpec = tween(NAV_ANIM_MS, easing = FastOutSlowInEasing),
                targetOffsetX = { -it / 12 },
            ) + fadeOut(tween(NAV_ANIM_MS - 60))
        },
        popEnterTransition = {
            slideInHorizontally(
                animationSpec = tween(NAV_ANIM_MS, easing = FastOutSlowInEasing),
                initialOffsetX = { -it / 12 },
            ) + fadeIn(tween(NAV_ANIM_MS))
        },
        popExitTransition = {
            slideOutHorizontally(
                animationSpec = tween(NAV_ANIM_MS, easing = FastOutSlowInEasing),
                targetOffsetX = { it / 6 },
            ) + fadeOut(tween(NAV_ANIM_MS - 60))
        },
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                app = app,
                onOpenPlaylist = { id ->
                    selectedPlaylistId = id
                    navController.navigate(Routes.PLAYLIST) { launchSingleTop = true }
                },
                onOpenFavorites = { navController.navigate(Routes.FAVORITES) { launchSingleTop = true } },
                onOpenSearch = { navController.navigate(Routes.SEARCH) { launchSingleTop = true } },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) { launchSingleTop = true } },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                app = app,
                onBack = { navController.popBackStack() },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) { launchSingleTop = true } },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(app = app, onBack = { navController.popBackStack() })
        }
        composable(Routes.FAVORITES) {
            FavoritesScreen(
                app = app,
                onBack = { navController.popBackStack() },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) { launchSingleTop = true } },
            )
        }
        composable(Routes.PLAYLIST) {
            PlaylistScreen(
                app = app,
                playlistId = selectedPlaylistId,
                onBack = { navController.popBackStack() },
                onOpenPlayer = { navController.navigate(Routes.PLAYER) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.PLAYER,
            enterTransition = {
                slideInVertically(
                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 4 },
                ) + fadeIn(tween(260))
            },
            exitTransition = {
                fadeOut(tween(220))
            },
            popEnterTransition = {
                fadeIn(tween(220))
            },
            popExitTransition = {
                slideOutVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 4 },
                ) + fadeOut(tween(220))
            },
        ) {
            PlayerScreen(
                app = app,
                onBack = { navController.popBackStack() },
                onOpenLyrics = { navController.navigate(Routes.LYRICS) { launchSingleTop = true } },
            )
        }
        composable(
            route = Routes.LYRICS,
            enterTransition = {
                slideInVertically(
                    animationSpec = tween(300, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 6 },
                ) + fadeIn(tween(240))
            },
            popExitTransition = {
                slideOutVertically(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 6 },
                ) + fadeOut(tween(200))
            },
        ) {
            LyricsScreen(app = app, onBack = { navController.popBackStack() })
        }
    }

    UnlockSongsCoordinator(app = app, ui = unlockUi)
}
