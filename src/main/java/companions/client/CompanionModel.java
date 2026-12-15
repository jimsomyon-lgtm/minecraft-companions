package companions.client;

import net.minecraft.client.model.animal.allay.AllayModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.entity.state.AllayRenderState;

public final class CompanionModel extends AllayModel {
    public CompanionModel(boolean dragon) {
        super(layer(dragon).bakeRoot());
    }

    private static CubeListBuilder cube(int u, int v, float x, float y, float z, int w, int h, int d) {
        return CubeListBuilder.create().texOffs(u, v).addBox(x, y, z, w, h, d);
    }

    private static LayerDefinition layer(boolean dragon) {
        var mesh = new MeshDefinition();
        var root = mesh.getRoot().addOrReplaceChild("root", CubeListBuilder.create(), PartPose.offset(0, 24, 0));
        var head = root.addOrReplaceChild("head", cube(0, 0, -3, -6, -3, 6, 6, 6), PartPose.offset(0, -6, 0));
        head.addOrReplaceChild("hair", cube(24, 0, -3.5f, -6.7f, -3.5f, 7, 2, 7)
            .texOffs(0, 44).addBox(-3, -5, 2, 6, dragon ? 9 : 5, 2), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            head.addOrReplaceChild("lock" + side, cube(18, 44, -0.5f, 0, -1, 1, dragon ? 7 : 4, 2),
                PartPose.offset(side * 3, -4.8f, -1.8f));
            head.addOrReplaceChild("crest" + side, dragon ? cube(32, 24, -0.75f, -3, -0.75f, 2, 3, 2)
                : cube(40, 24, -1.5f, -1, -0.5f, 3, 2, 1),
                PartPose.offsetAndRotation(side * (dragon ? 2.2f : 3.8f), dragon ? -5.8f : -3.1f, 0, 0, 0, side * .24f));
        }

        var body = root.addOrReplaceChild("body", cube(0, 16, -2, 0, -1.5f, 4, 4, 3)
            .texOffs(24, 14).addBox(-2.5f, 3, -2, 5, 2, 4), PartPose.offset(0, -6, 0));
        body.addOrReplaceChild("right_arm", cube(16, 16, -1.5f, 0, -1, 2, 4, 2),
            PartPose.offsetAndRotation(-2.1f, .1f, 0, 0, 0, .13f));
        body.addOrReplaceChild("left_arm", cube(16, 16, -.5f, 0, -1, 2, 4, 2),
            PartPose.offsetAndRotation(2.1f, .1f, 0, 0, 0, -.13f));
        body.addOrReplaceChild("boots", cube(24, 26, -1.9f, 5, -1, 2, 2, 2)
            .texOffs(24, 26).addBox(.15f, 5, -1, 2, 2, 2), PartPose.ZERO);
        var tail = body.addOrReplaceChild("tail", cube(0, 30, -1, -1, 0, 2, 2, 4),
            PartPose.offsetAndRotation(0, 4, 1, -.38f, 0, 0));
        tail.addOrReplaceChild("tip", dragon ? cube(14, 30, -.5f, -.5f, 0, 1, 1, 3)
            : cube(14, 30, -2.5f, -1f, 0, 5, 1, 2), PartPose.offsetAndRotation(0, 0, 3.5f, .30f, 0, 0));
        body.addOrReplaceChild("right_wing", CubeListBuilder.create(), PartPose.ZERO);
        body.addOrReplaceChild("left_wing", CubeListBuilder.create(), PartPose.ZERO);
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(AllayRenderState state) {
        resetPose();
        float phase = state.ageInTicks * .15f;
        root().y += (float) Math.sin(phase) * .28f;
        var head = root().getChild("head");
        head.xRot = Math.clamp(state.xRot * ((float) Math.PI / 180), -.3f, .3f);
        head.yRot = Math.clamp(state.yRot * ((float) Math.PI / 180), -.5f, .5f);
        var body = root().getChild("body");
        body.getChild("tail").yRot = (float) Math.sin(phase * 1.5f) * .24f;
        body.getChild("left_arm").xRot = (float) Math.sin(phase) * .10f;
        body.getChild("right_arm").xRot = (float) -Math.sin(phase) * .10f;
    }
}
