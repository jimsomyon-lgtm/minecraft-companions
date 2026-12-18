package companions;

import java.util.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.animal.allay.Allay;
import static companions.CompanionRoster.Kind;

final class Voices {
    enum Cue { ORDER, WORK_DONE, FOLLOW, STAY, COMBAT, HURT, BAG, INTERACT, IDLE }
    private static final Map<Kind,Map<Cue,SoundEvent>> sounds=new EnumMap<>(Kind.class);
    private static final Map<Allay,State> states=new WeakHashMap<>();
    // Longest bundled clip is 3.50 s. Audio runs in real time even at accelerated tick rates.
    private static final Map<ServerLevel,Long> lastSpeech=new WeakHashMap<>();
    private static final long GAP_NANOS=4_000_000_000L;
    private static final class State {
        int next, idleAt, combatUntil;
        float health=-1;
    }
    static void register(){
        for(var k:Kind.values()){
            var bank=new EnumMap<Cue,SoundEvent>(Cue.class);
            sounds.put(k,bank);
            for(var c:Cue.values()){
                if(k==Kind.MIMI&&c==Cue.FOLLOW)continue;
                var id=Identifier.fromNamespaceAndPath("companions",(k.name()+"."+c.name()).toLowerCase(Locale.ROOT));
                bank.put(c,Registry.register(BuiltInRegistries.SOUND_EVENT,id,SoundEvent.createVariableRangeEvent(id)));
            }
        }
    }
    private static State state(Allay a){return states.computeIfAbsent(a,key->new State());}
    static boolean say(Allay a,Cue cue){
        if(!(a.level() instanceof ServerLevel level)||!a.isAlive()||a.isSilent())return false;
        var s=state(a);
        if(a.tickCount<s.next)return false;
        long now=System.nanoTime();
        var last=lastSpeech.get(level);
        if(last!=null&&now-last<GAP_NANOS)return false;
        for(var k:Kind.values())if(a.entityTags().contains(Companions.tag(k))){
            var sound=sounds.get(k).get(cue);
            if(sound==null)return false;
            lastSpeech.put(level,now);
            s.next=a.tickCount+30*20;
            s.idleAt=0;
            level.playSound(null,a,sound,SoundSource.VOICE,1f,1f);
            return true;
        }
        return false;
    }
    static void combat(Allay a){
        var s=state(a);
        if(a.tickCount>=s.combatUntil)say(a,Cue.COMBAT);
        s.combatUntil=a.tickCount+100;
    }
    static void tick(Allay a,boolean idle){
        var s=state(a);
        float hp=a.getHealth()+a.getAbsorptionAmount();
        if(s.health>=0&&hp<s.health)say(a,Cue.HURT);
        s.health=hp;
        if(!idle||a.tickCount<s.combatUntil){s.idleAt=0;return;}
        if(s.idleAt==0)s.idleAt=a.tickCount+1200+a.getRandom().nextInt(1201);
        if(a.tickCount>=s.idleAt){
            s.idleAt=0;
            say(a,Cue.IDLE);
        }
    }
}

