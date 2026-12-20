package sudark.courier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LoginTest {
    @Test
    void firstJoinClaimsOnlyAnEmptyUuid(@TempDir Path dir) throws Exception {
        var file = dir.resolve("allowlist.csv").toFile();
        UUID first = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        AllowList.register(file, "Example", 10001);
        assertEquals("null", FileManager.readCSV(file).getFirst().getFirst());
        assertNotNull(EventListener.completeJoin(file, "Example", first));
        byte[] original = Files.readAllBytes(file.toPath());
        AllowList.register(file, "Example", 10002);
        assertNull(EventListener.completeJoin(file, "Example", other));
        assertNotNull(EventListener.completeJoin(file, "Example", first));
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
    }

    @Test
    void approvalExpiresAndCannotBeReused() {
        var row = List.of("null", "Example", "10001", "0", "0", "user_id");
        AllowList.approve(10001, 1);
        assertFalse(AllowList.consume(row.subList(0, 5), 2));
        assertTrue(AllowList.consume(row, 3));
        assertFalse(AllowList.consume(row, 4));
        AllowList.approve(10001, 5);
        assertFalse(AllowList.consume(row, TimeUnit.MINUTES.toNanos(6)));
    }

    @Test
    void asksOnlyForUnboundGroupIdentity() {
        var frame = QQBotProtocol.parse("""
                {"event":"GROUP_MESSAGE_CREATE","user_id":null,
                 "data":{"group_openid":"example-group","id":"example-id","content":"绑定 Example"}}
                """);
        var message = QQBotProtocol.message(frame);
        var request = QQBotProtocol.askForIdentity("local", message);
        assertEquals("askForIdentity", request.get("action").getAsString());
        assertEquals("example-id", request.get("msg_id").getAsString());
        frame.addProperty("binding_error", "conflict");
        assertFalse(QQBotProtocol.message(frame).unbound());
        frame.remove("binding_error");
        frame.addProperty("user_id", 10001);
        assertEquals(10001L, QQBotProtocol.message(frame).senderId());
    }
}