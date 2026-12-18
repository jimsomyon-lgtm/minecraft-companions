package companions;

import java.util.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import static companions.CompanionRoster.*;

final class Guard {
    private static final String MODE="companions.guard",REST=MODE+".rest",SWORD=MODE+".sword",SHIELD=MODE+".shield";
    private static final Map<Allay,Guard> states=new WeakHashMap<>();
    private int nextHit,raiseAt,blockedUntil;
    private UUID blocked;
    private final FieldKit kit=new FieldKit();
    static void enable(Allay a){a.addTag(MODE);}
    static boolean active(Allay a){return a.entityTags().contains(MODE);}
    static void register(){
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity,source,amount)->{
            if(!(entity instanceof Allay a)||!active(a))return true;
            return !a.entityTags().contains(REST)&&source.getEntity() instanceof Mob m&&m instanceof Enemy&&!a.isAlliedTo(m);
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity,source,amount)->{
            if(!(entity instanceof Allay a)||!active(a))return true;
            a.setHealth(1);
            rest(a);
            return false;
        });
    }
    static int start(ServerPlayer p,Allay a,Kind k){
        if(Pillar.busy(a)){p.sendSystemMessage(Component.literal("请等安全下柱后再护卫"));return 0;}
        ResourceWork.followOnly(a);
        CompanionSave.of(p.level().getServer()).update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        a.addTag(MODE);
        Voices.say(a,Voices.Cue.ORDER);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · 开始护卫，跟随我可解除护卫"));
        return 1;
    }
    private static void rest(Allay a){
        a.addTag(REST);
        a.setPermanentlyInvulnerable(true);
        a.stopUsingItem();
        Trail.release(a);
    }
    static void stop(Allay a){
        if(!active(a))return;
        Assist.clear(a);
        states.remove(a);
        a.stopUsingItem();
        a.setPermanentlyInvulnerable(true);
        a.removeTag(MODE);a.removeTag(REST);
        Trail.release(a);
        var server=a.level().getServer();
        for(var k:Kind.values()){
            var e=CompanionSave.of(server).find(k);
            if(e!=null&&e.entity().equals(a.getUUID())){
                var bag=Packs.of(server).bag(e.owner(),k);
                if(unpack(a,bag)&&!bag.busy())bag.sort();
                break;
            }
        }
    }
    static int reserved(Allay a){
        return (a.entityTags().contains(SWORD)?1:0)+(a.entityTags().contains(SHIELD)?1:0);
    }
    static boolean unpack(Allay a,Packs.Bag bag){
        for(var hand:InteractionHand.values()){
            String tag=hand==InteractionHand.MAIN_HAND?SWORD:SHIELD;
            if(!a.entityTags().contains(tag))continue;
            var s=a.getItemInHand(hand);
            if(!s.isEmpty()){
                int i=bag.getItems().indexOf(ItemStack.EMPTY);
                if(i<0)return false;
                if(a.isUsingItem()&&a.getUsedItemHand()==hand)a.stopUsingItem();
                a.setItemInHand(hand,ItemStack.EMPTY);
                bag.setItem(i,s);
            }
            a.removeTag(tag);
        }
        return true;
    }
    static boolean canSwap(Allay a){return a.getMainHandItem().isEmpty()||a.entityTags().contains(SWORD);}
    static boolean drawBow(Allay a,Packs.Bag bag){
        var held=a.getMainHandItem();
        if(held.is(Items.BOW)&&held.getDamageValue()+1<held.getMaxDamage())return true;
        if(!canSwap(a))return false;
        for(int i=0;i<bag.getContainerSize();i++){
            var s=bag.getItem(i);
            if(s.is(Items.BOW)&&s.getDamageValue()+1<s.getMaxDamage()){
                a.stopUsingItem();
                a.setItemInHand(InteractionHand.MAIN_HAND,bag.removeItemNoUpdate(i));
                bag.setItem(i,held);a.addTag(SWORD);return true;
            }
        }
        return false;
    }
    private static void stowBow(Allay a,Packs.Bag bag){
        if(!a.getMainHandItem().is(Items.BOW)||!a.entityTags().contains(SWORD))return;
        int slot=bag.getItems().indexOf(ItemStack.EMPTY);
        if(slot<0)return;
        a.stopUsingItem();
        bag.setItem(slot,a.getMainHandItem());a.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        a.removeTag(SWORD);equip(a,bag);
    }
    private static double power(ItemStack s){
        if(!s.is(ItemTags.SWORDS)&&!s.is(ItemTags.AXES))return 1;
        double[] damage={1};
        s.forEachModifier(EquipmentSlot.MAINHAND,(attr,mod)->{
            if(attr.equals(Attributes.ATTACK_DAMAGE))damage[0]+=mod.amount();
        });
        return damage[0];
    }
    private static void equip(Allay a,Packs.Bag bag){
        if(a.getMainHandItem().isEmpty())a.removeTag(SWORD);
        if(a.getOffhandItem().isEmpty())a.removeTag(SHIELD);
        int best=-1;double value=1;
        for(int i=0;i<bag.getContainerSize();i++){
            var s=bag.getItem(i);
            if(s.isEmpty()||s.getCount()!=1||s.getMaxDamage()-s.getDamageValue()<=1)continue;
            if(s.is(Items.SHIELD)&&a.getOffhandItem().isEmpty()){
                a.setItemInHand(InteractionHand.OFF_HAND,bag.removeItemNoUpdate(i));
                a.addTag(SHIELD);bag.setChanged();
            }else if(a.getMainHandItem().isEmpty()&&power(s)>value){value=power(s);best=i;}
        }
        if(best>=0){
            a.setItemInHand(InteractionHand.MAIN_HAND,bag.removeItemNoUpdate(best));
            a.addTag(SWORD);bag.setChanged();
        }
    }
    private static boolean threatening(ServerPlayer p,Allay a,Mob m){
        if(!(m instanceof Enemy)||!m.isAlive()||m.isInvulnerable()||m.isAlliedTo(p)||m.isAlliedTo(a)
            ||m instanceof TamableAnimal||m.distanceTo(p)>14)return false;
        if(m instanceof Creeper c)return c.getTarget()==p||c.getTarget()==a||c.distanceTo(p)<10||c.distanceTo(a)<6;
        var target=m.getTarget();
        if(target==p||target==a||m==p.getLastHurtByMob()&&p.tickCount-p.getLastHurtByMobTimestamp()<100)return true;
        if(target instanceof Allay other&&active(other))return true;
        return !(m instanceof NeutralMob)&&m.distanceTo(p)<5&&m.hasLineOfSight(p);
    }
    private static void face(Allay a,Mob m){
        var d=m.position().subtract(a.position());
        float yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);
        a.setXRot((float)-Math.toDegrees(Math.atan2(m.getY(.55)-a.getY()-.85,d.horizontalDistance())));
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var g=states.computeIfAbsent(a,key->new Guard());
        int now=a.tickCount;
        var focus=Assist.target(p,a);
        if(focus==null&&Assist.temporary(a)){
            stop(a);WorkFeedback.idle(a,"跟随","协同攻击结束");return false;
        }
        WorkFeedback.begin(a,focus==null?"护卫":"协同攻击");
        if(a.getHealth()<=a.getMaxHealth()*.3f&&!a.entityTags().contains(REST)){
            rest(a);
            WorkFeedback.notice(p,a,"GUARD_REST","受伤了，先撤回来恢复。");
        }
        if(a.entityTags().contains(REST)){
            g.kit.lower(a);
            if(now%20==0)a.heal(1);
            if(a.getHealth()>=a.getMaxHealth()*.75f)a.removeTag(REST);
            WorkFeedback.work(a,"撤退恢复中");
            var near=p.level().getEntitiesOfClass(Mob.class,a.getBoundingBox().inflate(4),
                m->m instanceof Enemy&&m.isAlive()&&m.distanceTo(a)<4&&a.hasLineOfSight(m))
                .stream().min(Comparator.comparingDouble(a::distanceToSqr)).orElse(null);
            if(near==null&&!Trail.approaching(a)&&g.kit.supply(p,a,k,bag))return true;
            if(near!=null)g.kit.cancelMeal(a);
            if(near!=null&&!Trail.approaching(a)&&a.distanceTo(p)<10&&Trail.retreat(p,a,near))return true;
            return false;
        }
        if(bag.busy()||p.isShiftKeyDown()||a.distanceTo(p)>12){
            g.kit.lower(a);g.kit.cancelMeal(a);
            a.stopUsingItem();Trail.release(a);a.setPermanentlyInvulnerable(true);
            WorkFeedback.work(a,"暂停交战，跟随你");return false;
        }
        a.setPermanentlyInvulnerable(false);
        if(now%10==0||reserved(a)==0&&a.getMainHandItem().isEmpty())equip(a,bag);
        var target=focus!=null?focus:p.level().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(14),
            m->threatening(p,a,m)&&(m instanceof Creeper||m.distanceTo(p)<=10||FieldKit.available(a,bag))&&(now>=g.blockedUntil||!m.getUUID().equals(g.blocked)))
            .stream().min(Comparator.comparingDouble(m->m.distanceToSqr(p)+.35*m.distanceToSqr(a)-(m instanceof Creeper&&m.distanceTo(a)<6?300:0)-(m.getTarget()==p?35:0))).orElse(null);
        if(target==null){
            g.kit.lower(a);a.stopUsingItem();stowBow(a,bag);
            if(!Trail.approaching(a)&&g.kit.supply(p,a,k,bag))return true;
            Trail.release(a);WorkFeedback.work(a,"随行警戒");return false;
        }
        g.kit.cancelMeal(a);
        Voices.combat(a);
        face(a,target);
        boolean visible=a.hasLineOfSight(target);
        double range=a.distanceTo(target);
        boolean creeper=target instanceof Creeper;
        if(Trail.approaching(a)){g.kit.lower(a);Trail.pursue(p,a,k,target.blockPosition());return true;}
        if(creeper&&range<8&&range>=6&&a.distanceTo(p)<10&&FieldKit.available(a,bag))
            Trail.retreat(p,a,target);
        if(visible&&range>=(creeper?6:4.5)&&range<=16&&FieldKit.available(a,bag)
            &&g.kit.fire(p,a,target,bag))return true;
        g.kit.lower(a);
        stowBow(a,bag);
        if(creeper){
            Trail.release(a);
            if(a.getOffhandItem().is(Items.SHIELD)&&!a.isUsingItem())a.startUsingItem(InteractionHand.OFF_HAND);
            WorkFeedback.notice(p,a,"CREEPER",FieldKit.available(a,bag)?"苦力怕靠近，先拉开距离！":"遇到苦力怕，需要弓和普通箭才能远射。");
            if(range<6&&a.distanceTo(p)<11)Trail.retreat(p,a,target);
            return true;
        }
        if(focus!=null&&(a.distanceTo(p)>11&&range>2.65||now<g.blockedUntil&&focus.getUUID().equals(g.blocked))){
            Trail.release(a);a.stopUsingItem();return false;
        }
        if(now>=g.raiseAt&&a.getOffhandItem().is(Items.SHIELD)&&!a.isUsingItem()&&visible)
            a.startUsingItem(InteractionHand.OFF_HAND);
        if(Trail.approaching(a)||!visible||a.distanceTo(target)>2.65){
            WorkFeedback.work(a,"接近威胁");
            if(Trail.pursue(p,a,k,target.blockPosition()))return true;
            g.blocked=target.getUUID();g.blockedUntil=now+40;
            Trail.release(a);a.stopUsingItem();return false;
        }
        Trail.release(a);
        WorkFeedback.work(a,a.isBlocking()?"举盾防御":"近身护卫");
        if(now<g.nextHit||focus!=null&&target.getInvulnerableTime()>10)return true;
        a.stopUsingItem();
        var weapon=a.getMainHandItem();
        boolean axe=weapon.is(ItemTags.AXES);
        g.nextHit=now+(axe?22:14);g.raiseAt=now+4;
        a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        var damage=a.damageSources().mobAttack(a);
        if(target.hurtServer(p.level(),damage,(float)power(weapon))){
            if(axe||weapon.is(ItemTags.SWORDS))weapon.hurtAndBreak(axe?2:1,p.level(),null,ignored->{});
        }
        return true;
    }
}
