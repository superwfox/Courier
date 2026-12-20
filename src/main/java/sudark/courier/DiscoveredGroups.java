package sudark.courier;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;

final class DiscoveredGroups {
    private final Set<QQBotProtocol.Conversation> groups = new CopyOnWriteArraySet<>();

    void observe(QQBotProtocol.Conversation conversation) {
        if (conversation.group()) groups.add(conversation);
    }

    void forEach(Consumer<QQBotProtocol.Conversation> send) {
        groups.forEach(send);
    }

    void clear() {
        groups.clear();
    }
}