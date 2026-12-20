package sudark.courier;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public final class Courier extends JavaPlugin {
    private record MessageKey(QQBotProtocol.Conversation conversation, String id) {}

    private final LinkedHashMap<MessageKey, Long> seen = new LinkedHashMap<>();
    private volatile QQBotConnection client;
    private final DiscoveredGroups groups = new DiscoveredGroups();

    public static Courier get() {
        return getPlugin(Courier.class);
    }

    @Override
    public void onEnable() {
        AllowList.initialize(this);
        Bukkit.getPluginManager().registerEvents(new EventListener(), this);

        QQBotConnection connection = new QQBotConnection(this::receive, getLogger());
        client = connection;
        connection.connect();
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, connection::maintain, 100L, 100L);
    }

    @Override
    public void onDisable() {
        QQBotConnection connection = client;
        client = null;
        if (connection != null) connection.stop();
        seen.clear();
        groups.clear();
        AllowList.reset();
    }

    void sendGroup(String text) {
        QQBotConnection connection = client;
        if (connection != null) groups.forEach(group -> connection.sendMessage(group, null, 0, text, null));
    }

    private void receive(QQBotProtocol.Message message) {
        long receivedAt = System.nanoTime();
        Bukkit.getScheduler().runTask(this, () -> handle(message, receivedAt));
    }

    private void handle(QQBotProtocol.Message message, long receivedAt) {
        QQBotConnection connection = client;
        if (connection == null) return;
        groups.observe(message.conversation());

        long now = System.nanoTime();
        seen.values().removeIf(time -> now - time > TimeUnit.MINUTES.toNanos(1));
        MessageKey key = new MessageKey(message.conversation(), message.id());
        if (seen.putIfAbsent(key, now) != null) return;
        if (seen.size() > 4096) seen.pollFirstEntry();

        String content = message.content();
        if ((!message.conversation().group() || message.groupAt()) && message.senderId() != null) {
            AllowList.approve(message.senderId(), receivedAt);
        }
        String command = content.strip().replaceFirst("^(?:<@!?[^>]+>\\s*)+", "");
        if (message.conversation().group() && (command.equals("绑定") || command.startsWith("绑定 "))) {
            String name = command.substring(2).strip();
            if (name.matches("[0-9]{6}") || message.senderId() == null) return;
            boolean delegated = message.mentionedId() != null;
            String result;
            if (message.unresolvedMention() || (!delegated && content.strip().startsWith("<@") && !message.groupAt())) {
                result = "无法确认目标，请只 @一名群成员";
            } else if (delegated && !AllowList.operator(message.senderId())) {
                result = "仅管理员可代为绑定";
            } else {
                long uid = delegated ? message.mentionedId() : message.senderId();
                result = AllowList.change(AllowList.file, name, uid, delegated);
            }
            connection.sendMessage(message.conversation(), message, 1, result, null);
            return;
        }
        if (command.startsWith("绑定 ") && !command.substring(3).strip().matches("[0-9]{6}")) {
            if (message.senderId() != null) {
                String result = AllowList.register(AllowList.file, command.substring(3).strip(), message.senderId());
                connection.sendMessage(message.conversation(), message, 1, result, null);

            } else if (message.unbound()) {
                connection.sendMessage(message.conversation(), message, 1, "请先私聊发送绑定，再到群里提交验证码。", null);
            }
            return;
        }
        if (content.equals("cf") || content.equals("查服")) {
            if (now - receivedAt >= TimeUnit.MILLISECONDS.toNanos(2500)) return;
            String text = "在线玩家 " + Bukkit.getOnlinePlayers().size();
            if (message.conversation().group() && content.equals("查服")) {
                double mspt = Bukkit.getAverageTickTime();
                String players = Bukkit.getOnlinePlayers().stream().map(player -> player.getName())
                        .collect(Collectors.joining(", "));
                text += String.format("%nTPS %.1f | MSPT %.1f", Math.min(20, 1000 / mspt), mspt);
                if (!players.isEmpty()) text += "\n" + players;
            }
            boolean sent = connection.sendMessage(message.conversation(), message, 1, text, null);
            if (sent && message.conversation().group() && content.equals("cf") && !Bukkit.getOnlinePlayers().isEmpty()) {
                String image = Picture.createPic();
                if (image != null && System.nanoTime() - receivedAt < TimeUnit.MILLISECONDS.toNanos(2500)) {
                    connection.sendMessage(message.conversation(), message, 2, null, image);
                }
            }
            return;
        }
        String stripped = content.strip();
        if (isBindingCommand(stripped) || stripped.equals("确认更换")) return;
        if (message.conversation().group() && !stripped.isEmpty()) {
            String plain = stripped.replaceAll("[\\p{Cntrl}§]", " ");
            int end = plain.offsetByCodePoints(0, Math.min(25, plain.codePointCount(0, plain.length())));
            Bukkit.broadcastMessage("§7[QQ] §f" + plain.substring(0, end) + (end < plain.length() ? "…" : ""));
        }
    }

    static boolean isBindingCommand(String content) {
        return content.stripLeading().replaceFirst("^(?:<@!?[^>]+>\\s*)+", "").startsWith("绑定");
    }
}
