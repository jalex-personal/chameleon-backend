# Chameleon Game Backend

A Kotlin backend server for the Chameleon multiplayer game using Ktor and WebSockets.

## Features

- WebSocket-based real-time multiplayer game communication
- Game state management and synchronization
- Support for multiple concurrent players
- Chameleon game logic implementation

## Requirements

- Java 17 or higher
- Kotlin 1.9.20

## Running the Server

1. Navigate to the backend directory:
   ```bash
   cd chameleon-backend
   ```

2. Run the server:
   ```bash
   ./gradlew run
   ```

The server will start on port 8080 by default.

## API Endpoints

### WebSocket Endpoint

- **Path**: `/game`
- **Protocol**: WebSocket
- **Port**: 8080

### Message Types

The server communicates using JSON messages over WebSocket:

#### Client to Server Messages

1. **JoinGameRequest**
   ```json
   {
     "type": "JoinGameRequest",
     "playerName": "PlayerName"
   }
   ```

2. **PlayerAction**
   ```json
   {
     "type": "PlayerAction",
     "playerId": "player_0",
     "action": "SUBMIT_CLUE",
     "data": "clue_text"
   }
   ```

#### Server to Client Messages

1. **JoinGameResponse**
   ```json
   {
     "type": "JoinGameResponse",
     "success": true,
     "playerId": "player_0",
     "message": "Joined successfully"
   }
   ```

2. **GameStateUpdate**
   ```json
   {
     "type": "GameStateUpdate",
     "gameState": { ... }
   }
   ```

## Game Flow

1. Players connect to the WebSocket endpoint
2. Players send JoinGameRequest with their name
3. Server assigns player IDs and broadcasts game state updates
4. Game progresses through phases: SETUP → GIVING_CLUES → DISCUSSION → VOTING → etc.
5. Players submit actions (clues, votes, guesses) via PlayerAction messages
6. Server processes actions and broadcasts updated game state

## Configuration

The server runs on `localhost:8080` by default. To run on a different port or make it accessible from other devices on the network, modify the `main()` function in `App.kt`.

For local network access, you may need to:
1. Change `localhost` to `0.0.0.0` in the server configuration
2. Configure firewall rules to allow connections on port 8080
3. Use the actual IP address of the host machine when connecting from mobile devices
