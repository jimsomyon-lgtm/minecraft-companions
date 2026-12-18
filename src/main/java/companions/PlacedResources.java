package companions;

import com.mojang.serialization.Codec;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.*;

// Per-dimension record of player-placed resources, including decorative ore.
public final class PlacedResources extends SavedData {
    private final Set<Long> placed = new HashSet<>();
    private static final SavedDataType<PlacedResources> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("companions","placed_resources"), PlacedResources::new,
        Codec.LONG.listOf().fieldOf("positions").codec().xmap(PlacedResources::new, s->List.copyOf(s.placed)), null);
    private PlacedResources() {}
    private PlacedResources(List<Long> data) { placed.addAll(data); }
    static PlacedResources of(ServerLevel world) { return world.getDataStorage().computeIfAbsent(TYPE); }
    boolean contains(BlockPos pos) { return placed.contains(pos.asLong()); }
    public static void mark(ServerLevel world, BlockPos pos, BlockState state) {
        if (state.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE))Bench.playerPlaced(world,pos);
        if (state.is(net.minecraft.world.level.block.Blocks.SAND)||state.is(net.minecraft.world.level.block.Blocks.STONE)||state.is(net.minecraft.world.level.block.Blocks.DEEPSLATE)||state.is(net.minecraft.world.level.block.Blocks.DIRT)||state.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)||state.is(BlockTags.LOGS) || state.is(BlockTags.ORES)) {
            var data=of(world);
            if(data.placed.add(pos.asLong()))data.setDirty();
        }
    }
}




