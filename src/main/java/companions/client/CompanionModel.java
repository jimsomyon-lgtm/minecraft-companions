package companions.client;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.model.animal.allay.AllayModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelPart.Cube;
import net.minecraft.client.model.geom.ModelPart.Polygon;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.state.AllayRenderState;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

public final class CompanionModel extends AllayModel {
    private static final float RAD = (float)Math.PI / 180;
    private record Track(String channel, float[][] keys) {}
    private record Bone(String name, String parent, float[] origin, float[] rotation,
                        float[][] faces, Map<String, Track> tracks) {}
    private record Asset(Map<String, Float> lengths, Bone[] bones) {}
    private record Joint(ModelPart part, Map<String, Track> tracks) {}
    private final List<Joint> joints;
    private final Map<String, Float> lengths;
    private final Gestures gestures;
    private final List<ModelPart> leftGrip, rightGrip;
    private final ModelPart head, torso, leftArm, rightArm;

    public CompanionModel(String kind) {
        this(load(kind), new HashMap<>(), kind.equals("fish") ? .04212f : 0f);
    }

    private CompanionModel(Asset asset, Map<String, ModelPart> parts, float soleY) {
        super(bake(asset, parts, soleY));
        gestures = new Gestures(parts);
        leftGrip = handChain(asset, parts, "LeftHand");
        rightGrip = handChain(asset, parts, "RightHand");
        lengths = asset.lengths;
        head = parts.get("Head");
        torso = parts.getOrDefault("UpperBody", parts.get("Body"));
        leftArm = parts.get("LeftArm");
        rightArm = parts.get("RightArm");
        joints = Arrays.stream(asset.bones).filter(b -> !b.tracks.isEmpty())
            .map(b -> new Joint(parts.get(b.name), b.tracks)).toList();
    }

    private static List<ModelPart> handChain(Asset asset, Map<String,ModelPart> parts, String hand) {
        var chain = new ArrayList<ModelPart>();
        var parents = new HashMap<String,String>();
        for (var b : asset.bones) parents.put(b.name, b.parent);
        for (String name=hand; !name.isEmpty(); name=parents.get(name)) chain.addFirst(parts.get(name));
        return chain;
    }

    @Override public void translateToHand(AllayRenderState state, net.minecraft.world.entity.HumanoidArm arm,
                                          com.mojang.blaze3d.vertex.PoseStack pose) {
        boolean right=arm==net.minecraft.world.entity.HumanoidArm.RIGHT;
        root().translateAndRotate(pose);
        for (var bone : right ? rightGrip : leftGrip) bone.translateAndRotate(pose);
        pose.scale(.62f,.62f,.62f);
        pose.translate((right?1f:-1f)/16f,-9f/16f,0);
    }

