package companions;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.*;

final class Construction {
    private static final String KEY="construction";
    private static final Map<Allay,Construction> live=new WeakHashMap<>();
    enum Task {
        BRIDGE("搭桥"), ROAD("铺路"), TUNNEL("挖通道");
        final String title;
        Task(String title){this.title=title;}
    }
    private final BlockPos origin;
    private final Task task;
    private final Direction dir;
    private final int length;
    private int completed,progress,stuck,returnTicks;
    private boolean returning;
    private BlockPos breaking;
    private BlockState original;
    private Construction(BlockPos start,Task task,Direction dir,int length,int completed){
        this.origin=start;this.task=task;this.dir=dir;this.length=length;this.completed=completed;
        if(dir.getStepY()!=0||length<1||length>12||completed<0||completed>=length)throw new IllegalArgumentException();
    }
    private static WorkSites journal(Allay a){return WorkSites.of(a.level().getServer());}
    private void save(Allay a){
        journal(a).store(a.getUUID(),KEY,List.of(a.level().dimension().identifier().toString(),
            Long.toString(origin.asLong()),task.name(),dir.name(),Integer.toString(length),Integer.toString(completed),Boolean.toString(returning)));
    }
    static boolean pending(Allay a){return live.containsKey(a)||!journal(a).load(a.getUUID(),KEY).isEmpty();}
    static boolean bridging(Allay a){var c=live.get(a);return c!=null&&c.task==Task.BRIDGE;}
    private void clear(Allay a){
        if(breaking!=null)a.level().destroyBlockProgress(a.getId(),breaking,-1);
        breaking=null;original=null;progress=0;
    }
    static void stop(Allay a){
        var c=live.remove(a);
        if(c!=null)c.clear(a);
        if(a.level().getServer()!=null)journal(a).clear(a.getUUID(),KEY);
    }
    private static int fail(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));return 0;}
    static int checked(ServerPlayer p,Kind k,String type,String heading,int n,String start){
        var w=p.level();var e=CompanionSave.of(w.getServer()).find(k);
        if(e==null||!p.getUUID().equals(e.owner())||!(w.getEntity(e.entity()) instanceof Allay a)
            ||!Long.toString(a.blockPosition().asLong()).equals(start))
            return fail(p,"起点已改变，请让伙伴原地等待后重新选择施工位置");
        return order(p,k,type,heading,n);
    }
    static int order(ServerPlayer p,Kind k,String type,String heading,int n){
        var w=p.level();var roster=CompanionSave.of(w.getServer());var e=roster.find(k);
        if(e==null||!p.getUUID().equals(e.owner())||!(w.getEntity(e.entity()) instanceof Allay a)
            ||!a.isAlive()||p.isSpectator()||!p.mayBuild()||a.distanceTo(p)>8)return fail(p,"请靠近自己的伙伴并确认建造权限");
        if(Pillar.pending(a)||Bench.pending(a)||CraftOrders.pending(a)||Smelting.pending(a)
            ||Packs.of(w.getServer()).bag(p.getUUID(),k).busy())return fail(p,"请先关背包，等手头的订单和回收结束");
        Construction job;
        try{job=new Construction(a.blockPosition().immutable(),Task.valueOf(type.toUpperCase(Locale.ROOT)),
                Direction.valueOf(heading.toUpperCase(Locale.ROOT)),n,0);}
        catch(IllegalArgumentException ex){return fail(p,"请选择水平方向、施工类型和 1–12 格长度");}
        if(!a.onGround()||!floor(w,job.origin)||!clearance(w,job.origin))return fail(p,"请让伙伴先站在平坦、干燥的整格方块上");
        ResourceWork.followOnly(a);Trail.stop(a);
        roster.update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        live.put(a,job);job.save(a);Voices.say(a,Voices.Cue.ORDER);WorkFeedback.ordered(a);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · "+job.task.title+" "+n+" 格，终点 "+job.origin.relative(job.dir,n).toShortString()));
        return 1;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var c=live.get(a);
        if(c==null){
            var row=journal(a).load(a.getUUID(),KEY);
            try{
                if(!p.level().dimension().identifier().toString().equals(row.get(0)))throw new IllegalArgumentException();
                c=new Construction(BlockPos.of(Long.parseLong(row.get(1))),Task.valueOf(row.get(2)),
                    Direction.valueOf(row.get(3)),Integer.parseInt(row.get(4)),Integer.parseInt(row.get(5)));
                c.returning=row.size()>6&&Boolean.parseBoolean(row.get(6));
                live.put(a,c);
            }catch(RuntimeException invalid){stop(a);return false;}
        }
        return c.run(p,a,k,bag);
    }
    private static boolean floor(ServerLevel w,BlockPos feet){
        return w.hasChunkAt(feet)&&Trail.safe(w,feet)&&w.getBlockState(feet.below()).isSolidRender()
            &&w.getFluidState(feet.below()).isEmpty();
    }
    private static boolean clearance(ServerLevel w,BlockPos b){return w.isEmptyBlock(b)&&w.isEmptyBlock(b.above());}
    private static boolean allowed(ServerPlayer p,BlockPos b){
        var w=p.level();
        return !w.isOutsideBuildHeight(b)&&w.hasChunkAt(b)&&w.getWorldBorder().isWithinBounds(b)
            &&w.mayInteract(p,b)&&p.mayBuild()&&!p.isSpectator();
    }
    private static boolean soil(BlockState s){return s.is(Blocks.DIRT)||s.is(Blocks.GRASS_BLOCK);}
    private static boolean rock(BlockState s){return s.is(Blocks.STONE)||s.is(Blocks.DEEPSLATE);}
    private static boolean paving(BlockState s){return s.is(Blocks.COBBLESTONE)||s.is(Blocks.COBBLED_DEEPSLATE)||s.is(net.minecraft.tags.BlockTags.PLANKS);}
    private static ItemStack supply(Packs.Bag bag){
        ItemStack wood=ItemStack.EMPTY;
        for(var s:bag.getItems()){
            if(s.isEmpty()||!s.getComponentsPatch().isEmpty())continue;
            if(s.is(Items.COBBLESTONE)||s.is(Items.COBBLED_DEEPSLATE))return s;
            if(s.is(ItemTags.PLANKS)&&s.getItem() instanceof BlockItem)wood=s;
        }
        return wood;
    }
    private static ItemStack implement(Allay a,Packs.Bag bag,BlockState s){
        var options=new ArrayList<>(bag.getItems());options.addFirst(a.getMainHandItem());
        for(var tool:options)if(!tool.isEmpty()&&(!tool.isDamageableItem()||!tool.nextDamageWillBreak())
            &&(rock(s)?tool.is(ItemTags.PICKAXES)&&tool.isCorrectToolForDrops(s):tool.is(ItemTags.SHOVELS)))return tool;
        return rock(s)?null:ItemStack.EMPTY;
    }
    private boolean safeCut(ServerLevel w,BlockPos b){
        if(PlacedResources.of(w).contains(b)||w.getBlockEntity(b)!=null)return false;
        for(var d:Direction.values()){
            var q=b.relative(d);
            if(!w.hasChunkAt(q)||!w.getFluidState(q).isEmpty()||w.getBlockEntity(q)!=null)return false;
            var s=w.getBlockState(q);
            if(task==Task.ROAD&&d==dir.getOpposite()&&completed>0&&paving(s))continue;
            if(s.getBlock() instanceof FallingBlock||s.is(net.minecraft.tags.BlockTags.PLANKS)
                ||(!s.isAir()&&!s.isSolidRender()))return false;
        }
        return true;
    }
    private boolean pause(ServerPlayer p,Allay a,String reason){
        clear(a);WorkFeedback.notice(p,a,"BUILD_"+reason,reason);return true;
    }
    private boolean end(ServerPlayer p,Allay a,Kind k,String reason){
        stop(a);Trail.stop(a);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · "+task.title+" "+completed+"/"+length+" · "+reason));
        return false;
    }
    private boolean walk(ServerPlayer p,Allay a,Kind k,Vec3 dest){
        var v=dest.subtract(a.position()).multiply(1,0,1);
        if(v.length()<.055){stuck=0;return true;}
        if(++stuck>48){end(p,a,k,"前方受阻，已停工");return false;}
        a.move(MoverType.SELF,v.normalize().scale(Math.min(.13,v.length())));return false;
    }
    private boolean resupply(ServerPlayer p,Allay a,Packs.Bag bag,BlockState stone){
        int amount=0;
        if(stone==null){
            var w=p.level();
            for(int i=completed+1;i<=length;i++){
                var ground=origin.relative(dir,i).below();
                if(!w.hasChunkAt(ground))break;
                var s=w.getBlockState(ground);
                if(task==Task.BRIDGE?s.isAir():soil(s))amount++;
            }
        }
        if(!Depot.supply(p,a,bag,s->stone!=null?ResourceWork.usable(s,ResourceWork.Mode.MINE,stone)
            :s.getComponentsPatch().isEmpty()&&s.getItem() instanceof BlockItem&&(s.is(Items.COBBLESTONE)
                ||s.is(Items.COBBLED_DEEPSLATE)||s.is(ItemTags.PLANKS)),Math.max(1,amount)))return false;
        clear(a);returning=true;returnTicks=0;save(a);return true;
    }
    private boolean run(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var w=p.level();var here=origin.relative(dir,completed);var next=here.relative(dir);var ground=next.below();
        WorkFeedback.begin(a,task.title+" "+completed+"/"+length);
        if(returning){
            if(p.isShiftKeyDown()||bag.busy())return true;
            if(!p.mayBuild()||a.distanceTo(p)>18||!floor(w,here)||!clearance(w,here))
                return end(p,a,k,"施工点已变，材料留在背包");
            if(Trail.approaching(a)||a.position().distanceToSqr(Vec3.atBottomCenterOf(here))>.04){
                WorkFeedback.work(a,"补给后返回施工点");
                if(++returnTicks<240&&Trail.returnTo(p,a,k,here))return true;
                Trail.release(a);return end(p,a,k,"无法安全返回，材料留在背包");
            }
            Trail.release(a);returning=false;save(a);
        }
        if(a.distanceTo(p)>18||a.level()!=w||!p.mayBuild()||Math.abs(a.getY()-here.getY())>.2
            ||a.position().distanceToSqr(Vec3.atBottomCenterOf(here))>2.3||!floor(w,here))
            return end(p,a,k,"位置或权限变化，已停工");
        if(p.isShiftKeyDown()||bag.busy()){clear(a);WorkFeedback.work(a,"暂停中，松开潜行并关闭背包后继续");return true;}
        if(!allowed(p,next)||!allowed(p,next.above())||!allowed(p,ground)||!Trail.safe(w,next))
            return end(p,a,k,"超出边界或前方不安全");
        if(!w.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(next).expandTowards(0,1,0),e->e!=a).isEmpty())
            return pause(p,a,"请让开施工路线");
        var bed=w.getBlockState(ground);
        boolean clear=clearance(w,next);
        boolean ready=floor(w,next)&&clear&&(task!=Task.ROAD||paving(bed));
        float yaw=dir.toYRot();a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);
        if(ready){
            clear(a);a.setXRot(8);WorkFeedback.work(a,"沿已完成的路面前进");
            if(walk(p,a,k,Vec3.atBottomCenterOf(next))){
                completed++;
                if(completed==length){Voices.say(a,Voices.Cue.WORK_DONE);return end(p,a,k,"完成，回来跟随");}
                save(a);
            }
            return true;
        }
        if(!walk(p,a,k,Vec3.atBottomCenterOf(here)))return true;
        if(task==Task.TUNNEL&&!clear&&(!w.isEmptyBlock(next.above())&&(!safeCut(w,next.above())||!soil(w.getBlockState(next.above()))&&!rock(w.getBlockState(next.above())))))return end(p,a,k,"通道上部受保护或有危险，已停工");
        if(!clear&&task!=Task.TUNNEL)return end(p,a,k,"前方有障碍，保留原方块");
        if(task==Task.TUNNEL&&!floor(w,next))return end(p,a,k,"前方没有安全落脚点");
        if(task==Task.BRIDGE){
            if(!bed.isAir()||w.getBlockEntity(ground)!=null||!ResourceWork.topVisible(a,here.below())
                ||!w.getEntities(null,new AABB(ground)).isEmpty())return end(p,a,k,"桥面位置受阻，已停工");
            var material=supply(bag);
            if(material.isEmpty())return resupply(p,a,bag,null)||pause(p,a,"搭桥缺圆石、深板岩圆石或木板");
            a.setXRot(65);WorkFeedback.work(a,"蹲下搭桥，先放方块再前进");
            if(progress++%5==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
            if(progress<9)return true;
            if(!w.setBlockAndUpdate(ground,((BlockItem)material.getItem()).getBlock().defaultBlockState()))
                return end(p,a,k,"放置失败，已停工");
            material.shrink(1);bag.setChanged();clear(a);return true;
        }
        var b=task==Task.ROAD?ground:w.isEmptyBlock(next)?next.above():next;
        var s=w.getBlockState(b);
        if(!(soil(s)||task==Task.TUNNEL&&rock(s))||!safeCut(w,b))
            return end(p,a,k,"遇到受保护方块、非天然材料或危险邻块，已停工");
        if(!ResourceWork.reaches(w,a,a.position(),b))return end(p,a,k,"目标被遮挡，已停工");
        var tool=implement(a,bag,s);
        if(tool==null)return resupply(p,a,bag,s)||pause(p,a,"挖石需要一把有耐久的镐");
        var material=task==Task.ROAD?supply(bag):ItemStack.EMPTY;
        if(task==Task.ROAD&&material.isEmpty())return resupply(p,a,bag,null)||pause(p,a,"铺路缺圆石、深板岩圆石或木板");
        if(!b.equals(breaking)||original!=s){clear(a);breaking=b;original=s;}
        a.setXRot(task==Task.ROAD?52:b.equals(next)?23:-28);
        int duration=Math.clamp((int)Math.ceil(30*s.getDestroySpeed(w,b)/Math.max(1,tool.getDestroySpeed(s))),8,100);
        if(progress%6==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        WorkFeedback.work(a,task==Task.ROAD?"更换表层路面":"逐块开挖通道");
        w.destroyBlockProgress(a.getId(),b,Math.min(9,progress*10/duration));
        if(++progress<duration)return true;
        var drops=net.minecraft.world.level.block.Block.getDrops(s,w,b,null,a,tool);
        if(!bag.canStore(a,drops))return pause(p,a,"背包装不下挖出的材料");
        if(task==Task.ROAD){
            if(!w.setBlockAndUpdate(b,((BlockItem)material.getItem()).getBlock().defaultBlockState()))
                return end(p,a,k,"路面无法更换");
            material.shrink(1);w.levelEvent(2001,b,net.minecraft.world.level.block.Block.getId(s));
        }else if(!w.destroyBlock(b,false,a,512))return end(p,a,k,"无法挖掘");
        if(!tool.isEmpty()&&tool.isDamageableItem())tool.hurtAndBreak(1,w,null,ignored->{});
        bag.deposit(a,drops);bag.setChanged();clear(a);return true;
    }
}


