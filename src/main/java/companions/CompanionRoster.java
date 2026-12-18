package companions;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

final class CompanionRoster {
    enum Kind { FISH, DRAGON, MIMI }
    enum Mode { FOLLOW, STAY }

    record Entry(UUID entity, UUID owner, Mode mode,
                 String dimension, double x, double y, double z) {}

    private final Map<Kind, Entry> entries = new EnumMap<>(Kind.class);

    Entry find(Kind kind) {
        return entries.get(kind);
    }

    boolean register(Kind kind, Entry entry) {
        return entries.putIfAbsent(kind, entry) == null;
    }

    boolean update(Kind kind, Entry entry) {
        Entry current = entries.get(kind);
        if (current == null || !current.entity().equals(entry.entity())) {
            return false;
        }
        entries.put(kind, entry);
        return true;
    }

    boolean remove(Kind kind, UUID entity) {
        Entry current = entries.get(kind);
        return current != null && current.entity().equals(entity)
            && entries.remove(kind, current);
    }
}
