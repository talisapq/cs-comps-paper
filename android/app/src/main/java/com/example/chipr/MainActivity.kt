package com.example.chipr

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.example.chipr.navigation.Screen
import com.example.chipr.net.NearbyNetworkFactory
import com.example.chipr.ui.home.HomeScreen
import com.example.chipr.ui.host.HostGameScreen
import com.example.chipr.ui.join.JoinGameScreen
import com.example.chipr.ui.table.PokerTableScreen
import com.example.chipr.ui.theme.CHIPRTheme
import com.example.chipr.ui.viewmodel.GameViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            CHIPRTheme {
                val gameViewModel: GameViewModel = viewModel()
                val appContext = LocalContext.current.applicationContext
                LaunchedEffect(Unit) {
                    if (gameViewModel.networkFactory == null) {
                        gameViewModel.networkFactory = NearbyNetworkFactory(appContext)
                    }
                }
                val backStack = remember { mutableStateListOf<Any>(Screen.Home) }

                NavDisplay(
                    backStack = backStack,
                    onBack = { backStack.removeLastOrNull() },
                    entryProvider = { key ->
                        when (key) {
                            is Screen.Home -> NavEntry(key) {
                                HomeScreen(
                                    onHostGameClick = { backStack.add(Screen.HostGame) },
                                    onJoinGameClick = { backStack.add(Screen.JoinGame) }
                                )
                            }
                            is Screen.HostGame -> NavEntry(key) {
                                HostGameScreen(
                                    gameViewModel = gameViewModel,
                                    onBackClick = { backStack.removeLastOrNull() },
                                    onStartGame = { gameId, hostName ->
                                        backStack.add(Screen.PokerTable(gameId, hostName, isHost = true))
                                    }
                                )
                            }
                            is Screen.JoinGame -> NavEntry(key) {
                                JoinGameScreen(
                                    gameViewModel = gameViewModel,
                                    onBackClick = { backStack.removeLastOrNull() },
                                    onJoinGame = { gameId, playerName ->
                                        backStack.add(Screen.PokerTable(gameId, playerName, isHost = false))
                                    }
                                )
                            }
                            is Screen.PokerTable -> NavEntry(key) {
                                PokerTableScreen(
                                    gameId = key.gameId,
                                    playerName = key.playerName,
                                    isHost = key.isHost,
                                    gameViewModel = gameViewModel,
                                    onBackClick = { backStack.removeLastOrNull() },
                                    onCashOut = { backStack.clear(); backStack.add(Screen.Home) }
                                )
                            }
                            else -> error("Unknown route: $key")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
