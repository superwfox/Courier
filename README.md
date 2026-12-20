# Courier

Courier 将 Paper 1.21 服务器与同机运行的 QQBotUtil 连接。插件使用 Java 21、Java-WebSocket 和 Gson，QQBotUtil 负责连接 QQ 开放平台。

## 配置

从 Paper 进程的环境读取以下变量。变量值由部署环境管理。

| 变量 | 用途 |
| --- | --- |
| `COURIER_QQBOT_WS_TOKEN` | QQBotUtil 的 `ws_token`。缺失时停用 QQ 桥接。 |

Courier 固定连接 `ws://127.0.0.1:3001/`，每次连接后发送 `auth`，认证成功后处理事件。QQ 开放平台的 AppID 和 AppSecret 在 QQBotUtil 中配置。

## 消息

- 收到群普通消息或 @ 事件后，Courier 在内存中登记该群并转发普通消息至 Minecraft。游戏内以 `#` 开头的聊天发送到本次运行已发现的所有群，送达受 QQ 平台权限和额度约束。重启后重新收集，尚未产生事件的群不会收到转发。
- 群聊和私聊支持 `cf`、`查服`。私聊只返回在线人数。群内 `查服` 返回人数、玩家和 tick 状态，`cf` 先返回人数，再尝试发送在线列表 PNG。
- 查服回复由原事件决定发回的群或私聊，使用原事件 `data.id` 作为 `msg_id`。文本使用 `msg_seq: 1`，同一事件的图片使用 `msg_seq: 2`。Courier 为 QQBotUtil 的三秒兜底预留时间，截止后跳过剩余回复。
- 本地请求失败只记通用错误。发送请求无自动重发，QQBotUtil 的本地接收与 QQ 平台最终送达是两个阶段。

## 白名单与首次登录

1. 发送 `绑定 游戏名`。群内缺少身份时，Courier 通过 `askForIdentity` 请求 QQBotUtil 提醒用户。按提示完成私聊和群成员关联后，重新发送登记指令。六位数字保留给 QQBotUtil 验证码。
2. 新记录依次保存待补 UUID（`null`）、玩家名、QQBotUtil `user_id`、等级进度、总经验和字段类型标记 `user_id`。旧记录的第三列不作为 UID。首次登记采用用户提交的名字，未独立证明 QQ 用户拥有该 Minecraft 账号。
3. Courier 支持 `online-mode=false`。只有已启用的 PlayerSkinManager 明确判定为在线身份的玩家免私聊确认。离线身份、分类缺失、插件缺失或停用时，玩家都需用登记的 UID 私聊机器人发任意消息，五分钟内可放行一次。
4. 首次成功加入后补写 UUID，后续要求玩家名和 UUID 精确匹配。PlayerSkinManager 已停用预登录存档迁移。UID 变化或 UUID 冲突需人工核验。旧 QQ 标记不参与准入。

旧内置 QQ 管理员、远程控制台、聊天改名、IP 封禁、退群自动撤销白名单、点赞、@ 发送、全群禁言及合并转发均已停用。首次接入前应由管理员复核现有白名单，因为 QQBotUtil README 未提供退群通知。

## 离线验证

使用 Java 21 或更高版本及本地已有 Maven 缓存，运行 `mvn -o package`。测试仅使用合成 JSON 和白名单记录。输出为 `target/Courier-1.0.jar`。