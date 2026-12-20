package sudark.courier;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class AllowList {
    static File file;

    private AllowList() {}

    static void initialize(Courier plugin) {
        file = new File(plugin.getDataFolder(), "allowlist.csv");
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
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return "游戏名格式无效";
        List<List<String>> rows = FileManager.readCSV(target);
        if (rows == null) return "读取白名单失败";
        String id = Long.toString(uid);
        for (List<String> row : rows) {
            if (row.size() < 4) return "白名单记录不完整";
            if (row.get(1).equalsIgnoreCase(name)) return "该游戏名已登记";
            if (hasUserId(row) && row.get(2).equals(id)) return "该用户已登记游戏名";
        }
        rows.add(List.of("null", name, id, "0", "0", "user_id"));
        return FileManager.writeCSV(target, rows) ? "登记成功，离线玩家请在进服前私聊机器人" : "写入白名单失败";
    }

    static void reset() {
        approvals.clear();
    }
}