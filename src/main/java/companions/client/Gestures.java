package companions.client;

import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;

final class Gestures {
    private final Map<String, ModelPart> bones;
    private final boolean dragon, cat;
    private final int delay;
    private static final float RAD = (float)Math.PI/180;
    private static final String[] SIDES = {"Left","Right"};

    Gestures(Map<String, ModelPart> parts) {
        bones = parts;
        dragon = parts.containsKey("LeftWing");
        cat = parts.containsKey("LeftBun");
        delay = cat ? 4 : dragon ? 0 : 8;
    }
    private static float smooth(float v) {
        v = Math.clamp(v,0f,1f);
        return v*v*(3-2*v);
    }
    private static float pulse(float t, float length, float fade) {
        return smooth(t/fade)*smooth((length-t)/fade);
    }
    private void turn(String name,float pitch,float yaw,float roll) {
        var b = bones.get(name);
        b.xRot += pitch*RAD;
        b.yRot += yaw*RAD;
        b.zRot += roll*RAD;
    }
    private static float sin(float t) { return (float)Math.sin(t); }

    void apply(CompanionRenderData.Motion m, float age, float rest) {
        float sit = m.sit();
        float worry = pulse(m.worry(),46,7);
        float t = m.greet()-delay;
        float hello = pulse(t,36,8)*rest*(1-worry);
        float clock = (age + 226 - delay*5) % 320;
        float play = pulse(clock,62,12)*rest*(1-worry)*(1-hello);
        float crouch=m.crouch()*(1-sit)*(1-m.swim());
        if(crouch>0){
            bones.get("Root").y += 1.32f*crouch;
            turn(bones.containsKey("UpperBody")?"UpperBody":"Body",19*crouch,0,0);
            turn("Head",-17*crouch,0,0);
            bones.get("Tail1").y -= crouch;
            for(String side:SIDES){
                turn(side+"Leg",-35*crouch,0,0);
                turn(side+"LowerLeg",78*crouch,0,0);
                turn(side+"Foot",-43*crouch,0,0);
            }
        }
        if(m.holding()) {
            turn("RightArm",-36*(1-m.swim()),0,0);
            turn("RightForeArm",-18*(1-m.swim()),0,0);
            if(cat) play=0;
        }
        if (m.swing()>0) {
            float stroke=sin((float)Math.PI*m.swing());
            turn("RightArm",-65*stroke,0,-12*stroke);
            turn("RightForeArm",-18*stroke,0,0);
            hello=play=0;
        }
        if (m.swim()>0) {
            float swim=m.swim();
            float stroke=age*.31f;
            turn("Root",12*swim,0,3*sin(stroke)*swim);
            turn("Head",-12*swim,0,0);
            bones.get("Root").y -= (.48f+.28f*sin(stroke*2))*swim;
            for(String side:SIDES){
                int s=side.equals("Left")?-1:1;
                turn(side+"Arm",(-52+s*32*sin(stroke))*swim,0,s*32*swim);
                turn(side+"ForeArm",-18*swim,0,0);
                turn(side+"Leg",(19+s*16*sin(stroke))*swim,0,0);
            }
        }
        if (sit > 0) {
            // Lift the feet before lowering the hips.
            float drop = 3.58f*sit*sit;
            bones.get("Root").y += drop;
            turn("FrontSkirt",-42*sit,0,0);
            turn("BackSkirt",36*sit,0,0);
            bones.get("Tail1").y -= drop*.86f;
            turn("Tail1",-4*sit,cat ? -16*sit : 10*sit,0);
            for (String side:SIDES) {
                int s = side.equals("Left") ? -1 : 1;
                turn(side+"Leg",-80*sit,s*8*sit,0);
                turn(side+"LowerLeg",13*sit,0,0);
                turn(side+"Foot",31*sit,0,0);
                turn(side+"Skirt",0,0,s*23*sit);
                turn(side+"Arm",-24*sit*(1-hello)*(1-worry)*(1-play),0,-s*10*sit);
            }
            if (cat || dragon) {
                turn("LeftMidLock",18*sit,0,-8*sit);
                turn("RightMidLock",18*sit,0,8*sit);
            }
        }
        if (hello>0) {
            int s = cat || m.holding() ? -1 : 1;
            String hand = cat || m.holding() ? "Left" : "Right";
            turn("Head",2*hello,0,s*hello*(dragon?8:12));
            float wave = sin(.52f*t);
            turn(hand+"Arm",-24*hello,0,s*(61+6*wave)*hello);
            turn(hand+"ForeArm",-22*hello,0,s*(34+17*wave)*hello);
            turn(hand+"Hand",0,0,s*wave*18*hello);
            float blink = pulse(t-9,5,2)*hello;
            for(String side:SIDES) {
                bones.get(side+"Lid").yScale *= 1-.90f*blink;
                bones.get(side+"Eye").yScale *= 1-.99f*blink;
            }
        }
        if (play>0) {
            if (dragon) {
                for(String side:SIDES) {
                    int s=side.equals("Left")?-1:1;
                    turn(side+"Wing",-8*play,-s*12*play,s*(19+6*sin(clock*.22f))*play);
                    turn(side+"WingMid",0,s*12*play,s*12*play);
                    turn(side+"WingTip",0,0,s*9*play);
                }
            } else if(cat) {
                float lick = sin(clock*.49f);
                turn("LeftEar",0,0,12*play*sin(.65f*clock));
                turn("RightEar",0,0,-10*play*sin(.65f*clock-1));
                turn("RightArm",-104*play,-64*play,0);
                turn("RightForeArm",-(12+10*lick)*play,0,0);
                turn("RightHand",-15*play,0,-22*play);
                turn("Head",(18+6*lick)*play,8*play,-6*play);
            } else {
                turn("Tail1",0,28*sin(clock*.18f)*play,0);
                turn("Tail2",0,18*sin(clock*.18f-.6f)*play,0);
                turn("Tail3",0,15*sin(clock*.18f-1.1f)*play,0);
                turn("Head",0,0,5*sin(clock*.18f)*play);
            }
        }
        if (worry>0) {
            turn("Head",(-4+3*sin(m.worry()*.32f))*worry,0,7*worry);
            for(String side:SIDES) {
                int s=side.equals("Left")?-1:1;
                turn(side+"Brow",0,0,s*16*worry);
                turn(side+"Arm",-68*worry,-s*43*worry,0);
                turn(side+"ForeArm",-62*worry,0,0);
                if(cat)turn(side+"Ear",0,0,-s*26*worry);
                if(dragon)turn(side+"Wing",0,0,s*12*worry);
            }
        }
    }
}

