package companions;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

final class CompanionSave extends SavedData {
    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);
    private static final Codec<CompanionRoster.Entry> ENTRY = RecordCodecBuilder.create(builder -> builder.group(
        UUID_CODEC.fieldOf("entity").forGetter(CompanionRoster.Entry::entity),
        UUID_CODEC.fieldOf("owner").forGetter(CompanionRoster.Entry::owner),
        Codec.STRING.xmap(CompanionRoster.Mode::valueOf, CompanionRoster.Mode::name)
            .fieldOf("mode").forGetter(CompanionRoster.Entry::mode),
        Codec.STRING.fieldOf("dimension").forGetter(CompanionRoster.Entry::dimension),
        Codec.DOUBLE.fieldOf("x").forGetter(CompanionRoster.Entry::x),
        Codec.DOUBLE.fieldOf("y").forGetter(CompanionRoster.Entry::y),
        Codec.DOUBLE.fieldOf("z").forGetter(CompanionRoster.Entry::z)
    ).apply(builder, CompanionRoster.Entry::new));

    private static final Codec<CompanionSave> CODEC = RecordCodecBuilder.create(builder -> builder.group(
        ENTRY.optionalFieldOf("fish").forGetter(save -> Optional.ofNullable(save.find(CompanionRoster.Kind.FISH))),
        ENTRY.optionalFieldOf("dragon").forGetter(save -> Optional.ofNullable(save.find(CompanionRoster.Kind.DRAGON))),
        ENTRY.optionalFieldOf("mimi").forGetter(save -> Optional.ofNullable(save.find(CompanionRoster.Kind.MIMI)))
    ).apply(builder, CompanionSave::new));

    private static final SavedDataType<CompanionSave> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("companions", "roster"), CompanionSave::new, CODEC, null);

    private final CompanionRoster roster = new CompanionRoster();

    private CompanionSave() {}

    private CompanionSave(Optional<CompanionRoster.Entry> fish, Optional<CompanionRoster.Entry> dragon, Optional<CompanionRoster.Entry> mimi) {
        mimi.ifPresent(entry -> roster.register(CompanionRoster.Kind.MIMI, entry));
        fish.ifPresent(entry -> roster.register(CompanionRoster.Kind.FISH, entry));
        dragon.ifPresent(entry -> roster.register(CompanionRoster.Kind.DRAGON, entry));
    }

    static CompanionSave of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    CompanionRoster.Entry find(CompanionRoster.Kind kind) {
        return roster.find(kind);
    }

    boolean register(CompanionRoster.Kind kind, CompanionRoster.Entry entry) {
        return markChanged(roster.register(kind, entry));
    }

    boolean update(CompanionRoster.Kind kind, CompanionRoster.Entry entry) {
        return markChanged(roster.update(kind, entry));
    }

    boolean remove(CompanionRoster.Kind kind, UUID entity) {
        return markChanged(roster.remove(kind, entity));
    }

    private boolean markChanged(boolean changed) {
        if (changed) setDirty();
        return changed;
    }
}
