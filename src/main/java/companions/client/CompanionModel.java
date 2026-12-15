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
        var head = root.addOrReplaceChild("head", cube(0, 90, -4, -8, -4, 8, 8, 8), PartPose.offset(0, -6, 0));
        head.addOrReplaceChild("hair", cube(34, 90, -4.5f, -8.7f, -4.5f, 9, 3, 9)
            .texOffs(0, 44).addBox(-3, -6, 3, 6, dragon ? 12 : 8, 2), PartPose.ZERO);
        for (int side : new int[]{-1, 1}) {
            head.addOrReplaceChild("lock" + side, cube(18, 44, -0.5f, 0, -1, 1, dragon ? 9 : 6, 2),
                PartPose.offset(side * 3.6f, -5.7f, -3.5f));
            head.addOrReplaceChild("crest" + side, dragon ? cube(32, 24, -0.75f, -3, -0.75f, 2, 4, 2)
                : cube(40, 24, -2.5f, -1, -0.5f, 5, 2, 1),
                PartPose.offsetAndRotation(side * (dragon ? 2.8f : 5.1f), dragon ? -7.5f : -3.8f, 0, 0, 0, side * .24f));
        }

        for (int side : new int[]{-1, 1}) {
            if (dragon) {
                var base = head.addOrReplaceChild("hornRidge" + side, cube(0, 62, -1, -3, -1, 2, 3, 2),
                    PartPose.offsetAndRotation(side * 3.5f, -9.6f, -.25f, .23f, 0, side * .35f));
                base.addOrReplaceChild("point", cube(10, 62, -.5f, -2, -.5f, 1, 2, 1),
                    PartPose.offsetAndRotation(0, -2.7f, 0, .27f, 0, side * .20f));
            } else {
                head.addOrReplaceChild("finRim" + side, cube(18, 62, -2, -.5f, -.5f, 4, 1, 1),
                    PartPose.offsetAndRotation(side * 5.35f, -3.0f, 0, 0, 0, side * -.24f));
            }
        }
        if (!dragon) {
            head.addOrReplaceChild("bun", cube(30, 62, -2, -2, -2, 4, 4, 4),
                PartPose.offset(-2.3f, -8.4f, 3.5f));
        }
        head.addOrReplaceChild("ornament", cube(48, 62, -1, -1, -.5f, 2, 2, 1)
            .texOffs(56, 62).addBox(-.5f, .7f, -.3f, 1, 2, 1),
            PartPose.offsetAndRotation(-3.55f, -6.35f, -4.55f, 0, -.25f, -.18f));
        var cowlick = head.addOrReplaceChild("cowlick", cube(64, 62, -.5f, -2.5f, -.5f, 1, 3, 1),
            PartPose.offsetAndRotation(-.15f, -8.4f, -.65f, -.35f, 0, .55f));
        cowlick.addOrReplaceChild("tip", cube(64, 62, -.5f, -1.5f, -.5f, 1, 2, 1),
            PartPose.offsetAndRotation(0, -2.1f, 0, .25f, 0, .65f));

        head.addOrReplaceChild("fringe", cube(76, 90, -1.5f, 0, -.5f, 3, 3, 1),
            PartPose.offsetAndRotation(0, -7.2f, -4.2f, 0, 0, dragon ? -.30f : .36f));
        head.addOrReplaceChild("sideFringe", cube(86, 90, -1, 0, -.5f, 2, 4, 1),
            PartPose.offsetAndRotation(2.55f, -7.35f, -4.1f, 0, 0, -.24f));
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
        var curve = tail.addOrReplaceChild("curve", cube(0, 76, -1, -1, 0, 2, 2, 4),
            PartPose.offsetAndRotation(0, 0, 3.1f, .53f, dragon ? .32f : -.13f, 0));
        var tip = curve.addOrReplaceChild("tip", cube(14, 76, -.5f, -.5f, 0, 1, 1, 3),
            PartPose.offsetAndRotation(0, 0, 3.2f, .60f, 0, 0));
        if (!dragon) {
            for (int side : new int[]{-1, 1}) {
                var fin = tip.addOrReplaceChild("fin" + side, cube(25, 76, -1, -.5f, 0, 2, 1, 4),
                    PartPose.offsetAndRotation(0, 0, 2, .14f, side * .68f, 0));
                fin.addOrReplaceChild("end", cube(39, 76, -.5f, -.5f, 0, 1, 1, 2),
                    PartPose.offsetAndRotation(0, 0, 3.4f, -.17f, side * -.20f, 0));
            }
        }
        body.addOrReplaceChild("right_wing", CubeListBuilder.create(), PartPose.ZERO);
        body.addOrReplaceChild("left_wing", CubeListBuilder.create(), PartPose.ZERO);
        return LayerDefinition.create(mesh, 128, 128);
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
        body.getChild("tail").getChild("curve").yRot += (float) Math.sin(phase * 1.5f - .7f) * .18f;
        body.getChild("left_arm").xRot = (float) Math.sin(phase) * .10f;
        body.getChild("right_arm").xRot = (float) -Math.sin(phase) * .10f;
    }
}
