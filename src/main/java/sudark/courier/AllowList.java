package sudark.courier;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import org.bukkit.Bukkit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class AllowList {
    static File file;

    private static File operators;

    static boolean operator(long uid) {
        try {
            return Files.readAllLines(operators.toPath()).stream().map(String::strip)
                    .anyMatch(Long.toString(uid)::equals);
        } catch (IOException failure) {
            return false;
        }
    }

    private static final Map<String, String> names = new HashMap<>();

    static String senderName(Long uid) {
        return uid == null ? "QQ" : names.getOrDefault(uid.toString(), "QQ");
    }

    private static void indexNames(List<List<String>> rows) {
        names.clear();
        if (rows == null) return;
        for (var row : rows) {
            if (!hasUserId(row)) continue;
            String name = row.get(1);
            names.merge(row.get(2), name.matches("[A-Za-z0-9_]{1,16}") ? name : "QQ", (a, b) -> "QQ");
        }
    }

    private AllowList() {}

    static void initialize(Courier plugin) {
        file = new File(plugin.getDataFolder(), "allowlist.csv");
        indexNames(FileManager.readCSV(file));
        operators = new File(plugin.getDataFolder(), "op.txt");
        try {
            Files.createDirectories(plugin.getDataFolder().toPath());
            if (Files.notExists(operators.toPath())) Files.createFile(operators.toPath());
        } catch (IOException failure) {
            plugin.getLogger().warning("无法创建 op.txt，管理员代绑需要此文件");
        }
    }

    private static final Map<Long, Long> approvals = new HashMap<>();

    static void approve(long uid, long now) {
        approvals.values().removeIf(deadline -> now >= deadline);
        approvals.put(uid, now + TimeUnit.MINUTES.toNanos(5));
    }

    static boolean consume(List<String> row, long now) {
        if (!hasUserId(row)) return false;
        Long deadline = approvals.remove(Long.valueOf(row.get(2)));
        return deadline != null && now < deadline;
    }

    static boolean hasUserId(List<String> row) {
        return row.size() >= 6 && row.get(5).equals("user_id") && row.get(2).matches("[1-9][0-9]{0,17}");
    }

    static String register(File target, String name, long uid) {
        return change(target, name, uid, false);
    }

    static String change(File target, String name, long uid, boolean admin) {
        if (!name.isEmpty() && !name.matches("[A-Za-z0-9_]{1,16}")) return "游戏名格式无效";
        List<List<String>> rows = FileManager.readCSV(target);
        if (rows == null) return "读取白名单失败";
        String id = Long.toString(uid);
        String registered = "已登记为[" + name + "](" + id + ")";
        List<String> own = null;
        for (List<String> row : rows) {
            if (row.size() < 4) return "白名单记录不完整";
            if (hasUserId(row) && row.get(2).equals(id)) {
                if (own != null) return "用户记录重复，请联系管理员";
                own = row;
            } else if (!name.isEmpty() && row.get(1).equalsIgnoreCase(name)) return "该游戏名已登记";
        }
        if (own != null) {
            if (!admin && !name.isEmpty() && !own.get(1).isEmpty()) return "已有登记，请先在群内发送绑定清名";
            if (target.equals(file) && !own.get(0).equals("null")) {
                try {
                    if (Bukkit.getPlayer(UUID.fromString(own.get(0))) != null) return "请先退出游戏";
                } catch (IllegalArgumentException invalid) {
                    return "原 UUID 异常，请联系管理员";
                }
            }
            own.set(1, name);
            if (!FileManager.writeCSV(target, rows)) return "写入白名单失败";
            if (target.equals(file)) indexNames(rows);
            approvals.remove(uid);
            return name.isEmpty() ? "已清除游戏名，保留角色记录" : registered;
        }
        if (name.isEmpty()) return "尚未登记游戏名";
        rows.add(List.of("null", name, id, "0", "0", "user_id"));
        if (!FileManager.writeCSV(target, rows)) return "写入白名单失败";
        if (target.equals(file)) indexNames(rows);
        return registered;
    }

    static void reset() {
        approvals.clear();
        names.clear();
    }
}
