# CHIPR

CHIPR is an Android app for playing poker in person with real cards and no physical chips. Phones connect directly to each other with no internet. The host phone enforces the betting rules and keeps the pot and every player's stack, and the players settle each pot by a unanimous vote.

This repository holds the Occidental College CS comps paper about CHIPR and the app's source code.

## What is in this repository

| Path | Contents |
|---|---|
| `document.tex`, `references.bib`, `oxycomps.sty`, `Makefile` | LaTeX source of the paper (Oxy CS comps template) |
| `figureA1.pdf`, `figureB1.pdf`, `table.png` | Figures used in the paper |
| `android/` | The Android Studio project: app source and unit tests |
| `data/test-results/` | Saved output of the unit-test run reported in the paper |
| `data/session-notes.md` | Notes on the physical-phone sessions |

To build the paper, run `make` in this folder (requires a LaTeX installation with `latexmk` and `biber`), or upload the paper files to Overleaf.

## Replication instructions

### Software requirements

- Android Studio Quail 4 with the Android SDK, API level 37 (compileSdk 37, targetSdk 37, minSdk 24).
- A JDK to launch Gradle. The one bundled with Android Studio is sufficient. The build compiles to Java 11 and uses a JDK 25 toolchain for the Gradle daemon, which Gradle downloads automatically.
- Gradle 9.6.0 (through the included wrapper), Android Gradle Plugin 9.4.1, Kotlin 2.2.10, Jetpack Compose BOM 2024.09.00, kotlinx.serialization JSON 1.9.0, Google Play Services Nearby 19.3.0, and JUnit 4.13.2. All are declared in `android/gradle/libs.versions.toml` and `android/app/build.gradle.kts`, so Gradle resolves them automatically.
- At least two physical Android phones running Android 7.0 (API 24) or later, each with Bluetooth and Wi-Fi turned on. Nearby Connections does not work reliably on emulators. No internet connection, server, or account is needed.

### Installation and running

1. Clone this repository and open the `android` folder in Android Studio. Wait for the Gradle sync to finish.
2. Run the unit tests. In Android Studio, right-click `app/src/test` and choose Run Tests. From a terminal in the `android` folder:

   ```
   chmod +x gradlew
   ./gradlew testDebugUnitTest
   ```

   Expected result: 113 tests pass.
3. Run the randomized simulation on its own:

   ```
   ./gradlew testDebugUnitTest --tests "com.example.chipr.NetworkSessionTest"
   ```

   The simulation is the test `randomChaosFromManyPhones_everyoneStaysInSync_andChipsNeverChange`, which plays 150 games with five players and a fixed random seed. Expected result: the test passes, which means zero conservation violations and zero replica mismatches.
4. Install the app on two or more phones: connect each by USB with developer mode enabled and click Run, or run `./gradlew installDebug` for each device.
5. Grant the location, Bluetooth, and nearby-device permissions when prompted. The app asks for them when a player first taps Host Game or Join Game.
6. On one phone choose Host Game and note the six-digit code. On the other phones choose Join Game and enter the code. A table holds up to nine players, and a phone can join before the first hand or between hands. Start a hand and play with real cards. A player can cash out from the table screen between hands.

### Datasets

CHIPR needs no external dataset. The only data are the outputs that the tests and sessions produce, saved in `data/`. Running the tests again writes a fresh HTML report to `android/app/build/reports/tests/testDebugUnitTest/index.html`.

## Code overview

The code is in `android/app/src/main/java/com/example/chipr/`, organized in layers so that the rules can be tested without a phone and the network can be replaced without touching the rules. Dependencies point one way: UI, ViewModel, sessions, then transport and engine, then model.

### Major components

- **`model`**: plain data types (`Player`, `GameConfig`, and the stage and action enumerations).
- **`engine`**: the chip engine (`ChipEngine`, `TableState`, `CashOut`, `ActivityLog`). It handles betting rounds, blinds and antes, minimum raises, all-ins, the running pot and its division into main and side pots at showdown, refunds, odd-chip splitting, dealer rotation, rebuys, cash-outs, and the winner vote. It depends only on `model` and has no Android or network dependencies.
- **`net`**: the message protocol, the transport, and the sessions.
  - `GameProtocol` defines the messages.
  - `Transport` is an interface. `NearbyTransport` implements it with Nearby Connections; the tests use an in-memory fake.
  - `HostSession` runs on the host phone and owns the one authoritative table. It checks each request, calls the engine, and broadcasts the result.
  - `ClientSession` runs on the other phones. It sends the player's requests to the host and passes on the state updates it receives.
- **`ui`**: `GameViewModel` exposes the table state and sends requests. The Compose screens (`HomeScreen`, `HostGameScreen`, `JoinGameScreen`, `PokerTableScreen`) display state and forward taps. They contain no game rules.

The unit tests are in `android/app/src/test/java/com/example/chipr/`.

### Data passed between components

A tap on a screen becomes a request in `GameViewModel`, which goes through `ClientSession` and the transport to the host. `HostSession` checks it and passes it to the engine, which returns a new `TableState`. `HostSession` broadcasts that state to every phone, and the screens redraw from it. Phones never exchange messages with each other.

Every message is a subtype of `GameMessage`, encoded as JSON with kotlinx.serialization (a `msg` field names the type) and sent as a Nearby Connections bytes payload.

| Direction | Message (`msg` value) | Fields |
|---|---|---|
| Phone to host | `JoinRequest` (`join`) | `playerId`, `name`, `avatar` |
| Phone to host | `ActionRequest` (`action`) | `action` (fold, check, call, bet, raise, all-in), `amount` |
| Phone to host | `VoteWinnersRequest` (`vote`) | `winnerIds` |
| Phone to host | `RebuyRequest` (`rebuy`) | `playerId` |
| Phone to host | `PlayOnRequest` (`play_on`), `CashOutRequest` (`cash_out`) | none |
| Host's own controls | `StartGameRequest` (`start`), `NextHandRequest` (`next_hand`), `ForceShowdownRequest` (`showdown`), `UndoRequest` (`undo`) | none |
| Host to phone | `JoinAccepted` (`join_ok`) | `playerId` |
| Host to phone | `JoinRejected` (`join_no`) | `reason` |
| Host to all phones | `StateUpdate` (`state`) | `table` |
| Host to phone | `RequestRejected` (`rejected`) | `message` |
| Host to phone | `CashedOut` (`cashed_out`) | `cents` |

A request does not name its sender; the host identifies the player from the connection the request arrived on. The `table` in a `StateUpdate` is the whole `TableState`: the players with their stacks and bets, the configuration, the stage, the dealer and turn positions, the pots, the votes, and the 30 newest lines of the history log.

### Where to extend

- A new variant such as Omaha goes in the engine, with new tests.
- A different transport means implementing the `Transport` interface in `net`.
- Host hand-over would involve `HostSession` and the message protocol.
- Host approval for joiners would add a message type in `GameProtocol` and a prompt in the host's UI.
- A new theme or layout affects only the UI screens.
