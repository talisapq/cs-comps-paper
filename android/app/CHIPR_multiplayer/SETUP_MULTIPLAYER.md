# CHIPR multiplayer: setup (phones find each other with the 6-digit code)

How it works: the HOST phone runs the game and advertises itself over Bluetooth/Wi-Fi (Google "Nearby
Connections": no internet, no server, no accounts). Other phones type the code, find that host, and ask
for a seat. Every tap on a guest phone is sent to the host, checked by the chip engine, and the new table
is sent back to every phone. Guests can only act on their own turn; only the host picks winners,
starts hands and undoes.

## 1. Copy the files
Unzip over your project root (same folder layout). It adds `net/`, replaces `engine/ChipEngine.kt` and
`ui/viewmodel/GameViewModel.kt`, and adds/replaces 3 test files. `ChipEngine.kt` only gained two
`@Serializable` annotations (logic unchanged).

## 2. Gradle (gradle/libs.versions.toml)
```toml
[versions]
kotlinxSerializationJson = "1.9.0"
playServicesNearby = "19.3.0"      # or the latest 19.x

[libraries]
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "kotlinxSerializationJson" }
play-services-nearby = { group = "com.google.android.gms", name = "play-services-nearby", version.ref = "playServicesNearby" }
```
app/build.gradle.kts, inside `dependencies { }`:
```kotlin
implementation(libs.kotlinx.serialization.json)
implementation(libs.play.services.nearby)
```

## 3. AndroidManifest.xml (inside <manifest>, next to the INTERNET permission)
```xml
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.CHANGE_WIFI_STATE" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" android:maxSdkVersion="28" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:minSdkVersion="29" android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.BLUETOOTH_ADVERTISE" android:minSdkVersion="31" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" android:minSdkVersion="31" />
<uses-permission android:name="android.permission.BLUETOOTH_SCAN" android:minSdkVersion="31" />
<uses-permission android:name="android.permission.NEARBY_WIFI_DEVICES"
    android:usesPermissionFlags="neverForLocation" android:minSdkVersion="32" />
```

## 4. MainActivity.kt
Right after `val gameViewModel: GameViewModel = viewModel()` add:
```kotlin
val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
androidx.compose.runtime.LaunchedEffect(Unit) {
    if (gameViewModel.networkFactory == null) {
        gameViewModel.networkFactory = com.example.chipr.net.NearbyNetworkFactory(appContext)
    }
}
```
and in `onCreate`, after `enableEdgeToEdge()` (keeps the screen on so the connection doesn't drop):
```kotlin
window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
```

## 5. Screens (paste the prompt below into the Android Studio AI)
```
CHIPR now has real multi-phone multiplayer. GameViewModel (already replaced) exposes new state:
uiState.myPlayerId, uiState.connection (IDLE, CONNECTING, CONNECTED, FAILED), and functions
joinGame(), reconnect(), leaveGame(). Update the UI. Do NOT change files in the net/ package or ChipEngine.

1. HostGameScreen: before calling gameViewModel.hostGame(...), make sure the permissions in
   com.example.chipr.net.NearbyPermissions.required() are granted, using accompanist
   rememberMultiplePermissionsState. If not granted, call launchMultiplePermissionRequest() and stop
   (the user taps Start again).

2. JoinGameScreen:
   - Remove the "Scan Table QR Code or Demo Code" button and the hard-coded "983749" default code.
   - Same permission check as above before joining.
   - Add `var started by remember { mutableStateOf(false) }`. The Join button calls
     gameViewModel.joinGame(code, name, avatar) and sets started = true if it returned true. It must NOT
     navigate by itself any more.
   - Collect uiState. LaunchedEffect(uiState.connection) { if (started && uiState.connection ==
     ConnectionStatus.CONNECTED) onJoinGame(uiState.gameCode, uiState.playerName) }.
   - While connection == CONNECTING show a progress indicator with "Looking for table..." and disable the
     button. If connection == FAILED show uiState.errorMessage under the button and re-enable it.

3. PokerTableScreen:
   - isMyTurn = currentTurnPlayer?.id == uiState.myPlayerId (not by name).
   - Fold/Check/Call/Raise/All-In buttons are enabled only if isMyTurn or uiState.isHost.
   - Host-only (hide or disable for guests): Start Game, "Who won?" payout panel, Next Hand, Undo, Go to
     showdown. Guests instead see "Waiting for the host to pick the winner..." at SHOWDOWN.
   - Rebuy button: only on your own seat (player.id == uiState.myPlayerId), or any seat if host.
   - Lobby: show the game code in large text with "Tell players to enter this code", plus the list of
     players who have joined, so the host can see people arriving before pressing Start.
   - If !uiState.isHost && uiState.connection == ConnectionStatus.FAILED, show a "Reconnect" button that
     calls gameViewModel.reconnect().
   - The back button on the table should call gameViewModel.leaveGame() first.

Make sure the project builds and all unit tests pass.
```

## 6. Run the tests
Right-click `app/src/test` -> Run Tests. Expect everything green (engine, network, view model).

## 7. Put the app on all 4 phones
On each phone: Settings -> About phone -> tap "Build number" 7 times -> Settings -> Developer options ->
turn on **USB debugging** (or **Wireless debugging** on Android 11+).
* USB: plug a phone in, tap "Allow" on the phone. The phone's name appears in Android Studio's device
  dropdown (top toolbar). Press Run. Unplug, plug in the next phone, Run again. The app stays installed.
* Wireless (no cable): Developer options -> Wireless debugging -> "Pair device with pairing code".
  In Android Studio: Device dropdown -> "Pair Devices Using Wi-Fi" and follow the steps. Repeat per phone.
* Or tick several devices at once: Device dropdown -> "Run on Multiple Devices".
Hosting and joining themselves need no cable.

## 8. How to test it with real phones
Before testing: on every phone turn ON Bluetooth and Wi-Fi (Wi-Fi doesn't need to be connected to a
network), and Location on Android 11 or older. Allow the permission popups the first time.
1. Phone 1: Host Game -> Start. Note the 6-digit code on the table.
2. Phone 2: Join Game -> enter the code and a name -> Join. Should say "Looking for table..." then open
   the table. Phone 1 should show the new player within a few seconds.
3. Add phones 3 and 4 the same way. Every phone should show the same players.
4. Phone 1: Start Game. Only the player whose turn it is can bet; try tapping on the wrong phone.
5. Finish a hand: host picks the winner; every phone updates. Next Hand: dealer button rotates.
6. Lock one guest phone for 20 seconds, unlock, tap Reconnect: it keeps its seat and chips.
7. Wrong code (111111): fails with "No table found" after about 20 seconds.
Test with 2 phones first, then add the others.
