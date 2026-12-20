package sudark.courier;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class EventListener implements Listener {
    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(PlayerLoginEvent event) {
        if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) return;
        Player player = event.getPlayer();
        List<String> row = findPlayer(FileManager.readCSV(AllowList.file), player.getName(), player.getUniqueId());
        if (row == null) {
            event.disallow(PlayerLoginEvent.Result.KICK_WHITELIST,
                    Component.text("§7请先向机器人发送 绑定 游戏名。已有记录请核对 UUID。"));
            return;
        }
        var manager = player.getServer().getPluginManager().getPlugin("PlayerSkinManager");
        boolean online = manager != null && manager.isEnabled()
                && player.getMetadata("PSM_ONLINE").stream()
                .anyMatch(value -> value.getOwningPlugin() == manager && Boolean.TRUE.equals(value.value()));
        if (!online && !AllowList.consume(row, System.nanoTime())) {
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, Component.text("§7请先私聊机器人发任意消息，五分钟内重新登录。"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        List<String> row = completeJoin(AllowList.file, player.getName(), player.getUniqueId());
        if (row == null) {
            player.kick(Component.text("§7白名单登记失败，请联系管理员。"));
            return;
        }
        float level = Float.parseFloat(row.get(3));
        player.setLevel((int) level);
        player.setExp(level - (int) level);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();

        List<List<String>> rows = FileManager.readCSV(AllowList.file);
        List<String> row = findPlayer(rows, player.getName(), player.getUniqueId());
        if (row == null) return;
        row.set(3, String.format(Locale.ROOT, "%.2f", player.getLevel() + player.getExp()));
        String totalExperience = Integer.toString(player.getTotalExperience());
        if (row.size() == 4) row.add(totalExperience);
        else row.set(4, totalExperience);
        FileManager.writeCSV(AllowList.file, rows);
    }

    static List<String> completeJoin(java.io.File target, String name, UUID uuid) {
        List<List<String>> rows = FileManager.readCSV(target);
        List<String> row = findPlayer(rows, name, uuid);
        if (row == null) return null;
        if (row.get(0).equals("null")) {
            row.set(0, uuid.toString());
            if (!FileManager.writeCSV(target, rows)) return null;
        }
        return row;
    }

    static List<String> findPlayer(List<List<String>> rows, String name, UUID uuid) {
        if (rows == null) return null;
        List<String> match = null;
        for (List<String> row : rows) {
            if (row.size() < 4) continue;
            if (!row.get(1).equals(name) && !row.get(0).equals(uuid.toString())) continue;
            boolean firstJoin = row.get(0).equals("null") && AllowList.hasUserId(row);
            if (match != null || !row.get(1).equals(name)) return null;
            if (!firstJoin && !row.get(0).equals(uuid.toString())) return null;
            try {
                float level = Float.parseFloat(row.get(3));
                if (!Float.isFinite(level) || level < 0 || level >= Integer.MAX_VALUE) return null;
            } catch (NumberFormatException ignored) {
                return null;
            }
            match = row;
        }
        return match;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        String message = event.getMessage();
        if (message.startsWith("#") && message.length() > 1) {
            Courier.get().sendGroup("[" + event.getPlayer().getName() + "] " + message.substring(1));
        }
    }
}