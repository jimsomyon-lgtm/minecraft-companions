package companions;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Persistent施工账本. Only small factual tokens are stored; the owning subsystem
 * validates every block against the live world before it resumes a cleanup or job.
 */
final class WorkSites extends SavedData {
    private static final Codec<WorkSites> CODEC = Codec.unboundedMap(Codec.STRING, Codec.STRING.listOf())
        .xmap(WorkSites::new, WorkSites::snapshot);
    private static final SavedDataType<WorkSites> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("companions", "work_sites"), WorkSites::new, CODEC, null);
    private final Map<String, List<String>> rows = new HashMap<>();

    private WorkSites() {}
    private WorkSites(Map<String, List<String>> saved) {
        saved.forEach((key, value) -> rows.put(key, new ArrayList<>(value)));
    }
    private Map<String, List<String>> snapshot() {
        var out = new HashMap<String, List<String>>();
        rows.forEach((key, value) -> out.put(key, List.copyOf(value)));
        return out;
    }
    static WorkSites of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }
    private static String key(UUID actor, String kind) { return actor + "|" + kind; }
    void store(UUID actor, String kind, List<String> tokens) {
        var value = List.copyOf(tokens);
        if (value.equals(rows.get(key(actor, kind)))) return;
        rows.put(key(actor, kind), new ArrayList<>(value));
        setDirty();
    }
    List<String> load(UUID actor, String kind) {
        return List.copyOf(rows.getOrDefault(key(actor, kind), List.of()));
    }
    void clear(UUID actor, String kind) {
        if (rows.remove(key(actor, kind)) != null) setDirty();
    }
}
