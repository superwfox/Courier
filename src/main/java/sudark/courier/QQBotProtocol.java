package sudark.courier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

final class QQBotProtocol {
    private QQBotProtocol() {}

    record Conversation(String groupOpenId, Long userId, String userOpenId) {
        Conversation(String groupOpenId, Long userId) {
            this(groupOpenId, userId, null);
        }

        Conversation {
            int destinations = (groupOpenId == null ? 0 : 1) + (userId == null ? 0 : 1) + (userOpenId == null ? 0 : 1);
            if (destinations != 1
                    || (groupOpenId != null && !isOpenId(groupOpenId))
                    || (userId != null && userId <= 0)
                    || (userOpenId != null && !isOpenId(userOpenId))) {
                throw new IllegalArgumentException("Invalid conversation");
            }
        }

        boolean group() {
            return groupOpenId != null;
        }
    }

    record Message(Conversation conversation, String id, String content, Long senderId, boolean unbound, boolean groupAt,
                   Long mentionedId, boolean unresolvedMention) {}

    static JsonObject askForIdentity(String id, Message message) {
        if (!message.conversation().group() || !message.unbound()) throw new IllegalArgumentException();
        JsonObject frame = request(id, "askForIdentity");
        frame.addProperty("group_openid", message.conversation().groupOpenId());
        frame.addProperty("msg_id", message.id());
        return frame;
    }

    static boolean isOpenId(String value) {
        return value != null && value.matches("[A-Za-z0-9_+/=%-]+") && !value.matches("[0-9]+");
    }

    static JsonObject request(String id, String action) {
        JsonObject frame = new JsonObject();
        frame.addProperty("id", id);
        frame.addProperty("action", action);
        return frame;
    }

    static JsonObject send(String id, Conversation target, Message reply, int sequence, String text, String image) {
        JsonObject frame = request(id, "send");
        frame.addProperty("scene", target.group() ? "group" : "private");
        if (target.group()) frame.addProperty("group_openid", target.groupOpenId());
        else if (target.userOpenId() != null) frame.addProperty("user_openid", target.userOpenId());
        else frame.addProperty("user_id", target.userId());
        if (reply != null) {
            if (!target.equals(reply.conversation()) || reply.id().isBlank() || sequence < 1) {
                throw new IllegalArgumentException("Invalid reply context");
            }
            frame.addProperty("msg_id", reply.id());
            frame.addProperty("msg_seq", sequence);
        }
        frame.addProperty("type", image != null ? "image" : reply != null ? "reply" : "text");
        if (text != null) frame.addProperty("content", text);
        if (image != null) frame.addProperty("file_data", image);
        return frame;
    }

    static JsonObject parse(String text) {
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException ignored) {
            return new JsonObject();
        }
    }

    static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    static boolean isTrue(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }

    static Message message(JsonObject frame) {
        String event = string(frame, "event");
        boolean group = event.equals("GROUP_MESSAGE_CREATE") || event.equals("GROUP_AT_MESSAGE_CREATE");
        if (!group && !event.equals("C2C_MESSAGE_CREATE")) return null;
        if (!(frame.get("data") instanceof JsonObject data)) return null;
        String id = string(data, "id");
        if (id.isBlank()) return null;

        Conversation conversation;
        if (group) {
            String target = string(data, "group_openid");
            if (!isOpenId(target)) return null;
            conversation = new Conversation(target, null);
        } else {
            JsonElement error = frame.get("binding_error");
            if (error != null && !error.isJsonNull()) return null;
            String userOpenId = string(frame, "user_openid");
            if (isOpenId(userOpenId)) {
                conversation = new Conversation(null, null, userOpenId);
            } else {
                Long userId = userId(frame.get("user_id"));
                if (userId == null) return null;
                conversation = new Conversation(null, userId);
            }
        }
        boolean error = frame.has("binding_error") && !frame.get("binding_error").isJsonNull();
        JsonElement uid = frame.get("user_id");
        return new Message(conversation, id, string(data, "content"), error ? null : userId(uid),
                !error && uid != null && uid.isJsonNull(), event.equals("GROUP_AT_MESSAGE_CREATE"),
                group ? userId(frame.get("mentioned_user_id")) : null,
                group && isTrue(frame, "unresolved_mention"));
    }

    private static Long userId(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return null;
        String number = value.getAsString();
        if (!number.matches("[1-9][0-9]*")) return null;
        try {
            return Long.valueOf(number);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
