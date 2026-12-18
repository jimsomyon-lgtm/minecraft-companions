package companions;

import java.util.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import static companions.CompanionRoster.*;

public final class Assist {
    private static final Map<ServerPlayer,UUID> primary=new WeakHashMap<>();
    private static final Map<Allay,Focus> focus=new WeakHashMap<>();
    private static final String TEMP="companions.guard.assist";
    private record Focus(UUID target,int until){}
    public static void primary(ServerPlayer p,Entity target){
        if(target==null)primary.remove(p);else primary.put(p,target.getUUID());
    }
    static void register(){
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim,source,raw,dealt,blocked)->{
            if(blocked||dealt<=0||!(source.getEntity() instanceof ServerPlayer p)||p.isSpectator()
                ||!(victim instanceof Mob mob)||!valid(p,mob))return;
            boolean direct=source.getDirectEntity()==p&&(source.is(DamageTypes.PLAYER_ATTACK)
                ||source.is(DamageTypes.MACE_SMASH)||source.is(DamageTypes.SPEAR));
            if(direct){
                var aimed=primary.get(p);
                if(aimed!=null&&!aimed.equals(mob.getUUID()))return;
            }else if(!source.is(DamageTypes.ARROW)&&!source.is(DamageTypes.TRIDENT))return;
            var save=CompanionSave.of(p.level().getServer());
            for(var k:Kind.values()){
                var e=save.find(k);
                if(e==null||e.mode()!=Mode.FOLLOW||!e.owner().equals(p.getUUID())
                    ||!(p.level().getEntity(e.entity()) instanceof Allay a)||!a.isAlive()||a.distanceTo(p)>12
                    ||a.isAlliedTo(mob)||Pillar.pending(a)||Packs.of(p.level().getServer()).bag(e.owner(),k).busy())continue;
                if(!Guard.active(a)){
                    if(Blueprint.pending(a)||Depot.pending(a)||Farm.pending(a)||!ResourceWork.idle(a)||Scout.pending(a)||Fetch.active(a)||Construction.pending(a)
                        ||Smelting.pending(a)||CraftOrders.pending(a)||Bench.pending(a)
                        ||!WorkSites.of(p.level().getServer()).load(a.getUUID(),"afterBench").isEmpty())continue;
                    a.addTag(TEMP);
                    Guard.enable(a);
                }
                focus.put(a,new Focus(mob.getUUID(),a.tickCount+200));
            }
        });
    }
    private static boolean valid(ServerPlayer p,Mob m){
        return p.isAlive()&&m.isAlive()&&p.level()==m.level()&&m.distanceTo(p)<=14&&!m.isInvulnerable()
            &&!m.isAlliedTo(p)&&!(m instanceof Allay)&&!m.isLeashed()&&!m.hasPassenger(p)
            &&!(m instanceof OwnableEntity pet&&pet.getOwnerReference()!=null)
            &&!(m instanceof TamableAnimal pet&&pet.isTame())&&!(m instanceof AbstractHorse horse&&horse.isTamed());
    }
    static Mob target(ServerPlayer p,Allay a){
        var f=focus.get(a);
        if(f==null)return null;
        if(a.tickCount<f.until&&p.level().getEntity(f.target) instanceof Mob m&&valid(p,m)&&!a.isAlliedTo(m))return m;
        focus.remove(a);return null;
    }
    static boolean temporary(Allay a){return a.entityTags().contains(TEMP);}
    static void clear(Allay a){focus.remove(a);a.removeTag(TEMP);}
    static void pause(Allay a){
        if(temporary(a))Guard.stop(a);else focus.remove(a);
    }
}
