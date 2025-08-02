package com.chameleon.backend

import com.chameleon.backend.game.GameEngine
import com.chameleon.backend.game.GameState
import com.chameleon.backend.game.Player
import com.chameleon.backend.network.NetworkMessage
import com.chameleon.backend.network.PlayerActionType
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

class ChameleonGameServer {
    private val logger = LoggerFactory.getLogger(ChameleonGameServer::class.java)
    private val gameEngine = GameEngine()
    private val connections = ConcurrentHashMap<String, DefaultWebSocketSession>()
    private val playerSessions = ConcurrentHashMap<String, String>() // sessionId to playerId
    
    suspend fun handleWebSocketConnection(session: DefaultWebSocketSession) {
        val sessionId = generateSessionId()
        logger.info("New WebSocket connection established: sessionId=$sessionId")
        
        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) {
                    val messageText = frame.readText()
                    logger.debug("Received message from $sessionId: $messageText")
                    try {
                        val message = Json.decodeFromString<NetworkMessage>(messageText)
                        handleMessage(sessionId, session, message)
                    } catch (e: Exception) {
                        logger.error("Failed to parse message from $sessionId: $messageText", e)
                    }
                }
            }
        } catch (e: ClosedReceiveChannelException) {
            logger.info("WebSocket connection closed normally: sessionId=$sessionId")
        } catch (e: Exception) {
            logger.error("WebSocket connection error for sessionId=$sessionId", e)
        } finally {
            handlePlayerDisconnection(sessionId)
        }
    }
    
    private suspend fun handleMessage(sessionId: String, session: DefaultWebSocketSession, message: NetworkMessage) {
        logger.debug("Handling message type ${message::class.simpleName} from sessionId=$sessionId")
        when (message) {
            is NetworkMessage.JoinGameRequest -> {
                logger.info("Player join request: sessionId=$sessionId, playerName=${message.playerName}")
                handleJoinGame(sessionId, session, message.playerName)
            }
            is NetworkMessage.PlayerAction -> {
                logger.info("Player action: ${message.action} from playerId=${message.playerId}")
                handlePlayerAction(message)
            }
            else -> {
                logger.warn("Unhandled message type: ${message::class.simpleName} from sessionId=$sessionId")
            }
        }
    }
    
    private suspend fun handleJoinGame(sessionId: String, session: DefaultWebSocketSession, playerName: String) {
        val currentPlayers = gameEngine.gameState.players
        logger.info("Join game request: playerName=$playerName, currentPlayers=${currentPlayers.size}")
        
        if (currentPlayers.size >= 8) {
            logger.warn("Game is full, rejecting player: $playerName")
            session.send(Frame.Text(Json.encodeToString(NetworkMessage.serializer(), 
                NetworkMessage.JoinGameResponse(false, null, "Game is full"))))
            return
        }
        
        val playerId = "player_${currentPlayers.size}"
        val newPlayer = Player(id = playerId, name = playerName)
        
        connections[sessionId] = session
        playerSessions[sessionId] = playerId
        
        // Add player to game - need to update the game engine's internal state
        val updatedPlayers = currentPlayers + newPlayer
        gameEngine.updatePlayers(updatedPlayers)
        
        logger.info("Player joined successfully: playerId=$playerId, playerName=$playerName, totalPlayers=${updatedPlayers.size}")
        
        // Send success response
        session.send(Frame.Text(Json.encodeToString(NetworkMessage.serializer(),
            NetworkMessage.JoinGameResponse(true, playerId, "Joined successfully"))))
        
        // Broadcast updated game state
        broadcastGameState(gameEngine.gameState)
    }
    
    private suspend fun handlePlayerAction(action: NetworkMessage.PlayerAction) {
        when (action.action) {
            PlayerActionType.SUBMIT_CLUE -> {
                gameEngine.submitClue(action.playerId, action.data)
            }
            PlayerActionType.SUBMIT_VOTE -> {
                gameEngine.submitVote(action.playerId, action.data)
            }
            PlayerActionType.SUBMIT_CHAMELEON_GUESS -> {
                gameEngine.submitChameleonGuess(action.data)
            }
            PlayerActionType.START_VOTING -> {
                gameEngine.startVoting()
            }
            PlayerActionType.READY_FOR_NEXT_ROUND -> {
                gameEngine.startNewRound()
            }
        }
        
        broadcastGameState(gameEngine.gameState)
    }
    
    private suspend fun handlePlayerDisconnection(sessionId: String) {
        val playerId = playerSessions[sessionId]
        if (playerId != null) {
            val playerName = gameEngine.gameState.players.find { it.id == playerId }?.name ?: "Unknown"
            logger.info("Player disconnected: sessionId=$sessionId, playerId=$playerId, playerName=$playerName")
            
            connections.remove(sessionId)
            playerSessions.remove(sessionId)
            
            // Remove player from game
            val updatedPlayers = gameEngine.gameState.players.filter { it.id != playerId }
            gameEngine.updatePlayers(updatedPlayers)
            
            logger.info("Player removed from game: playerId=$playerId, remainingPlayers=${updatedPlayers.size}")
            
            // Broadcast player left message
            broadcastMessage(NetworkMessage.PlayerLeft(playerId, playerName))
            
            broadcastGameState(gameEngine.gameState)
        } else {
            logger.debug("Session disconnected with no associated player: sessionId=$sessionId")
        }
    }
    
    private suspend fun broadcastGameState(gameState: GameState) {
        broadcastMessage(NetworkMessage.GameStateUpdate(gameState))
    }
    
    private suspend fun broadcastMessage(message: NetworkMessage) {
        val messageText = Json.encodeToString(NetworkMessage.serializer(), message)
        logger.debug("Broadcasting message to ${connections.size} connections: ${message::class.simpleName}")
        
        connections.values.forEach { session ->
            try {
                session.send(Frame.Text(messageText))
            } catch (e: Exception) {
                logger.error("Failed to send message to session", e)
            }
        }
    }
    
    fun startGame(playerNames: List<String>) {
        gameEngine.startNewGame(playerNames)
    }
    
    private fun generateSessionId(): String = "session_${System.currentTimeMillis()}_${(0..999).random()}"
}

fun main() {
    val logger = LoggerFactory.getLogger("ChameleonBackend")
    val gameServer = ChameleonGameServer()
    
    logger.info("Starting Chameleon Game Server...")
    
    embeddedServer(Netty, host = "0.0.0.0", port = 8080) {
        install(WebSockets) {
            pingPeriodMillis = 15000
            timeoutMillis = 15000
            maxFrameSize = Long.MAX_VALUE
            masking = false
        }
        
        install(ContentNegotiation) {
            json(Json {
                prettyPrint = true
                isLenient = true
            })
        }
        
        routing {
            webSocket("/game") {
                gameServer.handleWebSocketConnection(this)
            }
        }
    }.start(wait = true)
    
    logger.info("Chameleon Game Server started successfully on 0.0.0.0:8080")
}
