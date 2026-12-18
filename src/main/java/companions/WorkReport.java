package companions;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server-authored work state for the companion's V menu. This is display only. */
public record WorkReport(int actor, String task, String status, int tone) implements CustomPacketPayload {
    public static final Type<WorkReport> TYPE = new Type<>(Identifier.fromNamespaceAndPath("companions", "work_report"));
    public static final StreamCodec<io.netty.buffer.ByteBuf, WorkReport> CODEC = StreamCodec.composite(
        net.minecraft.network.codec.ByteBufCodecs.VAR_INT, WorkReport::actor,
        net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8, WorkReport::task,
        net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8, WorkReport::status,
        net.minecraft.network.codec.ByteBufCodecs.VAR_INT, WorkReport::tone,
        WorkReport::new);

    @Override public Type<WorkReport> type() { return TYPE; }
}
