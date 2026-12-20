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
    private final Consumer<QQBotProtocol.Message> messages;
    private final Logger logger;
    private final Map<String, Long> pending = new ConcurrentHashMap<>();
    private volatile long retryAt;
    private volatile int retryDelaySeconds = 5;
    private volatile boolean stopped;

    QQBotConnection(Consumer<QQBotProtocol.Message> messages, Logger logger) {
        super(URI.create("ws://127.0.0.1:3001/"));
        this.messages = messages;
        this.logger = logger;
    }

    @Override
    public void onOpen(ServerHandshake handshake) {
        if (stopped) {
            close();
            return;
        }
        retryDelaySeconds = 5;
        logger.info("QQBotUtil WebSocket 连接成功");
    }

    @Override
    public void onMessage(String text) {
        if (stopped) return;
        JsonObject frame = QQBotProtocol.parse(text);
        if (!QQBotProtocol.string(frame, "event").isEmpty()) {
            QQBotProtocol.Message message = QQBotProtocol.message(frame);
            if (message != null) messages.accept(message);
            return;
        }
        String id = QQBotProtocol.string(frame, "id");
        if (pending.remove(id) != null && !QQBotProtocol.isTrue(frame, "ok")) {
            String error = QQBotProtocol.string(frame, "error");
            var code = java.util.regex.Pattern.compile("^QQ HTTP [0-9]+ code=-?[0-9]+").matcher(error);
            logger.warning("QQBotUtil 发送请求失败，request id=" + id + (code.find() ? "，" + code.group() : ""));
        }
    }

    boolean replyMarkdown(QQBotProtocol.Message reply, String content) {
        JsonObject frame = QQBotProtocol.send(UUID.randomUUID().toString(), reply.conversation(), reply, 1, content, null);
        frame.addProperty("type", "markdown");
        return submit(frame);
    }

    boolean sendMessage(QQBotProtocol.Conversation target, QQBotProtocol.Message reply,
                        int sequence, String text, String image) {
        return submit(QQBotProtocol.send(UUID.randomUUID().toString(), target, reply, sequence, text, image));
    }

    void askForIdentity(QQBotProtocol.Message message) {
        submit(QQBotProtocol.askForIdentity(UUID.randomUUID().toString(), message));
    }

    private boolean submit(JsonObject frame) {
        String id = QQBotProtocol.string(frame, "id");
        if (stopped || !isOpen() || pending.size() >= 256) {
            logger.warning("QQBotUtil 请求未发送，" + (stopped || !isOpen() ? "连接不可用" : "等待队列已满")
                    + "，request id=" + id);
            return false;
        }
        pending.put(id, System.nanoTime());
        try {
            send(frame.toString());
            return true;
        } catch (RuntimeException ignored) {
            pending.remove(id);
            logger.warning("QQBotUtil 无法发送请求，request id=" + id);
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
        }
    }

    void stop() {
        stopped = true;
        close();
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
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
