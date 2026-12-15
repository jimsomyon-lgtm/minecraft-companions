package companions.client;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;

public final class CompanionRenderData {
    public static final RenderStateDataKey<String> KIND = RenderStateDataKey.create();
    private CompanionRenderData() {}
}
