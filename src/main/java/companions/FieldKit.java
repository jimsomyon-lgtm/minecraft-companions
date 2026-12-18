package companions;

import java.util.*;
import companions.mixin.PickupAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.projectile.arrow.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.Kind;

final class FieldKit {
    private static final Set<Item> FOOD=Set.of(Items.BREAD,Items.APPLE,Items.CARROT,Items.BAKED_POTATO,
        Items.COOKED_BEEF,Items.COOKED_PORKCHOP,Items.COOKED_CHICKEN,Items.COOKED_COD,Items.COOKED_SALMON,
        Items.COOKED_MUTTON,Items.COOKED_RABBIT,Items.MELON_SLICE,Items.PUMPKIN_PIE,Items.SWEET_BERRIES);
    private int nextShot, drawAt, eatAt, nextMeal, seekUntil;
    private UUID aiming, seeking;
    private Item meal;
    private static boolean safe(ItemStack s){
        return !s.isEmpty()&&FOOD.contains(s.getItem())&&ItemStack.isSameItemSameComponents(s,new ItemStack(s.getItem()));
    }
    private static boolean allowed(ItemEntity drop,ServerPlayer p){
        UUID owner=((PickupAccess)(Object)drop).companions$target();
        return drop.isAlive()&&!drop.hasPickUpDelay()&&drop.getAge()>=15&&safe(drop.getItem())
            &&(owner==null||owner.equals(p.getUUID()))&&(!(drop.getOwner() instanceof Player other)||other==p);
    }
    void cancelMeal(Allay a){
        meal=null;
        if(seeking!=null){seeking=null;Trail.release(a);}
    }
    boolean supply(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        int now=a.tickCount;
        if(bag.busy()||p.isShiftKeyDown()||a.distanceTo(p)>10||now<nextMeal
            ||a.getHealth()>=a.getMaxHealth()||(meal==null&&seeking==null&&a.getHealth()>a.getMaxHealth()*.75f)){
            cancelMeal(a);return false;
        }
        var food=bag.getItems().stream().filter(FieldKit::safe)
            .filter(s->meal==null||s.is(meal)).findFirst().orElse(null);
        if(food!=null){
            Trail.release(a);seeking=null;
            if(meal==null){meal=food.getItem();eatAt=now+12;}
            WorkFeedback.work(a,"正在进食");
            if(now>=eatAt){
                var nutrition=food.get(DataComponents.FOOD);
                if(nutrition!=null){
                    a.heal(nutrition.nutrition());
                    food.shrink(1);bag.sort();a.playSound(SoundEvents.PLAYER_BURP,.4f,1.15f);
                }
                meal=null;nextMeal=now+60;
            }else if(now%5==0)a.playSound(SoundEvents.GENERIC_EAT,.4f,1.1f);
            return true;
        }
        meal=null;
        if(seeking!=null&&now>=seekUntil){cancelMeal(a);nextMeal=now+40;return false;}
        var drop=p.level().getEntitiesOfClass(ItemEntity.class,a.getBoundingBox().inflate(7),
            e->allowed(e,p)&&e.distanceTo(p)<10&&e.distanceTo(a)<7&&a.hasLineOfSight(e)
                &&(seeking==null||seeking.equals(e.getUUID()))&&bag.canStore(a,List.of(e.getItem())))
            .stream().min(Comparator.comparingDouble(a::distanceToSqr)).orElse(null);
        if(drop==null){cancelMeal(a);nextMeal=now+15;WorkFeedback.notice(p,a,"NO_FOOD","没有合适的食物，可以给我面包或熟肉。");return false;}
        if(seeking==null){seeking=drop.getUUID();seekUntil=now+80;}
        WorkFeedback.work(a,"去捡附近的食物");
        if(drop.distanceTo(a)<=1.55){Trail.release(a);return true;}
        if(Trail.forFood(p,a,k,drop.blockPosition()))return true;
        cancelMeal(a);nextMeal=now+30;return false;
    }
    void lower(Allay a){
        if(aiming!=null&&a.isUsingItem()&&a.getUsedItemHand()==InteractionHand.MAIN_HAND)a.stopUsingItem();
        aiming=null;
    }
    private static ItemStack ammo(Packs.Bag bag){
        for(var s:bag.getItems())if(s.is(Items.ARROW)&&!s.isEmpty())return s;
        return ItemStack.EMPTY;
    }
    private static boolean usable(ItemStack s){return s.is(Items.BOW)&&s.getDamageValue()+1<s.getMaxDamage();}
    static boolean available(Allay a,Packs.Bag bag){
        return !ammo(bag).isEmpty()&&(usable(a.getMainHandItem())||Guard.canSwap(a)&&bag.getItems().stream().anyMatch(FieldKit::usable));
    }
    private static boolean clear(Allay a,Mob target,Vec3 start,Vec3 delta){
        var w=a.level();
        var v=delta.normalize().scale(3);
        var pos=start;
        for(int i=0;i<7;i++){
            var end=pos.add(v);
            var hit=w.clip(new ClipContext(pos,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,a));
            if(hit.getType()!=HitResult.Type.MISS)end=hit.getLocation();
            var box=new AABB(pos,end).inflate(.65);
            for(var e:w.getEntities(a,box,e->e!=target&&e.isAlive()&&(e instanceof LivingEntity||e.isPickable()))){
                var bounds=e.getBoundingBox().inflate(.55);
                if(bounds.contains(pos)||bounds.clip(pos,end).isPresent())return false;
            }
            if(target.getBoundingBox().inflate(.2).clip(pos,end).isPresent())return true;
            if(hit.getType()!=HitResult.Type.MISS)return false;
            pos=end;v=v.scale(.99).add(0,-.05,0);
        }
        return false;
    }
    boolean fire(ServerPlayer p,Allay a,Mob target,Packs.Bag bag){
        var arrow=ammo(bag);
        if(arrow.isEmpty()||!Guard.drawBow(a,bag))return false;
        Trail.release(a);
        var start=a.position().add(0,1.04,0);
        double ticks=start.distanceTo(target.position())/3;
        var delta=target.position().add(0,target.getBbHeight()*.52+.025*ticks*(ticks-1),0).subtract(start);
        if(!clear(a,target,start,delta)){
            lower(a);WorkFeedback.work(a,"射线受阻，暂缓放箭");return true;
        }
        int now=a.tickCount;
        if(now<nextShot){WorkFeedback.work(a,"远程警戒");return true;}
        if(!target.getUUID().equals(aiming)||!a.isUsingItem()||a.getUsedItemHand()!=InteractionHand.MAIN_HAND){
            a.stopUsingItem();a.startUsingItem(InteractionHand.MAIN_HAND);drawAt=now;aiming=target.getUUID();
        }
        WorkFeedback.work(a,"瞄准蓄力");
        if(now-drawAt<20)return true;
        lower(a);
        var bow=a.getMainHandItem();
        var shot=new Arrow(p.level(),a,arrow.copyWithCount(1),bow.copy());
        shot.setPos(start);shot.pickup=AbstractArrow.Pickup.DISALLOWED;
        shot.addTag("companions.shot");shot.addTag("companions.aim."+target.getUUID());
        shot.setBaseDamage(2);shot.shoot(delta.x,delta.y,delta.z,3,0);
        nextShot=now+8;
        if(p.level().addFreshEntity(shot)){
            arrow.shrink(1);bag.setChanged();bow.hurtAndBreak(1,p.level(),null,ignored->{});
            a.playSound(SoundEvents.ARROW_SHOOT,.75f,1);
        }
        return true;
    }
}
