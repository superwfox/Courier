package sudark.courier;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveredGroupsTest {
    @Test
    void fansOutOncePerGroupAndForgetsTargetsOnReset() {
        var groups = new DiscoveredGroups();
        var sentTo = new ArrayList<QQBotProtocol.Conversation>();
        var groupA = new QQBotProtocol.Conversation("group-A", null);
        var groupB = new QQBotProtocol.Conversation("group-B", null);
        groups.forEach(sentTo::add);
        assertTrue(sentTo.isEmpty());

        groups.observe(groupA);
        groups.observe(new QQBotProtocol.Conversation(null, 10001L));
        groups.observe(groupB);
        groups.observe(groupA);
        groups.forEach(sentTo::add);
        assertEquals(List.of(groupA, groupB), sentTo);

        groups.clear();
        sentTo.clear();
        groups.forEach(sentTo::add);
        assertTrue(sentTo.isEmpty());
    }

    @Test
    void suppressesBindingCommandsWithOrWithoutBotMention() {
        assertTrue(Courier.isBindingCommand("绑定"));
        assertTrue(Courier.isBindingCommand(" <@!bot> 绑定 123456"));
        assertFalse(Courier.isBindingCommand("今天聊聊绑定流程"));
    }
}