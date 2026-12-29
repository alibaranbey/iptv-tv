package com.kendi.iptvtv.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.Account
import com.kendi.iptvtv.data.Movie
import com.kendi.iptvtv.data.Series

sealed class Screen(val key: String) {
    data object Accounts : Screen("accounts")
    data class Login(val edit: Account?) : Screen("login:${edit?.id ?: "new"}")
    data object Home : Screen("home")
    data object LiveTv : Screen("live")
    data object LiveGuide : Screen("liveGuide")
    data object Movies : Screen("movies")
    data object SeriesList : Screen("series")
    data class MovieDetail(val movie: Movie) : Screen("movie:${movie.id}")
    data class SeriesDetail(val series: Series) : Screen("seriesDetail:${series.id}")
    data object Settings : Screen("settings")
    data object Profiles : Screen("profiles")
}

/** Girişten sonra: birden fazla profil varsa "Kim izliyor?" ekranı, yoksa ana sayfa. */
fun screenAfterLogin(): Screen =
    if (Graph.store.profiles().size > 1) Screen.Profiles else Screen.Home

/** Çok basit bir geri yığını (back stack). */
class Nav(start: Screen) {
    val stack = mutableStateListOf(start)
    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop(): Screen? = if (stack.size > 1) stack.removeAt(stack.lastIndex) else null

    fun replaceAll(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }
}

@Composable
fun AppRoot() {
    val store = Graph.store
    val nav = remember {
        Nav(if (store.accounts().isEmpty()) Screen.Login(null) else Screen.Accounts)
    }
    val holder = rememberSaveableStateHolder()
    val activity = LocalContext.current as? Activity

    BackHandler {
        val popped = nav.pop()
        if (popped != null) holder.removeState(popped.key) else activity?.finish()
    }

    val screen = nav.current
    // Hesap gerektiren bir ekrandaysak ama oturum yoksa (ör. uygulama arka planda kapatıldıysa) hesaplara dön
    val needsAccount = screen !is Screen.Accounts && screen !is Screen.Login
    if (needsAccount && Graph.repo.account == null) {
        LaunchedEffect(Unit) { nav.replaceAll(Screen.Accounts) }
        return
    }

    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
    holder.SaveableStateProvider(screen.key) {
        when (screen) {
            is Screen.Accounts -> AccountsScreen(nav)
            is Screen.Login -> LoginScreen(nav, screen.edit)
            is Screen.Home -> HomeScreen(nav)
            is Screen.LiveTv -> LiveScreen()
            is Screen.LiveGuide -> LiveScreen(startInGuide = true)
            is Screen.Movies -> MoviesScreen(nav)
            is Screen.SeriesList -> SeriesScreen(nav)
            is Screen.MovieDetail -> MovieDetailScreen(screen.movie)
            is Screen.SeriesDetail -> SeriesDetailScreen(screen.series)
            is Screen.Settings -> SettingsScreen(nav)
            is Screen.Profiles -> ProfilesScreen(nav)
        }
    }
        ReminderHost(
            androidx.compose.ui.Modifier
                .align(androidx.compose.ui.Alignment.TopEnd)
                .padding(top = 20.dp, end = 24.dp)
        )
    }
}
