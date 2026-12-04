package dev.evidence.ai;

import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

import static dev.evidence.ai.Domain.*;

@Service
public class ConversationManager {
    private final DocumentStore store;
    private final TokenBudget tokens;
    private final Object[] locks = new Object[64];

    public ConversationManager(DocumentStore s, TokenBudget t) {
        store = s;
        tokens = t;
        Arrays.setAll(locks, i -> new Object());
    }

    public Object lock(String actor, String session) {
        return locks[Math.floorMod(Objects.hash(actor, session), locks.length)];
    }

    public DocumentStore.Versioned<Session> load(String id, String actor) {
        if (id == null || id.isBlank()) {
            String key = "SESSION-" + UUID.randomUUID();
            Session s = new Session(key, actor, "", List.of(), Intent.FAQ, "", Instant.now());
            store.create("session", key, actor, s);
            return store.get("session", key, Session.class).orElseThrow();
        }
        var existing = store.get("session", id, Session.class).orElseThrow(() -> new ApiException(404, "SESSION_NOT_FOUND", "会话不存在"));
        if (!existing.owner().equals(actor)) throw new ApiException(404, "SESSION_NOT_FOUND", "会话不存在");
        return existing;
    }

    public void append(DocumentStore.Versioned<Session> version, String user, String answer, Intent intent, String order) {
        var old = version.value();
        List<Message> history = new ArrayList<>(old.messages());
        history.add(new Message("user", tokens.clip(user, 1600), Instant.now()));
        history.add(new Message("assistant", tokens.clip(answer, 1600), Instant.now()));
        String summary = old.summary();
        while (history.size() > 8 || history.stream().mapToInt(m -> tokens.estimate(m.content())).sum() > 3200) {
            if (history.size() <= 2) break;
            var message = history.remove(0);
            // Extractive digest, no generated facts. Keep recent compressed history with an explicit role.
            summary = summary + "\n" + message.role() + ": " + tokens.clip(message.content(), 180);
            while (tokens.estimate(summary) > 1000)
                summary = summary.substring(summary.offsetByCodePoints(0, Math.min(50, summary.codePointCount(0, summary.length()))));
        }
        Session next = new Session(old.sessionId(), old.userId(), summary, List.copyOf(history), intent, order, Instant.now());
        if (!store.compareAndSet("session", old.sessionId(), version.revision(), next))
            throw new ApiException(409, "SESSION_CONFLICT", "会话发生并发修改，请重试");
    }

    public List<Session> list(String actor) {
        return store.list("session", actor, Session.class, 30);
    }
}
