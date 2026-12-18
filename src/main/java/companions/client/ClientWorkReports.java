package companions.client;

import companions.WorkReport;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Last server-authored work state received for each companion entity. */
public final class ClientWorkReports {
    public record View(String task, String status, int tone) {}
    private static final Map<Integer, View> views = new ConcurrentHashMap<>();
    private ClientWorkReports() {}

    static void accept(WorkReport report) {
        views.put(report.actor(), new View(report.task(), report.status(), report.tone()));
    }

    public static View get(int actorId) {
        return views.getOrDefault(actorId, new View("跟随", "待命中", 0));
    }
}
