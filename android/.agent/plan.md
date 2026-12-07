# Project Plan

Build CHIPR: A poker app where players can play poker with real cards but without physical chips. 
Features include:
1. Homescreen with "Host Game" and "Join Game" buttons.
2. Host Game flow: Set buy-in amount, limits, blinds, ante, sounds, and generate a unique Game Code (e.g. 6-digit code). Also House Rules screen.
3. Join Game flow: Enter Game Code to join an active room with multiple players.
4. Play Screen: 
   - Poker table layout with players seated around in a circle/oval.
   - Central "Pot" displaying the total chip amount in the pot.
   - Player chips/balances, Dealer button (D), Small Blind (LB), Big Blind (BB) rotation clockwise.
   - Action controls on turn: Call, Raise, Fold, Check, Bet.
   - Interactive simulation / local multiplayer support so users can easily test and play.

## Project Brief

# Project Brief: CHIPR (MVP)

## Overview
CHIPR is a digital chip tracker and game manager for poker nights where players use real physical cards while eliminating the need for physical poker chips.

## Features
1. **Home & Lobby**: Clean startup screen featuring prominent "Host Game" and "Join Game" actions to quickly start or enter a session.
2. **Host Game Configuration**: Flow to set up game parameters including buy-in amount, betting limits, blinds, ante, house rules, and generate a unique 6-digit Game Code.
3. **Join Game Room**: Streamlined entry screen where players input a 6-digit Game Code to join an active room.
4. **Interactive Poker Table & Action Controls**: Visual poker table layout with seated players, central Pot display, player balances, dealer/blind (SB/BB) rotation, and turn-based action controls (Call, Raise, Fold, Check, Bet) supported by local simulation and multiplayer state management.

## High-Level Technical Stack
- **Language**: Kotlin
- **UI Framework**: Jetpack Compose
- **Concurrency & State Management**: Kotlin Coroutines & StateFlow (for reactive chip tracking and local simulation)
- **Navigation**: Jetpack Navigation 3 (state-driven navigation)
- **Adaptive UI**: Compose Material Adaptive Library (for adaptive multi-pane and responsive layout support)
- **Persistence**: None (In-memory state management for MVP game sessions)

## Implementation Steps
**Total Duration:** 13m 14s

### Task_1_HomeAndLobby: Build Home & Lobby screen featuring 'Host Game' and 'Join Game' actions using Jetpack Compose with navigation setup.
- **Status:** COMPLETED
- **Updates:** Successfully built Home & Lobby screen with Jetpack Compose, navigation routes, and polished Material 3 design. Verified build passes.
- **Acceptance Criteria:**
  - Home screen displays Host and Join game actions
  - Navigation skeleton correctly sets up routes
  - project builds successfully
- **Duration:** 3m 47s

### Task_2_HostAndJoinGameFlow: Implement Host Game configuration flow (buy-in, blinds, 6-digit code generation) and Join Game room entry screen.
- **Status:** COMPLETED
- **Updates:** Successfully implemented Host Game configuration flow with buy-in, blinds, ante, limits, and 6-digit game code generation, along with Join Game room entry screen, GameViewModel state management, and unit tests. Verified build and tests pass successfully.
- **Acceptance Criteria:**
  - Host configuration screen allows setting game parameters and generates 6-digit code
  - Join screen allows entering 6-digit code to connect to room
  - project builds successfully
- **Duration:** 1m 39s

### Task_3_PokerTableAndActionControls: Create interactive Poker Table UI with central Pot display, player balances, dealer/blind rotation, and action controls (Call, Raise, Fold, Check, Bet) backed by local StateFlow simulation.
- **Status:** COMPLETED
- **Updates:** Successfully implemented interactive Poker Table UI with oval poker table, central pot, seated players around the table, role rotation (D, SB, BB), action controls (Fold, Call, Raise, Check, Bet), and bot simulation supporting full local gameplay. Verified build and unit tests pass successfully.
- **Acceptance Criteria:**
  - Visual poker table displays seated players and central Pot
  - Blind rotation and dealer button work correctly
  - Action controls (Call, Raise, Fold, Check, Bet) update player balances and pot dynamically
  - project builds successfully
- **Duration:** 3m 19s

### Task_4_RunAndVerify: Run and Verify application stability, build pass, app does not crash, and alignment with MVP requirements.
- **Status:** COMPLETED
- **Updates:** Successfully completed Task 4: Verified app stability, successful build, zero crashes, and complete alignment with all MVP poker app requirements across Home, Host, Join, and Poker Table screens.
- **Acceptance Criteria:**
  - project builds successfully
  - app does not crash
  - make sure all existing tests pass
  - all MVP features verified
- **Duration:** 4m 29s

