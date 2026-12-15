package companions.client.mixin;
import companions.client.CompanionModel;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import static companions.client.CompanionRenderData.KIND;
import net.minecraft.client.model.animal.allay.AllayModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.AllayRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AllayRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.animal.allay.Allay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AllayRenderer.class)
abstract class AllayAppearanceMixin {
    @Unique private static final Identifier FISH = Identifier.fromNamespaceAndPath("companions", "textures/entity/fish.png");
    @Unique private static final Identifier DRAGON = Identifier.fromNamespaceAndPath("companions", "textures/entity/dragon.png");

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/animal/allay/Allay;Lnet/minecraft/client/renderer/entity/state/AllayRenderState;F)V", at = @At("TAIL"))
    private void companions$extract(Allay allay, AllayRenderState state, float partialTick, CallbackInfo ci) {
        var customName = allay.getCustomName();
        String kind = null;
        if (allay.isNoAi() && customName != null) {
            var marker = customName.getStyle().getInsertion();
            if ("companions.FISH".equals(marker) || "companions.DRAGON".equals(marker)) {
                kind = marker;
            } else if ("小鱼".equals(customName.getString())) {
                kind = "companions.FISH";
            } else if ("小龙".equals(customName.getString())) {
                kind = "companions.DRAGON";
            }
        }
        ((FabricRenderState) state).setData(KIND, kind);
        if (kind != null && state.nameTagAttachment != null) {
            state.nameTagAttachment = state.nameTagAttachment.add(0, .64, 0);
        }
    }

    @Inject(method = "getTextureLocation(Lnet/minecraft/client/renderer/entity/state/AllayRenderState;)Lnet/minecraft/resources/Identifier;", at = @At("HEAD"), cancellable = true)
    private void companions$texture(AllayRenderState state, CallbackInfoReturnable<Identifier> cir) {
        String kind = ((FabricRenderState) state).getData(KIND);
        if (kind != null) cir.setReturnValue("companions.DRAGON".equals(kind) ? DRAGON : FISH);
    }

    @Mixin(LivingEntityRenderer.class)
    abstract static class ModelSelection {
        @Unique private AllayModel companions$fish;
        @Unique private AllayModel companions$dragon;
        @Unique private AllayModel companions$vanilla;

        @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"))
        private void companions$select(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                                        CameraRenderState camera, CallbackInfo ci) {
            if (!((Object) this instanceof AllayRenderer) || !(state instanceof AllayRenderState)) return;
            var access = (RendererModelAccess) this;
            if (companions$vanilla == null) companions$vanilla = (AllayModel) access.companions$getModel();
            String kind = ((FabricRenderState) state).getData(KIND);
            if (kind == null) {
                access.companions$setModel(companions$vanilla);
            } else if ("companions.DRAGON".equals(kind)) {
                if (companions$dragon == null) companions$dragon = new CompanionModel(true);
                access.companions$setModel(companions$dragon);
            } else {
                if (companions$fish == null) companions$fish = new CompanionModel(false);
                access.companions$setModel(companions$fish);
            }
        }
    }
}
