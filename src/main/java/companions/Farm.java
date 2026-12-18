package companions;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.AABB;
import static companions.CompanionRoster.*;

final class Farm {
    private enum Plant {
        WHEAT(Blocks.WHEAT,Items.WHEAT_SEEDS,"小麦"),CARROTS(Blocks.CARROTS,Items.CARROT,"胡萝卜"),
        POTATOES(Blocks.POTATOES,Items.POTATO,"马铃薯"),BEETS(Blocks.BEETROOTS,Items.BEETROOT_SEEDS,"甜菜");
        final Block crop;final Item seed;final String name;
        Plant(Block crop,Item seed,String name){this.crop=crop;this.seed=seed;this.name=name;}
    }
    private static final String KEY="farm";
    private static final Map<Allay,Farm> jobs=new WeakHashMap<>();
    private final BlockPos center;
    private final Plant plant;
    private final String dimension;
    private int next,cursor,steps,tryTool;
    private Farm(BlockPos center,Plant plant,String dim){this.center=center;this.plant=plant;dimension=dim;}
    private static WorkSites log(Allay a){return WorkSites.of(a.level().getServer());}
    static boolean pending(Allay a){return jobs.containsKey(a)||!log(a).load(a.getUUID(),KEY).isEmpty();}
    static void stop(Allay a){
        if(jobs.remove(a)!=null)Trail.release(a);
        if(a.level().getServer()!=null)log(a).clear(a.getUUID(),KEY);
    }
    static int fail(ServerPlayer p,String message){p.sendSystemMessage(Component.literal(message));return 0;}
    static int order(ServerPlayer p,Kind k,String crop,String heading,String start){
        var w=p.level();var save=CompanionSave.of(w.getServer());var e=save.find(k);
        if(e==null||!p.getUUID().equals(e.owner())||!(w.getEntity(e.entity()) instanceof Allay a)
            ||!a.isAlive()||p.isSpectator()||!p.mayBuild()||a.distanceTo(p)>8||!a.onGround()||a.isInWater())
            return fail(p,"请让自己的伙伴在附近的平地上站稳");
        if(!Long.toString(a.blockPosition().asLong()).equals(start))return fail(p,"起点已变，请让伙伴原地等待后再选田地");
        if(Pillar.pending(a)||CraftOrders.pending(a)||Smelting.pending(a)||Bench.pending(a)
            ||Packs.of(w.getServer()).bag(p.getUUID(),k).busy())return fail(p,"请先关闭背包，等制作和收尾工作结束");
        Plant type;Direction dir;
        try{type=Plant.valueOf(crop.toUpperCase(Locale.ROOT));dir=Direction.valueOf(heading.toUpperCase(Locale.ROOT));}
        catch(IllegalArgumentException bad){return fail(p,"作物或方向无效");}
        if(!dir.getAxis().isHorizontal())return fail(p,"请选择水平方向");
        var center=a.blockPosition().relative(dir,2).below();
        String dim=w.dimension().identifier().toString();
        for(var other:Kind.values()){
            var entry=save.find(other);
            if(entry==null||other==k)continue;
            var row=log(a).load(entry.entity(),KEY);
            if(row.size()!=3||!dim.equals(row.get(0)))continue;
            var diff=BlockPos.of(Long.parseLong(row.get(1))).subtract(center);
            if(diff.getY()==0&&Math.abs(diff.getX())<3&&Math.abs(diff.getZ())<3)return fail(p,"这里和姐妹的农田重叠了");
        }
        var job=new Farm(center,type,dim);
        boolean good=false;
        for(int i=0;i<9;i++)if(job.allowed(p,job.cell(i))){good=true;break;}
        if(!good)return fail(p,"田里没有合适的位置，检查水源、光照、土壤和保护");
        ResourceWork.followOnly(a);Trail.stop(a);
        save.update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        jobs.put(a,job);log(a).store(a.getUUID(),KEY,List.of(dim,""+center.asLong(),type.name()));
        Voices.say(a,Voices.Cue.ORDER);
        WorkFeedback.ordered(a);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · 照料"+type.name+"田，中心 "+center.toShortString()+"，跟随可停止"));
        return 1;
    }
    private BlockPos cell(int i){return center.offset(i%3-1,0,i/3-1);}
    private boolean allowed(ServerPlayer p,BlockPos b){
        var w=p.level();var top=b.above();
        if(!w.hasChunkAt(b)||!w.getWorldBorder().isWithinBounds(b)||!w.mayInteract(p,b)||!w.mayInteract(p,top)
            ||PlacedResources.of(w).contains(b)||PlacedResources.of(w).contains(top)
            ||w.getBlockEntity(b)!=null||w.getBlockEntity(top)!=null||!w.isEmptyBlock(top.above())
            ||w.getRawBrightness(top,0)<9&&!w.canSeeSky(top))return false;
        var ground=w.getBlockState(b);
        if(!ground.is(Blocks.FARMLAND)&&!ground.is(Blocks.DIRT)&&!ground.is(Blocks.GRASS_BLOCK))return false;
        if(!w.isEmptyBlock(top)&&!w.getBlockState(top).is(plant.crop))return false;
        for(var water:BlockPos.betweenClosed(b.offset(-4,0,-4),b.offset(4,1,4)))
            if(w.hasChunkAt(water)&&w.getFluidState(water).is(FluidTags.WATER))return true;
        return false;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var job=jobs.get(a);
        if(job==null){
            var row=log(a).load(a.getUUID(),KEY);
            try{job=new Farm(BlockPos.of(Long.parseLong(row.get(1))),Plant.valueOf(row.get(2)),row.get(0));jobs.put(a,job);}
            catch(RuntimeException bad){stop(a);return false;}
        }
        if(!job.dimension.equals(p.level().dimension().identifier().toString())){stop(a);return false;}
        return job.run(p,a,k,bag);
    }
    private boolean run(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var w=p.level();WorkFeedback.begin(a,"农田 · "+plant.name);
        if(!p.mayBuild()||p.isShiftKeyDown()||bag.busy()||center.distToCenterSqr(p.position())>144||!w.hasChunkAt(center)){
            Trail.release(a);WorkFeedback.work(a,"暂停照料，回到田边、关闭背包并站起后继续");return false;
        }
        if(a.tickCount<next)return true;
        int growing=0;String reason="没有可耕地，检查水、光照和保护";
        for(int i=0;i<9;i++){
            var b=cell(cursor);var pos=b.above();
            if(!allowed(p,b)){advance();continue;}
            var soil=w.getBlockState(b);var s=w.getBlockState(pos);
            boolean harvest=s.is(plant.crop);
            if(harvest&&!((CropBlock)plant.crop).isMaxAge(s)){growing++;advance();continue;}
            var seed=bag.getItems().stream().filter(x->x.is(plant.seed)&&!x.isEmpty()&&x.getComponentsPatch().isEmpty()).findFirst().orElse(ItemStack.EMPTY);
            if(!harvest&&seed.isEmpty()){
                int missing=0;
                for(int j=0;j<9;j++)if(w.isEmptyBlock(cell(j).above())&&allowed(p,cell(j)))missing++;
                if(Depot.supply(p,a,bag,x->x.is(plant.seed)&&x.getComponentsPatch().isEmpty(),missing))return true;
                reason="缺"+plant.name+"种植材料，按 B 补充";advance();continue;}
            boolean till=!soil.is(Blocks.FARMLAND);
            if(till&&(harvest||!w.getEntities(null,new AABB(pos)).isEmpty())){reason="等田面空出来再开垦";advance();continue;}
            var hoe=a.getMainHandItem();
            if(!ResourceWork.usable(hoe,ResourceWork.Mode.GATHER,soil))
                hoe=bag.getItems().stream().filter(x->ResourceWork.usable(x,ResourceWork.Mode.GATHER,soil)).findFirst().orElse(ItemStack.EMPTY);
            if(till&&hoe.isEmpty()){
                if(Depot.supply(p,a,bag,x->ResourceWork.usable(x,ResourceWork.Mode.GATHER,soil),1))return true;
                if(a.tickCount>=tryTool){
                    tryTool=a.tickCount+60;
                    if(CraftOrders.startTool(p,a,k,bag,ResourceWork.Mode.GATHER,soil)==null)return true;
                }
                reason="缺锄头或制锄材料，按 B 补充";advance();continue;
            }
            var aim=harvest?pos:b;
            if(Trail.approaching(a)||!(harvest?ResourceWork.reaches(w,a,a.position(),pos):ResourceWork.topVisible(a,b))){
                if(++steps<110&&Trail.approach(p,a,k,aim)){WorkFeedback.work(a,"走到田边");return true;}
                reason="地块暂时够不到";advance();continue;
            }
            Trail.release(a);
            var delta=net.minecraft.world.phys.Vec3.atCenterOf(aim).subtract(a.position());
            float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
            a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);a.setXRot(35);
            a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);next=a.tickCount+10;
            if(harvest){
                if(ResourceWork.harvest(p,a,bag,pos,hoe))WorkFeedback.work(a,"收获并补种"+plant.name);
            }else if(till){
                if(w.setBlockAndUpdate(b,Blocks.FARMLAND.defaultBlockState())){
                    hoe.hurtAndBreak(1,w,null,ignored->{});bag.setChanged();
                    WorkFeedback.work(a,"开垦土壤");return true;
                }
            }else if(plant.crop.defaultBlockState().canSurvive(w,pos)&&w.setBlockAndUpdate(pos,plant.crop.defaultBlockState())){
                seed.shrink(1);bag.sort();WorkFeedback.work(a,"播种"+plant.name);
            }
            advance();return true;
        }
        if(Depot.send(p,a))return true;
        next=a.tickCount+30;
        WorkFeedback.work(a,growing>0?"生长中 "+growing+"/9"+(growing<9?" · "+reason:""):reason);
        return true;
    }
    private void advance(){cursor=(cursor+1)%9;steps=0;}
}
