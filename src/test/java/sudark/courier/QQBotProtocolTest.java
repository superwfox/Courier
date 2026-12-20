package sudark.courier;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class QQBotProtocolTest {
    @Test
    void acceptsFirstEventImmediatelyAfterOpen() {
        var received = new ArrayList<QQBotProtocol.Message>();
        var connection = new QQBotConnection(received::add, Logger.getAnonymousLogger());
        assertEquals("ws://127.0.0.1:3001/", connection.getURI().toString());

        connection.onOpen(null);
        connection.onMessage("""
                {"event":"GROUP_MESSAGE_CREATE","data":{"id":"first","group_openid":"group-A",
                 "author":{"member_openid":"member-A"},"content":"cf"}}
                """);

        assertEquals(1, received.size());
        assertEquals("cf", received.get(0).content());
    }

    @Test
    void repliesToGroupWithTextAndImageInOrder() {
        for (String event : List.of("GROUP_MESSAGE_CREATE", "GROUP_AT_MESSAGE_CREATE")) {
            var message = QQBotProtocol.message(QQBotProtocol.parse("""
                    {"event":"%s","user_openid":"unrelated-user","data":{"id":"group-message",
                    "group_openid":"group-A","author":{"member_openid":"member-A"},"content":"cf"}}
                    """.formatted(event)));
            assertNotNull(message);
            assertEquals("cf", message.content());
            var text = QQBotProtocol.send("req-1", message.conversation(), message, 1, "online", null);
            var image = QQBotProtocol.send("req-2", message.conversation(), message, 2, null, "aW1hZ2U=");
            assertEquals("group-A", image.get("group_openid").getAsString());
            assertEquals("group-message", image.get("msg_id").getAsString());
            assertEquals(1, text.get("msg_seq").getAsInt());
            assertEquals(2, image.get("msg_seq").getAsInt());
            assertEquals("image", image.get("type").getAsString());
            assertEquals("aW1hZ2U=", image.get("file_data").getAsString());
            assertFalse(image.has("user_openid"));
            assertFalse(image.has("user_id"));
            assertThrows(IllegalArgumentException.class, () -> QQBotProtocol.send("wrong",
                    new QQBotProtocol.Conversation(null, 10001L), message, 1, "online", null));
        }
    }

    @Test
    void usesPrivateAuthorAndOmitsContextForProactiveSends() {
        var message = QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"C2C_MESSAGE_CREATE","user_id":10001,"data":{"id":"private-message",
                "author":{"user_openid":"private-A"},"content":"查服"}}
                """));
        assertNotNull(message);
        var reply = QQBotProtocol.send("req", message.conversation(), message, 1, "online", null);
        assertEquals("private", reply.get("scene").getAsString());
        assertEquals(10001L, reply.get("user_id").getAsLong());
        assertTrue(reply.getAsJsonPrimitive("user_id").isNumber());
        assertEquals("reply", reply.get("type").getAsString());
        assertFalse(reply.has("user_openid"));
        assertEquals("private-message", reply.get("msg_id").getAsString());
        var proactive = QQBotProtocol.send("req", new QQBotProtocol.Conversation("group-A", null),
                null, 0, "chat", null);
        assertFalse(proactive.has("msg_id"));
        assertFalse(proactive.has("msg_seq"));
    }

    @Test
    void rejectsLegacyIdsAndMalformedFrames() {
        assertThrows(IllegalArgumentException.class, () -> new QQBotProtocol.Conversation("12345", null));
        assertNull(QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"C2C_MESSAGE_CREATE","data":{"id":"msg",
                "author":{"user_openid":"12345"},"content":"cf"}}
                """)));
        assertNull(QQBotProtocol.message(QQBotProtocol.parse("[]")));
        assertNull(QQBotProtocol.message(QQBotProtocol.parse("{")));
        assertFalse(QQBotProtocol.isTrue(QQBotProtocol.parse("{\"ok\":\"true\"}"), "ok"));
    }

    @Test
    void requiresExactUniquePlayerBinding() {
        UUID uuid = UUID.fromString("11111111-1111-4111-8111-111111111111");
        var legacy = List.of(uuid.toString(), "Example", "12345", "2.50");
        assertSame(legacy, EventListener.findPlayer(List.of(legacy), "Example", uuid));
        assertNull(EventListener.findPlayer(List.of(legacy), "Other", uuid));
        assertNull(EventListener.findPlayer(List.of(legacy), "Example", UUID.randomUUID()));
        assertNull(EventListener.findPlayer(List.of(legacy, legacy), "Example", uuid));
        assertNull(EventListener.findPlayer(List.of(List.of(uuid.toString(), "Example", "12345", "NaN")),
                "Example", uuid));
    }

    @Test
    void usesCurrentEventUidWithoutKeepingPreviousIdentity() {
        String event = """
                {"event":"C2C_MESSAGE_CREATE","user_id":%s,"data":{"id":"msg",
                 "author":{"id":"private-fallback"},"content":"cf"}}
                """;
        var before = QQBotProtocol.message(QQBotProtocol.parse(event.formatted("10004")));
        var after = QQBotProtocol.message(QQBotProtocol.parse(event.formatted("10003")));
        assertNotNull(before);
        assertNotNull(after);
        assertEquals(10003L, QQBotProtocol.send("reply", after.conversation(), after, 1, "online", null)
                .get("user_id").getAsLong());
        assertThrows(IllegalArgumentException.class, () -> QQBotProtocol.send("stale", before.conversation(),
                after, 1, "online", null));
        for (String invalid : List.of("\"10003\"", "10003.5", "0", "9223372036854775808", "null")) {
            assertNull(QQBotProtocol.message(QQBotProtocol.parse(event.formatted(invalid))));
        }
    }

    @Test
    void keepsGroupRoutingIndependentOfIdentityAndSkipsUnresolvedPrivateReply() {
        assertNull(QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"C2C_MESSAGE_CREATE","user_id":10001,"binding_error":"synthetic conflict",
                 "data":{"id":"msg","author":{"user_openid":"private-A"},"content":"cf"}}
                """)));
        var group = QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"GROUP_AT_MESSAGE_CREATE","binding_error":"synthetic conflict",
                 "data":{"id":"msg","group_openid":"group-A","author":{"id":"member-A"},"content":"hello"}}
                """));
        assertNotNull(group);
        var reply = QQBotProtocol.send("group", group.conversation(), group, 1, "online", null);
        assertEquals("group-A", reply.get("group_openid").getAsString());
        assertFalse(reply.has("user_id"));
    }

    @Test
    void treatsThirdWhitelistColumnAsOpaqueCompatibilityData() {
        UUID uuid = UUID.fromString("11111111-1111-4111-8111-111111111111");
        for (String legacyField : List.of("12345", "", "legacy-placeholder")) {
            var row = List.of(uuid.toString(), "Example", legacyField, "2.50", "18");
            assertSame(row, EventListener.findPlayer(List.of(row), "Example", uuid));
        }
    }

    @Test
    void repliesToUnboundPrivateConversationByTopLevelOpenId() {
        var message = QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"C2C_MESSAGE_CREATE","user_id":null,"user_openid":"private-A",
                 "data":{"id":"private-message","author":{"user_openid":"other-id"},"content":"cf"}}
                """));
        assertNotNull(message);
        var reply = QQBotProtocol.send("req", message.conversation(), message, 1, "online", null);
        assertEquals("private-A", reply.get("user_openid").getAsString());
        assertEquals("private-message", reply.get("msg_id").getAsString());
        assertFalse(reply.has("user_id"));
        assertThrows(IllegalArgumentException.class,
                () -> new QQBotProtocol.Conversation(null, 10001L, "private-A"));
        assertNull(QQBotProtocol.message(QQBotProtocol.parse("""
                {"event":"C2C_MESSAGE_CREATE","user_id":null,"user_openid":"private-A",
                 "binding_error":"synthetic conflict","data":{"id":"private-message","content":"cf"}}
                """)));
    }
}
