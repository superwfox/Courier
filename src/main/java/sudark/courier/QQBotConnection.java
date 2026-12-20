package sudark.courier;

import com.google.gson.JsonObject;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;

final class QQBotConnection extends WebSocketClient {
    private final String token;
    private final Consumer<QQBotProtocol.Message> messages;
    private final Logger logger;
    private final Map<String, Long> pending = new ConcurrentHashMap<>();
    private volatile String authId;
    private volatile long retryAt;
    private volatile int retryDelaySeconds = 5;
    private volatile boolean authenticated;
    private volatile boolean stopped;
    private volatile long openedAt;

    QQBotConnection(String token, Consumer<QQBotProtocol.Message> messages, Logger logger) {
        super(URI.create("ws://127.0.0.1:3001/"));
        this.token = token;
        this.messages = messages;
        this.logger = logger;
    }

    @Override
    public void onOpen(ServerHandshake handshake) {
        if (stopped) {
            close();
            return;
        }
        authenticated = false;
        openedAt = System.nanoTime();
        authId = UUID.randomUUID().toString();
        send(QQBotProtocol.auth(authId, token).toString());
    }

    @Override
    public void onMessage(String text) {
        if (stopped) return;
        JsonObject frame = QQBotProtocol.parse(text);
        String id = QQBotProtocol.string(frame, "id");
        if (!QQBotProtocol.string(frame, "event").isEmpty()) {
            if (authenticated) {
                QQBotProtocol.Message message = QQBotProtocol.message(frame);
                if (message != null) messages.accept(message);
            }
            return;
        }
        if (!authenticated) {
            if (!id.equals(authId)) return;
            if (QQBotProtocol.isTrue(frame, "ok")) {
                retryDelaySeconds = 5;
                authenticated = true;
                if (!QQBotProtocol.isTrue(frame, "online")) {
                    logger.info("QQBotUtil 已认证，QQ 网关在认证时未在线");
                }
            } else {
                logger.warning("QQBotUtil 认证失败");
                close();
            }
            return;
        }
        if (pending.remove(id) != null && !QQBotProtocol.isTrue(frame, "ok")) {
            logger.warning("QQBotUtil 发送请求失败，request id=" + id);
        }
    }

    boolean sendMessage(QQBotProtocol.Conversation target, QQBotProtocol.Message reply,
                        int sequence, String text, String image) {
        return submit(QQBotProtocol.send(UUID.randomUUID().toString(), target, reply, sequence, text, image));
    }

    void askForIdentity(QQBotProtocol.Message message) {
        submit(QQBotProtocol.askForIdentity(UUID.randomUUID().toString(), message));
    }

    private boolean submit(JsonObject frame) {
        if (stopped || !authenticated || !isOpen() || pending.size() >= 256) return false;
        String id = QQBotProtocol.string(frame, "id");
        pending.put(id, System.nanoTime());
        try {
            send(frame.toString());
            return true;
        } catch (RuntimeException ignored) {
            pending.remove(id);
            logger.warning("QQBotUtil 无法发送请求");
            return false;
        }
    }

    void maintain() {
        if (stopped) return;
        long now = System.nanoTime();
        for (var request : pending.entrySet()) {
            if (now - request.getValue() >= TimeUnit.SECONDS.toNanos(45)
                    && pending.remove(request.getKey(), request.getValue())) {
                logger.warning("QQBotUtil 发送请求超时，结果未知，request id=" + request.getKey());
            }
        }
        if (isClosed() && now - retryAt >= 0) {
            retryAt = now + TimeUnit.SECONDS.toNanos(retryDelaySeconds);
            retryDelaySeconds = Math.min(60, retryDelaySeconds * 2);
            reconnect();
        } else if (isOpen() && !authenticated && now - openedAt >= TimeUnit.SECONDS.toNanos(10)) {
            close();
        }
    }

    void stop() {
        stopped = true;
        close();
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        authenticated = false;
        retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(retryDelaySeconds);
        if (!pending.isEmpty()) {
            pending.clear();
            logger.warning("QQBotUtil 已断开，在途发送结果未知");
        }
    }

    @Override
    public void onError(Exception error) {
        if (!stopped) logger.warning("QQBotUtil WebSocket 连接异常");
    }
}