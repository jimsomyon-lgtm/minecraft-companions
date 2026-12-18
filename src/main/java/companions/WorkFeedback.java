package companions;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;

/**
 * Per-companion work status and rate-limited explanations.
 *
 * Status is presentation only: reporting a reason never changes whether work succeeds.
 * Notices are limited per actor and per reason, so three stuck sisters do not flood chat.
 */
final class WorkFeedback {
    static final int NOTICE_COOLDOWN = 400; // ticks between repeats of the same reason for the same companion
    static final int WARNING_HOLD = 60; // keep a failure readable in the V menu while the companion retries
    static final int TONE_IDLE = 0, TONE_WORKING = 1, TONE_WARNING = 2;
    private static final int HEARTBEAT = 40;
    private static final WeakHashMap<Allay, State> states = new WeakHashMap<>();

    private static final class State {
        String task = "跟随";
        String detail = "待命中";
        int tone = TONE_IDLE;
        String reason = "";
        int reasonAt = -1000;
        int holdUntil = -1;
        int version = 1;
        int sentVersion = 0;
        int sentAt = -HEARTBEAT;
        int orderedAt = -1000;
        final Map<String, Integer> notices = new HashMap<>();
    }

    private WorkFeedback() {}

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(WorkReport.TYPE, WorkReport.CODEC);
    }

    private static State state(Allay a) {
        return states.computeIfAbsent(a, ignored -> new State());
    }

    static void begin(Allay a, String task) {
        var s = state(a);
        if (s.task.equals(task)) return;
        s.task = task;
        s.detail = "准备中";
        s.tone = TONE_IDLE;
        s.reason = "";
        s.reasonAt = -1000;
        s.holdUntil = -1;
        s.version++;
    }

    static void work(Allay a, String detail) {
        var s = state(a);
        if (s.tone == TONE_WARNING && a.tickCount < s.holdUntil) return;
        set(a, s.task, detail, TONE_WORKING);
    }

    static void idle(Allay a, String task, String detail) {
        set(a, task, detail, TONE_IDLE);
    }

    /** Keep an actionable warning visible in the V menu without repeating it in chat. */
    static void quietly(Allay a, String detail) {
        var s = state(a);
        set(a, s.task, detail, TONE_WARNING);
        s.reason = "";
        s.reasonAt = -1000;
        s.holdUntil = -1;
    }

    static void notice(Allay a, String detail) {
        set(a, state(a).task, detail, TONE_WARNING);
    }

    static boolean hasActiveNotice(Allay a) {
        var s = state(a);
        return s.tone == TONE_WARNING && !s.reason.isEmpty();
    }

    /** An explicit order may remind about a silent HAND problem once, without periodic spam. */
    static void ordered(Allay a) {
        state(a).orderedAt = a.tickCount;
    }

    static boolean justOrdered(Allay a) {
        return a.tickCount - state(a).orderedAt <= 5;
    }

    private static void set(Allay a, String task, String detail, int tone) {
        var s = state(a);
        if (tone != TONE_WARNING) { s.reason = ""; s.reasonAt = -1000; }
        if (tone != TONE_WARNING) s.holdUntil = -1;
        if (s.task.equals(task) && s.detail.equals(detail) && s.tone == tone) return;
        s.task = task;
        s.detail = detail;
        s.tone = tone;
        s.version++;
    }

    /** Record why the current job cannot proceed and tell its owner, at most once per cooldown. */
    static void notice(ServerPlayer p, Allay a, String code, String detail) {
        var s = state(a);
        set(a, s.task, detail, TONE_WARNING);
        int now = a.tickCount;
        s.reason = code;
        s.reasonAt = now;
        s.holdUntil = now + WARNING_HOLD;
        Integer last = s.notices.get(code);
        if (last != null && now - last < NOTICE_COOLDOWN) return;
        s.notices.put(code, now);
        if (p != null && p.level() == a.level()) {
            p.sendSystemMessage(Component.literal(a.getName().getString() + "：" + detail));
        }
    }

    static boolean recentWarning(Allay a, int ticks) {
        var s = state(a);
        return !s.reason.isEmpty() && a.tickCount - s.reasonAt < ticks;
    }

    /** Send current task/status to the owner's client for V menu and a quiet action-bar update. */
    static void tick(Allay a, ServerPlayer p) {
        if (p == null || p.level() != a.level() || p.isSpectator()) return;
        var s = state(a);
        boolean changed = s.sentVersion != s.version;
        if (!changed && a.tickCount - s.sentAt < HEARTBEAT) return;
        if (!ServerPlayNetworking.canSend(p, WorkReport.TYPE)) return;
        ServerPlayNetworking.send(p, new WorkReport(a.getId(), s.task, s.detail, s.tone));
        s.sentVersion = s.version;
        s.sentAt = a.tickCount;
        if (changed && s.tone != TONE_WARNING) {
            p.sendOverlayMessage(Component.literal(a.getName().getString() + " · " + s.task + "：" + s.detail));
        }
    }
}
