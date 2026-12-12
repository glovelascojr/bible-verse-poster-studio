package com.catholicstudio.bibleverseposter.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.catholicstudio.bibleverseposter.core.di.AppContainer
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.navigation.BibleVersePosterNavHost
import com.catholicstudio.bibleverseposter.ui.navigation.ROUTE_POSTER_DETAIL_PREFIX
import com.catholicstudio.bibleverseposter.ui.navigation.ROUTE_POSTER_EDITOR_PREFIX
import com.catholicstudio.bibleverseposter.ui.navigation.ROUTE_STAGE_PREVIEW_PREFIX
import com.catholicstudio.bibleverseposter.ui.navigation.ROUTE_STOCK_BROWSER
import com.catholicstudio.bibleverseposter.ui.navigation.StudioDestination

@Composable
fun BibleVersePosterApp(
    appContainer: AppContainer
) {
    val preferences by appContainer.preferencesRepository
        .observePreferences()
        .collectAsStateWithLifecycle(initialValue = StudioPreferences())

    BibleVersePosterTheme(themeMode = preferences.themeMode) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination

        fun onSelectDestination(destination: StudioDestination) {
            val activeRoute = currentDestination?.route
            if (activeRoute == destination.route) return

            if (destination == StudioDestination.MY_POSTERS &&
                activeRoute?.startsWith(ROUTE_POSTER_DETAIL_PREFIX) == true
            ) {
                if (navController.popBackStack(StudioDestination.MY_POSTERS.route, inclusive = false)) {
                    return
                }
            }
            if (destination == StudioDestination.CREATE_POSTER &&
                activeRoute?.startsWith(ROUTE_STAGE_PREVIEW_PREFIX) == true
            ) {
                if (navController.popBackStack(StudioDestination.CREATE_POSTER.route, inclusive = false)) {
                    return
                }
            }
            if (destination == StudioDestination.BACKGROUND_THEMES &&
                activeRoute == ROUTE_STOCK_BROWSER
            ) {
                if (navController.popBackStack(StudioDestination.BACKGROUND_THEMES.route, inclusive = false)) {
                    return
                }
            }

            navController.navigate(destination.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp
            val isFullScreenEditor = currentDestination?.route?.startsWith(ROUTE_POSTER_EDITOR_PREFIX) == true

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useNavigationRail && !isFullScreenEditor) {
                        Column {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                tonalElevation = 0.dp
                            ) {
                                StudioDestination.entries.forEach { destination ->
                                    val selected = currentDestination
                                        ?.hierarchy
                                        ?.any {
                                            it.route == destination.route ||
                                                (destination == StudioDestination.CREATE_POSTER &&
                                                    it.route?.startsWith(ROUTE_STAGE_PREVIEW_PREFIX) == true) ||
                                                (destination == StudioDestination.BACKGROUND_THEMES &&
                                                    it.route == ROUTE_STOCK_BROWSER) ||
                                                (destination == StudioDestination.MY_POSTERS &&
                                                    it.route?.startsWith(ROUTE_POSTER_DETAIL_PREFIX) == true)
                                        } == true
                                    val label = stringResource(destination.labelRes)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { onSelectDestination(destination) },
                                        modifier = Modifier.testTag(destination.testTag),
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) {
                                                    destination.selectedIcon
                                                } else {
                                                    destination.unselectedIcon
                                                },
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                if (useNavigationRail && !isFullScreenEditor) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    ) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            Column(
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                StudioDestination.entries.forEach { destination ->
                                    val selected = currentDestination
                                        ?.hierarchy
                                        ?.any {
                                            it.route == destination.route ||
                                                (destination == StudioDestination.CREATE_POSTER &&
                                                    it.route?.startsWith(ROUTE_STAGE_PREVIEW_PREFIX) == true) ||
                                                (destination == StudioDestination.BACKGROUND_THEMES &&
                                                    it.route == ROUTE_STOCK_BROWSER) ||
                                                (destination == StudioDestination.MY_POSTERS &&
                                                    it.route?.startsWith(ROUTE_POSTER_DETAIL_PREFIX) == true)
                                        } == true
                                    val label = stringResource(destination.labelRes)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { onSelectDestination(destination) },
                                        modifier = Modifier.testTag(destination.testTag),
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) {
                                                    destination.selectedIcon
                                                } else {
                                                    destination.unselectedIcon
                                                },
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }
                        VerticalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        BibleVersePosterNavHost(
                            navController = navController,
                            appContainer = appContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    BibleVersePosterNavHost(
                        navController = navController,
                        appContainer = appContainer,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    )
                }
            }
        }
    }
}
