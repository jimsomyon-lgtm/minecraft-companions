package companions.client.mixin;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntityRenderer.class)
interface RendererModelAccess {
    @Accessor("model") EntityModel<?> companions$getModel();
    @Accessor("model") void companions$setModel(EntityModel<?> model);
}
