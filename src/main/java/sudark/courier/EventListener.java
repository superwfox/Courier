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
        var rows = FileManager.readCSV(AllowList.file);
        List<String> row = findPlayer(rows, player.getName(), player.getUniqueId());
        boolean migration = row == null;
        if (migration && rows != null) row = migrationCandidate(player, rows);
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
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, Component.text("§7请私聊机器人或在群内 @机器人，五分钟内重新登录。"));
            return;
        }
        if (migration) migrate(event, rows, row);
    }

    private List<String> migrationCandidate(Player player, List<List<String>> rows) {
        List<String> match = null;
        for (var row : rows) {
            if (row.size() < 4 || row.get(0).equals(player.getUniqueId().toString())) return null;
            if (!row.get(1).equalsIgnoreCase(player.getName())) continue;
            if (match != null || !row.get(1).equals(player.getName()) || !AllowList.hasUserId(row)) return null;
            match = row;
        }
        if (match == null || match.get(0).equals("null")) return null;
        String uid = match.get(2);
        if (rows.stream().filter(r -> AllowList.hasUserId(r) && uid.equals(r.get(2))).count() != 1) return null;
        UUID oldId;
        try {
            oldId = UUID.fromString(match.get(0));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        if (findPlayer(rows, player.getName(), oldId) != match) return null;
        return match;
    }

    private void migrate(PlayerLoginEvent event, List<List<String>> rows, List<String> match) {
        Player player = event.getPlayer();
        UUID oldId = UUID.fromString(match.get(0));
        String uid = match.get(2);
        var manager = player.getServer().getPluginManager().getPlugin("PlayerSkinManager");
        if (manager != null && manager.isEnabled()) {
            try {
                // Keep the two plugins independently installable.
                var migrate = manager.getClass().getMethod("migratePlayerData", Player.class, String.class,
                        UUID.class, java.util.function.BooleanSupplier.class);
                match.set(0, player.getUniqueId().toString());
                java.util.function.BooleanSupplier commit = () -> FileManager.writeCSV(AllowList.file, rows);
                if (Boolean.TRUE.equals(migrate.invoke(manager, player, uid, oldId, commit))) return;
            } catch (ReflectiveOperationException failure) {
                Courier.get().getLogger().log(java.util.logging.Level.SEVERE, "无法调用存档迁移", failure);
            }
        }
        event.disallow(PlayerLoginEvent.Result.KICK_OTHER,
                Component.text("§7迁移未完成，请联系管理员检查旧存档、目标文件和 PlayerSkinManager。"));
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
