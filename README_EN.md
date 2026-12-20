# Courier

Paper 1.21 plugin for a local QQBotUtil service. Courier connects to `ws://127.0.0.1:3001/` and authenticates with the QQBotUtil `ws_token` from `COURIER_QQBOT_WS_TOKEN`. QQ Open Platform credentials belong in QQBotUtil.

Courier relays group messages and sends game chat prefixed with `#` to every group discovered from events since startup. Discovery is in memory and resets on restart. Both group and private conversations can use `cf` and `查服`. The private reply exposes only the player count. Group replies can include server status and an online player image. Replies carry the original conversation and message ID.

After linking their QQ identities through QQBotUtil, players send `绑定 GameName` to register. A new entry records the submitted name and user_id. Courier fills the UUID on first join and requires an exact match thereafter. Registration does not independently verify Minecraft account ownership. Courier supports `online-mode=false`. Only an explicit online classification from an enabled PlayerSkinManager exempts a player from private confirmation. All other players, including those without a classification, must message the bot from their registered UID within five minutes before login. Each approval is single-use. Automatic pre-login save migration is disabled.

Build and run the synthetic tests with `mvn -o package` using an existing Maven cache. See the [Chinese README](README.md) for the full migration restrictions.