package companions;

import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;
import java.util.WeakHashMap;

public record Reaction(int actor, boolean worried) implements CustomPacketPayload {
    public static final Type<Reaction> TYPE = new Type<>(Identifier.fromNamespaceAndPath("companions", "reaction"));
    @Override public Type<Reaction> type() { return TYPE; }
    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(TYPE, StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Reaction::actor, ByteBufCodecs.BOOL, Reaction::worried, Reaction::new));
    }

    private static final WeakHashMap<Allay, Attention> states = new WeakHashMap<>();
    private static final class Attention {
        boolean close;
        int greeted = -300, worried = -300;
        float health = -1;
    }

    static void tick(Allay a, ServerPlayer p) {
        if (p == null || p.level() != a.level() || p.isSpectator()) {
            states.remove(a);
            return;
        }
        var state = states.computeIfAbsent(a, key -> new Attention());
        float health = p.getHealth() + p.getAbsorptionAmount();
        float distance = a.distanceTo(p);
        int now = a.tickCount;
        boolean hurt = state.health >= 0 && health < state.health && distance < 12 && now - state.worried > 25;
        state.health = health;
        if (distance > 4.6f) state.close = false;
        boolean greet = !state.close && distance <= 3.6f && now - state.greeted >= 120 && now - state.worried > 50;
        if (distance <= 3.6f) state.close = true;
        if (!hurt && !greet) return;
        if (hurt) state.worried = now;
        else state.greeted = now;
        var packet = new Reaction(a.getId(), hurt);
        for (var viewer : PlayerLookup.tracking(a)) {
            if (ServerPlayNetworking.canSend(viewer, TYPE)) ServerPlayNetworking.send(viewer, packet);
        }
    }
}
