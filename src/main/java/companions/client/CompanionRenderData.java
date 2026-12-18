package companions.client;

import java.util.WeakHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.world.entity.animal.allay.Allay;

public final class CompanionRenderData {
    public static final RenderStateDataKey<String> KIND = RenderStateDataKey.create();
    public static final RenderStateDataKey<Motion> MOTION = RenderStateDataKey.create();
    public record Motion(float stride, float movement, float run, float jump, float sit, float greet, float worry, float swim, float crouch, boolean holding, boolean blocking, boolean drawing, float swing) {}
    private static final WeakHashMap<Allay, Gait> GAITS = new WeakHashMap<>();

    // Follow uses move() with zero velocity. Sample interpolated displacement per client tick.
    private static final class Gait {
        int tick = -1;
        float speed;
        float stride;
        float phaseStep;
        int lift = -100;
        int greet = -300, worry = -300;
        float crouch, previousCrouch;
        float sit, previousSit, swim, previousSwim;
    }

    static void react(Allay a, boolean worried) {
        var gait = GAITS.computeIfAbsent(a, ignored -> new Gait());
        if (worried) {
            gait.worry = a.tickCount;
            gait.greet = -300;
        } else gait.greet = a.tickCount;
    }

    public static Motion sample(Allay entity, float partial) {
        var gait = GAITS.computeIfAbsent(entity, ignored -> new Gait());
        int now = entity.tickCount;
        if (now != gait.tick) {
            boolean seated = entity.getPose() == net.minecraft.world.entity.Pose.SITTING;
            gait.previousCrouch = gait.crouch;
            gait.crouch = Math.clamp(gait.crouch+(entity.isShiftKeyDown() ? .23f : -.20f),0f,1f);
            gait.previousSwim = gait.swim;
            gait.swim = Math.clamp(gait.swim + (entity.isInWater() ? .20f : -.16f), 0f, 1f);
            gait.previousSit = gait.sit;
            gait.sit = Math.clamp(gait.sit + (seated ? .08f : -.12f), 0f, 1f);
            double dx = entity.getX() - entity.xo;
            double dz = entity.getZ() - entity.zo;
            double dy = entity.getY() - entity.yo;
            double distance = Math.hypot(dx, dz);
            if (distance > .9 || Math.abs(dy) > .9 || now - gait.tick > 5) {
                gait.speed = 0;
                gait.phaseStep = 0;
                gait.lift = -100;
            } else {
                // A short release keeps feet from cycling in place after a stop.
                float response = distance < .005 ? .65f : .42f;
                gait.speed += response * ((float) distance - gait.speed);
                if (dy > .065 && now - gait.lift >= 11) gait.lift = now;
            }
            gait.stride = (gait.stride + gait.phaseStep) % 1;
            // Player cadence at walking speed, with longer strides when sprinting.
            gait.phaseStep = Math.min(.112f, gait.speed * (4f * .6662f / (2f * (float)Math.PI)));
            gait.tick = now;
        }
        float move = Math.clamp((gait.speed - .008f) / .065f, 0f, 1f);
        float run = Math.clamp((gait.speed - .18f) / .13f, 0f, 1f);
        float jump = (now - gait.lift + partial) * .09f;
        float phase = gait.stride + partial * gait.phaseStep;
        // Slow near both foot plants, preserving a continuous, monotone swing.
        double beat = 4 * Math.PI * phase;
        float stride = phase - (float)(.42 * Math.sin(beat) / (4 * Math.PI));
        float sit = gait.previousSit + (gait.sit - gait.previousSit) * partial;
        sit = sit * sit * (3 - 2 * sit);
        return new Motion(stride % 1, move, run, jump, sit, now - gait.greet + partial, now - gait.worry + partial,
                gait.previousSwim + (gait.swim - gait.previousSwim)*partial,
                gait.previousCrouch+(gait.crouch-gait.previousCrouch)*partial, !entity.getMainHandItem().isEmpty(), entity.isBlocking(), entity.isUsingItem()&&entity.getUseItem().is(net.minecraft.world.item.Items.BOW), entity.getSwingAnimation(partial));
    }
    private CompanionRenderData() {}
}
