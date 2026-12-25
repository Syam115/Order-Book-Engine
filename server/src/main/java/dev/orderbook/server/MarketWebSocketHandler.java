package dev.orderbook.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.orderbook.engine.model.BookSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Component
public class MarketWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(MarketWebSocketHandler.class);

    private final ObjectMapper objectMapper;
    private final Map<String, Set<WebSocketSession>> subscribers = new ConcurrentHashMap<>();
    private volatile SnapshotProvider snapshotProvider;

    @FunctionalInterface
    public interface SnapshotProvider {
        BookSnapshot snapshot(String symbol);
    }

    public MarketWebSocketHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void setSnapshotProvider(SnapshotProvider provider) {
        this.snapshotProvider = provider;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String symbol = extractSymbol(session);
        if (symbol == null) {
            return;
        }
        subscribers.computeIfAbsent(symbol, k -> new CopyOnWriteArraySet<>()).add(session);
        if (snapshotProvider != null) {
            BookSnapshot snap = snapshotProvider.snapshot(symbol);
            if (snap != null) {
                sendToSession(session, Map.of("type", "book", "symbol", symbol, "data", snap));
            }
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String symbol = extractSymbol(session);
        if (symbol != null) {
            Set<WebSocketSession> set = subscribers.get(symbol);
            if (set != null) {
                set.remove(session);
            }
        }
    }

    public void broadcast(String symbol, Object payload) {
        Set<WebSocketSession> sessions = subscribers.get(symbol);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("Failed to serialize WebSocket message", e);
            return;
        }
        TextMessage msg = new TextMessage(json);
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                sessions.remove(session);
                continue;
            }
            try {
                synchronized (session) {
                    session.sendMessage(msg);
                }
            } catch (IOException e) {
                sessions.remove(session);
            }
        }
    }

    private void sendToSession(WebSocketSession session, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (Exception e) {
            log.debug("Failed to send initial snapshot to WS session", e);
        }
    }

    private String extractSymbol(WebSocketSession session) {
        if (session.getUri() == null) {
            return null;
        }
        String path = session.getUri().getPath();
        int idx = path.lastIndexOf('/');
        return idx >= 0 && idx < path.length() - 1 ? path.substring(idx + 1).toUpperCase() : null;
    }
}
