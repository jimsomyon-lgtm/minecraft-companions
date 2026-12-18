package companions;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.state.BlockState;
import static companions.CompanionRoster.Kind;
import static companions.ResourceWork.Mode;

/** Opt-in group work. A request reserves no items: validate both bags again at handoff. */
final class Team {
    private static final String TAG="companions.team";
    private record Member(Kind kind,Allay actor,Packs.Bag bag){}
    private record Request(Kind donor,UUID id,Mode mode,BlockState state,boolean wood,int until){}
    private static final Map<Allay,Request> requests=new WeakHashMap<>();
    private static final Map<Allay,Integer> retry=new WeakHashMap<>();
    static boolean joined(Allay a){return a.entityTags().contains(TAG);}
    static boolean waiting(Allay a){return requests.containsKey(a);}
    static void leave(Allay a){
        a.removeTag(TAG);retry.remove(a);
        if(requests.remove(a)!=null)Trail.release(a);
    }
    private static Member member(ServerPlayer p,Kind kind){
        var server=p.level().getServer();var e=CompanionSave.of(server).find(kind);
        if(e==null||!e.owner().equals(p.getUUID())||e.mode()!=CompanionRoster.Mode.FOLLOW
            ||!(p.level().getEntity(e.entity()) instanceof Allay a)||!a.isAlive())return null;
        return new Member(kind,a,Packs.of(server).bag(e.owner(),kind));
    }
    static List<Allay> builders(ServerPlayer p){return builders(p,false);}
    static List<Allay> builders(ServerPlayer p,boolean resume){
        var crew=new ArrayList<Allay>();
        for(var k:Kind.values()){
            var m=member(p,k);
            if(m!=null&&(m.actor.distanceTo(p)<=10||resume&&Expedition.away(m.actor))&&!joined(m.actor)&&ResourceWork.idle(m.actor)&&available(m))crew.add(m.actor);
        }
        return crew;
    }
    static boolean material(ServerPlayer p,Allay a,Packs.Bag bag,Item item,int shortage){
        if(shortage<=0||bag.busy()||p.isShiftKeyDown())return false;
        for(var kind:Kind.values()){
            var m=member(p,kind);
            if(m==null||m.actor==a||m.bag.busy()||!Blueprint.pending(m.actor)||a.distanceTo(m.actor)>2.7
                ||!a.hasLineOfSight(m.actor)||Depot.pending(m.actor)||Pillar.busy(m.actor))continue;
            int total=0;ItemStack source=ItemStack.EMPTY;
            for(var s:m.bag.getItems())if(s.is(item)&&!s.isEmpty()&&s.getComponentsPatch().isEmpty()){
                total+=s.getCount();source=s;
            }
            int n=Math.min(shortage,Math.min(source.getCount(),Blueprint.spare(a,m.actor,item,total)));
            if(n<=0)continue;
            var stack=source.copyWithCount(n);
            if(!bag.canStore(a,List.of(stack)))continue;
            int moved=n-bag.addItem(stack.copy()).getCount();
            if(moved<=0)continue;
            source.shrink(moved);m.bag.sort();bag.sort();Depot.reconcile(m.actor,m.bag);
            m.actor.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
            p.sendSystemMessage(Component.literal(Companions.name(kind)+" 交给"+a.getName().getString()+" ")
                .append(stack.getHoverName()).append(" × "+moved));
            return true;
        }
        return false;
    }
    private static boolean available(Member m){
        var a=m.actor;
        return !Blueprint.pending(a)&&!m.bag.busy()&&!Pillar.pending(a)&&!Guard.active(a)&&!Scout.pending(a)&&!Depot.pending(a)
            &&!Fetch.active(a)&&!Construction.pending(a)&&!Farm.pending(a)&&!Smelting.pending(a)
            &&!CraftOrders.pending(a)&&!Bench.pending(a)
            &&WorkSites.of(a.level().getServer()).load(a.getUUID(),"afterBench").isEmpty();
    }
    static int order(ServerPlayer p,String action){
        if(!p.isAlive()||p.isSpectator())return 0;
        var people=new ArrayList<Member>();
        for(var k:Kind.values()){
            var m=member(p,k);
            if(m!=null)people.add(m);
        }
        if(action.equals("stop")||action.equals("status")){
            var lines=new ArrayList<String>();
            for(var m:people)if(joined(m.actor)){
                String work=waiting(m.actor)?"接收补给":Depot.pending(m.actor)?"回仓":CraftOrders.pending(m.actor)?"制作工具":ResourceWork.assignment(m.actor);
                lines.add(Companions.name(m.kind)+" · "+work);
                if(action.equals("stop"))ResourceWork.followOnly(m.actor);
            }
            p.sendSystemMessage(Component.literal(lines.isEmpty()?"目前没有协作成员":action.equals("stop")?"已叫停 "+lines.size()+" 位协作成员":String.join("  |  ",lines)));
            return lines.size();
        }
        if(!p.mayBuild()||!List.of("auto","wood","mine","gather").contains(action))return 0;
        var selected=Mode.valueOf(action.toUpperCase(Locale.ROOT));
        people.removeIf(m->m.actor.distanceTo(p)>10||joined(m.actor)||!ResourceWork.idle(m.actor)||!available(m));
        if(people.size()<2){
            p.sendSystemMessage(Component.literal("需要至少两位附近空闲跟随的伙伴，请先关闭背包，或查看当前协作。"));return 0;
        }
        var names=new ArrayList<String>();
        for(var m:people){
            ResourceWork.standDown(m.actor);
            m.actor.removeTag(Mode.OFF.tag());m.actor.addTag(selected.tag());m.actor.addTag(TAG);
            Voices.say(m.actor,Voices.Cue.ORDER);WorkFeedback.ordered(m.actor);names.add(Companions.name(m.kind));
        }
        p.sendSystemMessage(Component.literal("协作 · "+selected.title+"："+String.join("、",names)));
        return names.size();
    }
    private static ItemStack spare(Member m,Mode type,BlockState state){
        int n=ResourceWork.usable(m.actor.getMainHandItem(),type,state)?1:0;
        ItemStack result=ItemStack.EMPTY;
        for(var s:m.bag.getItems()){
            if(!ResourceWork.usable(s,type,state))continue;
            n++;
            if(!s.isEnchanted()&&!s.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME))result=s;
        }
        return n>1?result:ItemStack.EMPTY;
    }
    private static ItemStack surplus(Member m){
        for(var s:m.bag.getItems())if(s.is(ItemTags.LOGS)&&s.getComponentsPatch().isEmpty()&&s.getCount()>=2)return s;
        return ItemStack.EMPTY;
    }
    private static boolean donor(Member m,Allay a){
        return m!=null&&m.actor!=a&&joined(m.actor)&&available(m)&&!waiting(m.actor)&&m.actor.distanceTo(a)<17;
    }
    static boolean ask(ServerPlayer p,Allay a,Packs.Bag bag,Mode type,BlockState state,boolean wood){
        if(!joined(a)||Pillar.pending(a)||a.tickCount<retry.getOrDefault(a,0)||bag.busy())return false;
        if(waiting(a))return true;
        if(wood&&CraftOrders.lumber(bag)>=9)return false;
        for(var k:Kind.values()){
            var m=member(p,k);
            if(!donor(m,a))continue;
            var stack=wood?surplus(m):spare(m,type,state);
            if(stack.isEmpty()||!bag.canStore(a,List.of(stack.copyWithCount(1))))continue;
            requests.put(a,new Request(k,m.actor.getUUID(),type,state,wood,a.tickCount+100));
            Trail.release(a);return true;
        }
        return false;
    }
    private static boolean abort(Allay a){
        requests.remove(a);retry.put(a,a.tickCount+50);Trail.release(a);return false;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var r=requests.get(a);var m=member(p,r.donor);
        if(!joined(a)||a.tickCount>r.until||!donor(m,a)||!m.actor.getUUID().equals(r.id)||bag.busy()
            ||!p.mayBuild()||a.distanceTo(p)>12)return abort(a);
        if(p.isShiftKeyDown())return true;
        if(!r.wood&&(ResourceWork.usable(a.getMainHandItem(),r.mode,r.state)
            ||bag.getItems().stream().anyMatch(s->ResourceWork.usable(s,r.mode,r.state))))return abort(a);
        var item=r.wood?surplus(m):spare(m,r.mode,r.state);
        if(item.isEmpty()||!bag.canStore(a,List.of(item.copyWithCount(1))))return abort(a);
        WorkFeedback.begin(a,"协作补给");
        if(Trail.approaching(a)||a.distanceTo(m.actor)>2.7||!a.hasLineOfSight(m.actor)){
            WorkFeedback.work(a,"前往"+Companions.name(r.donor)+"身边");
            if(Trail.pursue(p,a,k,m.actor.blockPosition()))return true;
            return abort(a);
        }
        var copy=item.copyWithCount(1);
        if(!bag.addItem(copy.copy()).isEmpty())return abort(a);
        item.shrink(1);m.bag.sort();bag.sort();Depot.reconcile(m.actor,m.bag);
        requests.remove(a);Trail.release(a);
        a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        p.sendSystemMessage(Component.literal(Companions.name(r.donor)+" 把 ").append(copy.getHoverName()).append(" 交给了"+Companions.name(k)));
        return true;
    }
}
