package sudark.courier;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.Locale;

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
        boolean group = message.conversation().group();
        if (isBindingCommand(command)) {
            String name = command.substring(2).strip();
            if (!group && command.equals("绑定")) return; // QQBotUtil issues the code.
            if (group && command.matches("绑定\\s+[0-9]{6}")
                    && (content.strip().startsWith("绑定") || (message.groupAt()
                    && content.strip().matches("<@!?[A-Za-z0-9_-]+>\\s*绑定\\s+[0-9]{6}")))) return;
            boolean delegated = message.mentionedId() != null;
            String result;
            if (!command.equals("绑定") && !Character.isWhitespace(command.charAt(2))) {
                result = "请发送 绑定 游戏名，名称前需留空格";
            } else if (name.matches("[0-9]{6}")) {
                result = "请在群内发送 绑定 六位码";
            } else if (message.senderId() == null) {
                result = group ? "无法识别群身份，请稍后重试" : "请先私聊发送绑定，再到群里提交验证码。";
            } else if (message.unresolvedMention() || (group && !delegated && content.strip().startsWith("<@") && !message.groupAt())) {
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
        if (command.equals("cf") || command.equals("查服")) {
            // Only exact, unprefixed queries have the gateway's three-second fallback.
            if (content.equals(command) && now - receivedAt >= TimeUnit.MILLISECONDS.toNanos(2500)) return;
            int count = Bukkit.getOnlinePlayers().size();
            if (command.equals("查服")) {
                connection.replyMarkdown(message, serverStatusMarkdown(count));
                return;
            }
            if (count > 0) {
                String image = Picture.createPic();
                if (content.equals(command) && System.nanoTime() - receivedAt >= TimeUnit.MILLISECONDS.toNanos(2500)) return;
                if (image != null && connection.sendMessage(message.conversation(), message, 1, null, image)) return;
            }
            String text = count == 0 ? "服里没人" : "在线玩家 " + count;
            connection.sendMessage(message.conversation(), message, 1, text, null);
            return;
        }
        String stripped = content.strip();
        if (command.equals("确认更换")) {
            connection.sendMessage(message.conversation(), message, 1, "请在群内单发绑定清名，再发送 绑定 新游戏名", null);
            return;
        }
        if (!group || message.groupAt()) {
            String result = message.senderId() == null
                    ? (group ? "无法识别群身份，请稍后重试" : "请私聊发送绑定，再到群里提交验证码。")
                    : "已放行，五分钟内可登录一次";
            // Leave sequences 1 and 2 for business replies and the first private binding code.
            connection.sendMessage(message.conversation(), message, 3, result, null);
        }
        if (message.conversation().group() && !stripped.isEmpty()) {
            String plain = stripped.replaceAll("[\\p{Cntrl}§]", " ");
            int end = plain.offsetByCodePoints(0, Math.min(25, plain.codePointCount(0, plain.length())));
            String sender = AllowList.senderName(message.senderId());
            String identity = message.senderId() == null ? sender : sender + "(" + message.senderId() + ")";
            String body = plain.substring(0, end) + (end < plain.length() ? "…" : "");
            Bukkit.broadcast(Component.text("[", NamedTextColor.WHITE)
                    .append(Component.text(sender, NamedTextColor.YELLOW))
                    .append(Component.text("] " + body))
                    .hoverEvent(HoverEvent.showText(Component.text("该消息由 QQ 群中  " + identity + " 发送"))));
        }
    }

    private static String serverStatusMarkdown(int count) {
        double mspt = Bukkit.getAverageTickTime();
        StringBuilder status = new StringBuilder(String.format(Locale.ROOT,
                "# 服务器状态\n在线人数 **%d**\nTPS **%.1f** | MSPT **%.1f**\n\n## 在线玩家",
                count, Math.min(20, 1000 / mspt), mspt));
        if (count == 0) status.append("\n服里没人");
        for (var player : Bukkit.getOnlinePlayers()) {
            status.append("\n- ").append(player.getName().replace("_", "\\_"));
        }
        return status.toString();
    }

    static boolean isBindingCommand(String content) {
        return content.stripLeading().replaceFirst("^(?:<@!?[^>]+>\\s*)+", "").startsWith("绑定");
    }
}
