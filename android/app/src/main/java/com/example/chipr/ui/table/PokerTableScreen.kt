package com.example.chipr.ui.table

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chipr.R
import com.example.chipr.engine.CashOut
import com.example.chipr.engine.newActivityLines
import com.example.chipr.engine.readableActivity
import com.example.chipr.model.GameStage
import com.example.chipr.model.Player
import com.example.chipr.model.PlayerActionType
import com.example.chipr.model.PlayerRole
import com.example.chipr.model.PlayerStatus
import com.example.chipr.model.playerInitial
import com.example.chipr.model.potChips
import com.example.chipr.ui.theme.CHIPRTheme
import com.example.chipr.ui.viewmodel.ConnectionStatus
import com.example.chipr.ui.viewmodel.GameUiState
import com.example.chipr.ui.viewmodel.GameViewModel
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private const val TABLE_FELT_ALPHA = 0.8f
private val TableFelt = Color(0xFF35654D).copy(alpha = TABLE_FELT_ALPHA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PokerTableScreen(
    gameId: String,
    playerName: String,
    isHost: Boolean,
    gameViewModel: GameViewModel,
    onBackClick: () -> Unit,
    onCashOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by gameViewModel.uiState.collectAsState()
    PokerTableScreen(
        gameId = gameId,
        playerName = playerName,
        isHost = isHost,
        uiState = uiState,
        onBackClick = {
            gameViewModel.leaveGame()
            onBackClick()
        },
        onStartGame = { gameViewModel.startGame() },
        onNextHand = { gameViewModel.nextHand() },
        onPlayerAction = { action, amount -> gameViewModel.playerAction(action, amount) },
        onForceShowdown = { gameViewModel.forceShowdown() },
        onUndo = { gameViewModel.undo() },
        onRebuy = { playerId -> gameViewModel.rebuy(playerId) },
        onReconnect = { gameViewModel.reconnect() },
        onClearError = { gameViewModel.clearError() },
        onCashOutClick = { gameViewModel.cashOut() },
        onPlayOn = { gameViewModel.playOn() },
        onCashOutDone = {
            gameViewModel.leaveGame()
            onCashOut()
        },
        onVoteWinners = { winnerIds -> gameViewModel.voteWinners(winnerIds) },
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PokerTableScreen(
    gameId: String,
    playerName: String,
    isHost: Boolean,
    uiState: GameUiState,
    onBackClick: () -> Unit,
    onStartGame: () -> Unit,
    onNextHand: () -> Unit,
    onPlayerAction: (PlayerActionType, Int) -> Unit,
    onForceShowdown: () -> Unit,
    onUndo: () -> Unit,
    onRebuy: (String) -> Unit,
    onReconnect: () -> Unit,
    onClearError: () -> Unit,
    onCashOutClick: () -> Unit,
    onPlayOn: () -> Unit,
    onCashOutDone: () -> Unit,
    onVoteWinners: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val config = uiState.config
    val players = uiState.players
    val currentTurnPlayer = players.getOrNull(uiState.currentTurnIndex)
    val isMyTurn = currentTurnPlayer?.id == uiState.myPlayerId

    val myPlayer = players.firstOrNull { it.id == uiState.myPlayerId }
    val myChips = myPlayer?.chipStack ?: 0
    var showCashOutConfirm by remember { mutableStateOf(false) }

    var showRaiseSlider by remember { mutableStateOf(false) }
    var raiseAmount by remember(uiState.minRaiseTo) { mutableFloatStateOf(uiState.minRaiseTo.toFloat()) }
    var showMenu by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            onClearError()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "Table: $gameId", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                            Text(uiState.gameStage.name, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = config.gameTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Leave Table",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                actions = {
                    if (uiState.isHost) {
                        IconButton(onClick = onUndo, enabled = uiState.canUndo, modifier = Modifier.size(36.dp)) {
                            Icon(imageVector = Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(18.dp))
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }, modifier = Modifier.size(36.dp)) {
                                Icon(imageVector = Icons.Rounded.MoreVert, contentDescription = "More", modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Go to showdown") },
                                    onClick = {
                                        showMenu = false
                                        onForceShowdown()
                                    }
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.height(48.dp),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier.fillMaxSize()
            ) {
                // Left Table Area
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(8.dp)
                ) {
                    val oakBitmap = ImageBitmap.imageResource(R.drawable.oak_wood)
                    val oakBrush = remember(oakBitmap) {
                        ShaderBrush(ImageShader(oakBitmap, TileMode.Repeated, TileMode.Repeated))
                    }

                    val feltWidth = maxWidth
                    val radiusX = feltWidth / 2 - 34.dp
                    val radiusY = maxHeight / 2 - 34.dp

                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(50),
                        color = TableFelt,
                        border = BorderStroke(6.dp, oakBrush),
                        shadowElevation = 0.dp
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            // Center Pot
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val chips = potChips(uiState.pot)
                                if (chips.isNotEmpty()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy((-6).dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        chips.forEach { value ->
                                            val color = when {
                                                value >= 5000 -> Color.Blue
                                                value == 1000 -> Color(0xFFFFD700)
                                                value == 500 -> Color(0xFF9C27B0)
                                                value == 100 -> Color(0xFF212121)
                                                value == 25 -> Color(0xFF4CAF50)
                                                value == 5 -> Color.Red
                                                else -> Color(0xFFE0E0E0)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(CircleShape)
                                                    .background(color),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(Color.White.copy(alpha = 0.4f))
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                Text(
                                    text = "$${uiState.pot}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // Seated Players around table perimeter
                    players.forEachIndexed { index, player ->
                        val isTurn = index == uiState.currentTurnIndex && uiState.gameStage != GameStage.LOBBY && uiState.gameStage != GameStage.HAND_COMPLETE
                        
                        val angle = (2 * Math.PI * index / players.size) - Math.PI / 2
                        val offsetX = (radiusX.value * cos(angle)).dp
                        val offsetY = (radiusY.value * sin(angle)).dp

                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset(x = offsetX, y = offsetY)
                        ) {
                            PlayerSeatView(
                                player = player,
                                isTurn = isTurn,
                                isHandComplete = uiState.gameStage == GameStage.HAND_COMPLETE,
                                isGameOver = uiState.gameOver,
                                isHost = uiState.isHost,
                                myPlayerId = uiState.myPlayerId,
                                offlineIds = uiState.offlineIds,
                                onRebuy = onRebuy
                            )
                        }
                    }

                    // History button at bottom-left of left table area
                    var showLog by rememberSaveable { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 8.dp, bottom = 8.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f))
                            .clickable { showLog = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "Live activity",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (showLog) {
                        ModalBottomSheet(
                            onDismissRequest = { showLog = false },
                            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Live Activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                                    IconButton(onClick = { showLog = false }) {
                                        Icon(imageVector = Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 240.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val list = readableActivity(uiState.handHistory).asReversed()
                                    items(list.size) { index ->
                                        val line = list[index]
                                        val isHeader = line.startsWith("— Hand")
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                            color = Color.White,
                                            modifier = if (isHeader) Modifier.padding(top = 4.dp) else Modifier
                                        )
                                        if (index < list.size - 1) {
                                            HorizontalDivider(modifier = Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Right Controls Panel (Width 300.dp, Vertically Centered Content)
                Surface(
                    modifier = Modifier
                        .width(300.dp)
                        .fillMaxHeight(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 4.dp
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .width(300.dp)
                            .fillMaxHeight()
                    ) {
                        val viewportHeight = maxHeight
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = viewportHeight)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Lobby Content at top of right panel
                            if (uiState.gameStage == GameStage.LOBBY) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("Room Code", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            text = uiState.gameCode,
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text("Joined (${players.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        players.forEach { p ->
                                            Text(text = "• ${p.avatar} ${p.name}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }

                            val isGameOver = uiState.gameOver && uiState.gameStage == GameStage.HAND_COMPLETE
                            if (isGameOver) {
                                val winner = players.maxByOrNull { it.chipStack }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Game over - ${winner?.name ?: "Someone"} wins",
                                        modifier = Modifier.padding(8.dp),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                val amReady = uiState.myPlayerId in uiState.readyIds
                                if (!amReady) {
                                    Button(
                                        onClick = onPlayOn,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = if (myChips > 0) "Play another hand" else "Buy back in ($${config.buyInAmount})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "You're in for the next hand",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                OutlinedButton(
                                    onClick = { showCashOutConfirm = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        text = CashOut.buttonLabel(myChips, config),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }

                                if (uiState.isHost) {
                                    val waiting = players.filter { it.id !in uiState.readyIds }
                                    if (waiting.isEmpty() && players.count { it.chipStack > 0 } >= 2) {
                                        Button(
                                            onClick = onNextHand,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(44.dp),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("Deal next hand", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        val waitingNames = waiting.joinToString(", ") { it.name }
                                        Text(
                                            text = "Waiting: $waitingNames",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            } else if (!uiState.isHost && uiState.connection == ConnectionStatus.FAILED) {
                                Button(
                                    onClick = onReconnect,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Reconnect")
                                }
                            } else if (uiState.gameStage == GameStage.LOBBY) {
                                if (uiState.isHost) {
                                    Button(
                                        onClick = { onStartGame() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Start Game (${players.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(
                                        text = "Waiting for host to start...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else if (uiState.gameStage == GameStage.SHOWDOWN) {
                                val unawardedIndex = uiState.pots.indexOfFirst { !it.awarded }
                                if (unawardedIndex >= 0) {
                                    val pot = uiState.pots[unawardedIndex]
                                    val potName = if (unawardedIndex == 0) "Main pot" else "Side pot $unawardedIndex"
                                    var selectedWinnerIds by remember(uiState.voteRound) { mutableStateOf(emptySet<String>()) }
                                    var submitted by remember(uiState.voteRound) { mutableStateOf<Set<String>?>(null) }

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        if (uiState.voteNotice != null) {
                                            Card(
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = uiState.voteNotice ?: "",
                                                    modifier = Modifier.padding(8.dp),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                        }

                                        Text(
                                            text = "$potName ($${pot.amount})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            pot.eligibleIds.forEach { pid ->
                                                val p = players.find { it.id == pid }
                                                if (p != null) {
                                                    val isSelected = pid in selectedWinnerIds
                                                    FilterChip(
                                                        selected = isSelected,
                                                        onClick = {
                                                            selectedWinnerIds = if (isSelected) {
                                                                selectedWinnerIds - pid
                                                            } else {
                                                                selectedWinnerIds + pid
                                                            }
                                                        },
                                                        label = { Text(p.name, fontSize = 11.sp) }
                                                    )
                                                }
                                            }
                                        }

                                        val hasVoted = uiState.myPlayerId in uiState.votedIds
                                        val waiting = hasVoted && (submitted == null || selectedWinnerIds == submitted)

                                        Button(
                                            onClick = {
                                                if (selectedWinnerIds.isNotEmpty()) {
                                                    onVoteWinners(selectedWinnerIds.toList())
                                                    submitted = selectedWinnerIds
                                                }
                                            },
                                            enabled = !waiting && selectedWinnerIds.isNotEmpty(),
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text(if (waiting) "Waiting..." else "Confirm winner", fontSize = 13.sp)
                                        }
                                    }
                                }
                            } else if (uiState.gameStage == GameStage.HAND_COMPLETE) {
                                if (uiState.winnerMessage != null) {
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = uiState.winnerMessage ?: "",
                                            modifier = Modifier.padding(8.dp),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                                if (uiState.isHost) {
                                    Button(
                                        onClick = { onNextHand() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Next Hand", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Text(
                                        text = "Waiting for host to deal next hand...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.fillMaxWidth(),
                                        textAlign = TextAlign.Center
                                    )
                                }

                                OutlinedButton(
                                    onClick = { showCashOutConfirm = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f))
                                ) {
                                    Text(
                                        CashOut.buttonLabel(myChips, config),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            } else {
                                // Active Betting Controls (2x2 Grid)
                                val callAmount = uiState.currentBetToCall - (currentTurnPlayer?.currentBet ?: 0)
                                val isOfflineTurn = currentTurnPlayer != null && currentTurnPlayer.id in uiState.offlineIds

                                if (uiState.isHost && isOfflineTurn) {
                                    val btnText = if (callAmount == 0) "Check for ${currentTurnPlayer.name} (offline)" else "Fold for ${currentTurnPlayer.name} (offline)"
                                    val offlineAction = if (callAmount == 0) PlayerActionType.CHECK else PlayerActionType.FOLD
                                    Button(
                                        onClick = { onPlayerAction(offlineAction, 0) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    ) {
                                        Text(btnText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    val canAct = isMyTurn

                                    if (showRaiseSlider) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Raise: $${raiseAmount.toInt()}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            val step = config.bigBlind.toFloat()
                                                            raiseAmount = (raiseAmount - step).coerceAtLeast(uiState.minRaiseTo.toFloat())
                                                        },
                                                        contentPadding = PaddingValues(4.dp),
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Text("-")
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            val step = config.bigBlind.toFloat()
                                                            raiseAmount = (raiseAmount + step).coerceAtMost(uiState.maxRaiseTo.toFloat())
                                                        },
                                                        contentPadding = PaddingValues(4.dp),
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        Text("+")
                                                    }
                                                }
                                                TextButton(onClick = { showRaiseSlider = false }) {
                                                    Text("Cancel", fontSize = 11.sp)
                                                }
                                            }
                                            val minR = uiState.minRaiseTo.toFloat()
                                            val maxR = maxOf(minR, uiState.maxRaiseTo.toFloat())
                                            Slider(
                                                value = raiseAmount.coerceIn(minR, maxR),
                                                onValueChange = { raw ->
                                                    val bb = config.bigBlind.coerceAtLeast(1)
                                                    val snapped = (Math.round(raw / bb) * bb).toFloat()
                                                    raiseAmount = snapped.coerceIn(minR, maxR)
                                                },
                                                valueRange = minR..maxR
                                            )
                                            Button(
                                                onClick = {
                                                    onPlayerAction(PlayerActionType.RAISE, raiseAmount.toInt())
                                                    showRaiseSlider = false
                                                },
                                                enabled = canAct,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text("Confirm Raise to $${raiseAmount.toInt()}", fontSize = 12.sp)
                                            }
                                        }
                                    } else {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = { onPlayerAction(PlayerActionType.FOLD, 0) },
                                                    enabled = canAct,
                                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                                ) {
                                                    Text("Fold", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                                }

                                                if (callAmount == 0) {
                                                    Button(
                                                        onClick = { onPlayerAction(PlayerActionType.CHECK, 0) },
                                                        enabled = canAct,
                                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(44.dp),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Text("Check", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                                    }
                                                } else {
                                                    Button(
                                                        onClick = { onPlayerAction(PlayerActionType.CALL, 0) },
                                                        enabled = canAct,
                                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(44.dp),
                                                        shape = RoundedCornerShape(10.dp)
                                                    ) {
                                                        Text("Call $$callAmount", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                                    }
                                                }
                                            }

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Button(
                                                    onClick = {
                                                        raiseAmount = uiState.minRaiseTo.toFloat().coerceAtMost(uiState.maxRaiseTo.toFloat())
                                                        showRaiseSlider = true
                                                    },
                                                    enabled = canAct,
                                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                                                ) {
                                                    val raiseLabel = if (uiState.currentBetToCall == 0) "Bet" else "Raise"
                                                    Text(raiseLabel, fontSize = 13.sp, maxLines = 1, softWrap = false)
                                                }

                                                Button(
                                                    onClick = { onPlayerAction(PlayerActionType.ALL_IN, 0) },
                                                    enabled = canAct,
                                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
                                                ) {
                                                    Text("All-In", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    }

                                    if (!isMyTurn && currentTurnPlayer != null) {
                                        Text(
                                            text = "Waiting for ${currentTurnPlayer.name}...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Top banner centered over the whole screen under the top bar
            var lastLogSize by remember { mutableIntStateOf(uiState.handHistory.size) }
            var bannerLines by remember { mutableStateOf<List<String>>(emptyList()) }
            var bannerVisible by remember { mutableStateOf(false) }
            LaunchedEffect(uiState.handHistory.size) {
                val fresh = newActivityLines(lastLogSize, uiState.handHistory)
                lastLogSize = uiState.handHistory.size
                if (fresh.isNotEmpty()) {
                    bannerLines = fresh
                    bannerVisible = true
                    delay(2000L)
                    bannerVisible = false
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp, start = 16.dp, end = 16.dp)
            ) {
                AnimatedVisibility(
                    visible = bannerVisible,
                    enter = fadeIn(),
                    exit = fadeOut(tween(400)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.7f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.9f))
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            bannerLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCashOutConfirm) {
        AlertDialog(
            onDismissRequest = { showCashOutConfirm = false },
            title = { Text("Cash out ${CashOut.format(CashOut.cents(myChips, config))}?", color = Color.White) },
            text = {
                Text(
                    if (uiState.isHost && players.size > 1)
                        "You're the host, so cashing out closes the table for everyone."
                    else
                        "You'll leave the table and take your chips' value.",
                    color = Color.White
                )
            },
            confirmButton = {
                Button(onClick = {
                    showCashOutConfirm = false
                    onCashOutClick()
                }) {
                    Text("Cash out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCashOutConfirm = false }) {
                    Text("Cancel", color = Color.White)
                }
            }
        )
    }

    uiState.cashedOutCents?.let { cents ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("You cashed out", color = Color.White) },
            text = {
                Text(
                    text = CashOut.format(cents),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            confirmButton = {
                Button(onClick = onCashOutDone) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
fun PlayerSeatView(
    player: Player,
    isTurn: Boolean,
    isHandComplete: Boolean,
    isGameOver: Boolean,
    isHost: Boolean,
    myPlayerId: String?,
    offlineIds: Set<String>,
    onRebuy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val initialText = playerInitial(player.name)

    val badgeText = when (player.role) {
        PlayerRole.DEALER -> "D"
        PlayerRole.SMALL_BLIND -> "SB"
        PlayerRole.BIG_BLIND -> "BB"
        else -> null
    }

    val isFolded = player.status == PlayerStatus.FOLDED
    val isOut = player.status == PlayerStatus.OUT
    val isAllIn = player.status == PlayerStatus.ALL_IN
    val isOffline = player.id in offlineIds
    val canRebuy = isHost || player.id == myPlayerId

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.alpha(if (isFolded) 0.5f else 1f)
    ) {
        Text(
            text = player.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = if (isTurn) Color(0xFFFFEB3B) else Color.White,
            maxLines = 1,
            textAlign = TextAlign.Center,
            fontSize = 10.sp,
            modifier = Modifier.padding(bottom = 1.dp)
        )

        Box {
            Surface(
                shape = CircleShape,
                color = Color(0xFF1C1C1C),
                border = BorderStroke(
                    width = if (isTurn) 2.dp else 1.5.dp,
                    color = if (isTurn) Color(0xFFFFEB3B) else Color.White
                ),
                shadowElevation = 2.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Text(
                        text = initialText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    if (isOut) {
                        Text(
                            text = "OUT",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.Red,
                            fontSize = 9.sp
                        )
                    } else {
                        Text(
                            text = "$${player.chipStack}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            if (badgeText != null) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFFFFEB3B),
                    border = BorderStroke(0.5.dp, Color.Black),
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.TopEnd)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            fontSize = 8.sp
                        )
                    }
                }
            }
        }

        if (isOffline) {
            Spacer(modifier = Modifier.height(1.dp))
            Badge(containerColor = MaterialTheme.colorScheme.errorContainer) {
                Text("offline", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else if (isAllIn) {
            Spacer(modifier = Modifier.height(1.dp))
            Badge(containerColor = MaterialTheme.colorScheme.errorContainer) {
                Text("ALL-IN", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        } else if (player.currentBet > 0) {
            Spacer(modifier = Modifier.height(1.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.padding(1.dp)
            ) {
                Text(
                    text = "$${player.currentBet}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontSize = 9.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }

        if (isOut && isHandComplete && canRebuy && !isGameOver) {
            Spacer(modifier = Modifier.height(1.dp))
            Button(
                onClick = { onRebuy(player.id) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 1.dp),
                modifier = Modifier.height(22.dp)
            ) {
                Text("Rebuy", fontSize = 9.sp)
            }
        }
    }
}

@Preview(widthDp = 800, heightDp = 360, showBackground = true, backgroundColor = 0xFF000000, name = "Poker Table Screen Landscape")
@Composable
fun PokerTableScreenPreview() {
    CHIPRTheme {
        PokerTableScreen(
            gameId = "123456",
            playerName = "Player 1",
            isHost = true,
            uiState = GameUiState(
                gameCode = "123456",
                playerName = "Player 1",
                isHost = true,
                gameStage = GameStage.FLOP,
                pot = 150,
                currentBetToCall = 20,
                players = listOf(
                    Player(id = "1", name = "Player 1", avatar = "👑", chipStack = 980, currentBet = 20, isHost = true, role = PlayerRole.DEALER),
                    Player(id = "2", name = "Player 3", avatar = "🤖", chipStack = 850, currentBet = 20, isHost = false, role = PlayerRole.SMALL_BLIND),
                    Player(id = "3", name = "Player 2", avatar = "♠️", chipStack = 1000, currentBet = 0, isHost = false, role = PlayerRole.BIG_BLIND)
                ),
                handHistory = listOf("Player 1: Check", "Player 3: Call $20", "Player 2: Raise $40", "Player 1: Fold")
            ),
            onBackClick = {},
            onStartGame = {},
            onNextHand = {},
            onPlayerAction = { _, _ -> },
            onForceShowdown = {},
            onUndo = {},
            onRebuy = {},
            onReconnect = {},
            onClearError = {},
            onCashOutClick = {},
            onPlayOn = {},
            onCashOutDone = {},
            onVoteWinners = {}
        )
    }
}