    private static Asset load(String kind) {
        String file = "/assets/companions/models/" + kind + ".json";
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                CompanionModel.class.getResourceAsStream(file)), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Asset.class);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    // ModelPart accepts six polygons per cube. Triangles repeat their last vertex.
    private static List<Cube> geometry(float[][] faces) {
        List<Cube> result = new ArrayList<>();
        for (int start = 0; start < faces.length; start += 6) {
            var directions = EnumSet.noneOf(Direction.class);
            for (int i = 0; i < Math.min(6, faces.length - start); i++) directions.add(Direction.values()[i]);
            var cube = new Cube(0, 0, 0, 0, 0, 1, 1, 1, 0, 0, 0, false, 16, 16, directions);
            for (int i = 0; i < cube.polygons.length; i++) {
                var f = faces[start+i];
                var vertices = new ModelPart.Vertex[4];
                for (int j = 0; j < 4; j++) {
                    int k = j * 5;
                    vertices[j] = new ModelPart.Vertex(f[k], f[k+1], f[k+2], f[k+3], f[k+4]);
                }
                var normal = new Vector3f(f[5]-f[0], f[6]-f[1], f[7]-f[2])
                    .cross(f[10]-f[0], f[11]-f[1], f[12]-f[2]);
                if (f.length == 23) normal.set(f[20], f[21], f[22]);
                if (normal.lengthSquared() < 1e-16f) normal.set(0, -1, 0);
                cube.polygons[i] = new Polygon(vertices, normal.normalize());
            }
            result.add(cube);
        }
        return result;
    }

    private static ModelPart empty() {
        return new ModelPart(List.of(), Map.of());
    }

    private static ModelPart bake(Asset asset, Map<String, ModelPart> parts, float soleY) {
        Map<String, float[]> pivots = new HashMap<>();
        Map<String, Map<String, ModelPart>> children = new HashMap<>();
        pivots.put("", new float[3]);
        for (var bone : asset.bones) pivots.put(bone.name, bone.origin);
        for (int i = asset.bones.length - 1; i >= 0; i--) {
            var bone = asset.bones[i];
            var parent = pivots.get(bone.parent);
            var p = bone.origin;
            var r = bone.rotation;
            var part = new ModelPart(geometry(bone.faces), children.getOrDefault(bone.name, Map.of()));
            var pose = PartPose.offsetAndRotation(parent[0]-p[0], parent[1]-p[1], p[2]-parent[2],
                    -RAD*r[0], -RAD*r[1], RAD*r[2]);
            part.setInitialPose(pose);
            part.loadPose(pose);
            parts.put(bone.name, part);
            children.computeIfAbsent(bone.parent, ignored -> new LinkedHashMap<>()).put(bone.name, part);
        }
        // AllayModel requires these attachment nodes directly below its root.
        var top = children.get("");
        top.put("head", empty());
        top.put("body", new ModelPart(List.of(), Map.of("left_arm",empty(),"right_arm",empty(),
                "left_wing",empty(),"right_wing",empty())));
        var root = new ModelPart(List.of(),top);
        // Rest pose, after bone rotations. 1.5 blocks span 24 model units.
        float scale = 24f / (22.816249f - soleY);
        var pose = PartPose.offset(0, 24 + soleY * scale, 0).withScale(scale);
        root.setInitialPose(pose);
        root.loadPose(pose);
        return new ModelPart(List.of(),Map.of("root",root));
    }

    private static void apply(Joint joint, String clip, float time, float weight) {
        Track track = joint.tracks.get(clip);
        if (track == null || weight <= 0) return;
        float[][] keys = track.keys;
        int i = 1;
        while (i < keys.length-1 && keys[i][0] < time) i++;
        var a = keys[i-1];
        var b = keys[i];
        float t = Math.clamp((time-a[0])/(b[0]-a[0]),0f,1f);
        float x = a[1]+(b[1]-a[1])*t;
        float y = a[2]+(b[2]-a[2])*t;
        float z = a[3]+(b[3]-a[3])*t;
        var part = joint.part;
        switch (track.channel) {
            case "rotation" -> {
                part.xRot -= x*RAD*weight;
                part.yRot -= y*RAD*weight;
                part.zRot += z*RAD*weight;
            }
            case "scale" -> {
                part.xScale += (x-1)*weight;
                part.yScale += (y-1)*weight;
                part.zScale += (z-1)*weight;
            }
            case "position" -> {
                // The entity already supplies the vertical trajectory during a jump.
                if (!clip.equals("jump")) part.y -= y*weight;
            }
        }
    }

    @Override public void setupAnim(AllayRenderState state) {
        resetPose();
        var motion = ((FabricRenderState) state).getData(CompanionRenderData.MOTION);
        if (motion == null) return;
        float jump = Math.clamp(Math.min(motion.jump(), lengths.get("jump")-motion.jump())*6,0f,1f);
        float move = motion.movement()*(1-jump)*(1-motion.swim());
        float idleTime = state.ageInTicks/20 % lengths.get("idle");
        for (var joint : joints) {
            var idle = joint.tracks.get("idle");
            boolean blink = idle != null && idle.channel.equals("scale");
            apply(joint,"idle",idleTime,blink ? 1 : 1-jump-move);
            apply(joint,"walk",motion.stride()*lengths.get("walk"),move*(1-motion.run()));
            apply(joint,"run",motion.stride()*lengths.get("run"),move*motion.run());
            apply(joint,"jump",motion.jump(),jump);
        }
        // Opposing arm swing and a brief compression above the planted foot.
        double angle = 2 * Math.PI * motion.stride();
        float swing = (float)Math.cos(angle) * move * (.10f + .035f * motion.run());
        leftArm.xRot -= swing;
        rightArm.xRot += swing;
        float contact = Math.max(0f, (float)Math.cos(2 * angle - .32));
        torso.y += move * contact * contact * (.34f + .14f * motion.run());
        head.xRot += Math.clamp(state.xRot, -52f, 16f) * RAD;
        head.yRot += Math.clamp(state.yRot*RAD,-.44f,.44f);
        if(motion.drawing()){rightArm.xRot-=1.36f;leftArm.xRot-=1.37f;leftArm.yRot+=.64f;rightArm.yRot-=.16f;}
        if(motion.blocking()){leftArm.xRot-=1.15f;leftArm.yRot+=.48f;}
        gestures.apply(motion, state.ageInTicks, (1-move)*(1-jump)*(1-motion.swim()));
    }
}





