package companions;

import java.util.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static companions.CompanionRoster.Kind;

public final class Blueprint {
    public record Cell(BlockPos pos,BlockPos station,BlockState state){
        Cell(BlockPos b,BlockPos s){this(b,s,Blocks.COBBLESTONE.defaultBlockState());}
        Item item(){return state.getBlock().asItem();}
    }
    private static List<Cell> cottage(BlockPos start,Direction dir){
        var list=new ArrayList<Cell>();
        var side=dir.getClockWise();
        var center=start.relative(dir,3);
        var wood=Blocks.OAK_PLANKS.defaultBlockState();
        for(var c:plan(start,dir,0)){
            int y=c.pos.getY()-start.getY();
            if(y==2)continue;
            var delta=c.pos.subtract(center);
            int x=delta.getX()*side.getStepX()+delta.getZ()*side.getStepZ();
            int z=delta.getX()*dir.getStepX()+delta.getZ()*dir.getStepZ();
            boolean window=y==1&&(z==0||z==2&&x==0);
            list.add(new Cell(c.pos,c.station,window?Blocks.GLASS.defaultBlockState():wood));
        }
        for(int y=2;y<=4;y++){
            int radius=4-y;
            for(int x=-radius;x<=radius;x++)for(int z=-2;z<=2;z++){
                boolean slope=Math.abs(x)==radius&&radius>0;
                if(!slope&&radius>0&&Math.abs(z)!=2)continue;
                var state=slope?Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING,x<0?side:side.getOpposite()):wood;
                list.add(new Cell(center.relative(side,x).relative(dir,z).above(y),center.relative(side,Integer.signum(x)),state));
            }
        }
        var back=center.relative(dir);
        list.add(new Cell(back.relative(side,-1),center,Blocks.CRAFTING_TABLE.defaultBlockState()));
        list.add(new Cell(back.relative(side),center,Blocks.BARREL.defaultBlockState()));
        list.add(new Cell(back,center,Blocks.LANTERN.defaultBlockState()));
        list.add(new Cell(start.relative(dir),center,Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING,dir).setValue(DoorBlock.OPEN,true)));
        return list;
    }
    public static String cost(List<Cell> list){
        Map<Item,Integer> counts=new LinkedHashMap<>();
        for(var c:list)counts.merge(c.item(),1,Integer::sum);
        var parts=new StringJoiner(" ");
        counts.forEach((item,n)->parts.add(new ItemStack(item).getHoverName().getString()+"×"+n));
        return parts.toString();
    }
    public static List<Cell> plan(BlockPos start,Direction dir,int type){
        if(type==3)return cottage(start,dir);
        var cells=new ArrayList<Cell>();
        var side=dir.getClockWise();
        for(int h=0;h<(type==0?3:type==1?2:1);h++){
            int r=type==1?3:type==2?1:2;
            for(int z=1;z<=(type==1?1:5);z++)for(int x=-r;x<=r;x++){
                if(type==0&&h<2&&((Math.abs(x)<2&&z>1&&z<5)||(x==0&&z==1)))continue;
                var base=start.relative(dir,z).relative(side,x);
                var station=switch(type){
                    case 0 -> start.relative(dir,3).relative(side,Integer.signum(x));
                    case 1 -> start.relative(side,x);
                    default -> start.relative(dir,z);
                };
                cells.add(new Cell(type==2?base.below():base.above(h),station));
            }
        }
        return cells;
    }
    private static final Map<Allay,Blueprint> jobs=new WeakHashMap<>();
    private final UUID owner;
    private final net.minecraft.server.level.ServerLevel world;
    private final BlockPos origin;
    private final Direction direction;
    private final int type;
    private final List<Cell> cells;
    private final Map<BlockPos,net.minecraft.world.level.block.state.BlockState> expected=new HashMap<>();
    private final Set<BlockPos> done=new HashSet<>();
    private final Map<UUID,List<Cell>> tasks=new HashMap<>();
    private Blueprint(ServerPlayer p,BlockPos start,Direction dir,int type){
        world=p.level();owner=p.getUUID();origin=start.immutable();direction=dir;this.type=type;
        cells=plan(origin,dir,type);
    }
    static void shutdown(net.minecraft.server.MinecraftServer server){
        for(var a:new ArrayList<>(jobs.keySet()))if(a.level().getServer()==server)jobs.remove(a);
    }
    private static final String KEY="blueprint34";
    private String ground(){
        return expected.entrySet().stream().filter(e->e.getKey().getY()<origin.getY()&&!done.contains(e.getKey()))
            .sorted(Map.Entry.comparingByKey()).map(e->e.getKey().asLong()+"="+e.getValue())
            .collect(java.util.stream.Collectors.joining(";"));
    }
    private void save(){
        var ledger=WorkSites.of(world.getServer());
        if(tasks.isEmpty()||done.size()==cells.size()){ledger.clear(owner,KEY);return;}
        var row=new ArrayList<>(List.of(world.dimension().identifier().toString(),""+origin.asLong(),direction.name(),""+type,ground()));
        tasks.forEach((id,q)->{
            if(!q.isEmpty())row.add(id+":"+q.stream().map(c->""+cells.indexOf(c)).collect(java.util.stream.Collectors.joining(",")));
        });
        ledger.store(owner,KEY,row);
    }
    static void resume(ServerPlayer p){
        if(p.isSpectator()||!p.isAlive()||jobs.values().stream().anyMatch(j->j.owner.equals(p.getUUID())))return;
        var ledger=WorkSites.of(p.level().getServer());
        var row=ledger.load(p.getUUID(),KEY);
        if(row.isEmpty()||!row.getFirst().equals(p.level().dimension().identifier().toString()))return;
        try{
            var start=BlockPos.of(Long.parseLong(row.get(1)));
            if(p.distanceToSqr(Vec3.atCenterOf(start))>256)return;
            var job=new Blueprint(p,start,Direction.valueOf(row.get(2)),Integer.parseInt(row.get(3)));
            var crew=Team.builders(p,true);
            var members=new ArrayList<Allay>();
            for(var c:job.cells)job.done.add(c.pos);
            for(int i=5;i<row.size();i++){
                var part=row.get(i).split(":");
                var id=UUID.fromString(part[0]);
                var actor=crew.stream().filter(a->a.getUUID().equals(id)).findFirst().orElse(null);
                if(actor==null)return;
                members.add(actor);
                var q=new ArrayList<Cell>();
                for(var index:part[1].split(",")){
                    var c=job.cells.get(Integer.parseInt(index));
                    if(!job.done.remove(c.pos))throw new IllegalArgumentException();
                    q.add(c);
                }
                job.tasks.put(id,q);
            }
            if(members.isEmpty()||!job.valid(p)||!row.get(4).equals(job.ground())){
                Expedition.clearSaved(p);ledger.clear(p.getUUID(),KEY);fail(p,"现场已变，取消续建并保留现状");return;
            }
            for(var a:members){jobs.put(a,job);Expedition.resume(a,start);WorkFeedback.ordered(a);}
            p.sendSystemMessage(Component.literal("继续蓝图 · 已完成 "+job.done.size()+"/"+job.cells.size()));
        }catch(IllegalArgumentException|IndexOutOfBoundsException ex){
            Expedition.clearSaved(p);ledger.clear(p.getUUID(),KEY);fail(p,"蓝图记录无法读取，已停止施工");
        }
    }
    static BlockPos home(Allay a){return jobs.get(a).origin;}
    static boolean reserved(Allay a,BlockPos b){
        var j=jobs.get(a);
        return j!=null&&(j.expected.containsKey(b)||j.origin.below().equals(b));
    }
    static int spare(Allay a,Allay donor,Item item,int count){
        var j=jobs.get(a);
        if(j==null||j!=jobs.get(donor)||j.type!=3||a==donor)return 0;
        var q=j.tasks.get(donor.getUUID());
        if(q==null)return 0;
        int keep=(int)q.stream().filter(c->c.item()==item).count();
        boolean glass=q.stream().anyMatch(c->c.item()==Items.GLASS);
        boolean lamp=q.stream().anyMatch(c->c.item()==Items.LANTERN);
        if(item==Items.COAL||item==Items.CHARCOAL)keep=(glass?1:0)+(lamp?2:0);
        if(item==Items.COBBLESTONE&&(glass||lamp))keep=11;
        if((item==Items.RAW_IRON||item==Items.IRON_INGOT)&&lamp)keep=1;
        if(item==Items.IRON_NUGGET&&lamp)keep=8;
        if(item==Items.SAND&&glass)keep=3;
        if(item==Items.OAK_LOG||item==Items.OAK_PLANKS){
            int boards=12;
            for(var c:q){
                var out=c.item();
                boards+=out==Items.OAK_PLANKS?1:out==Items.OAK_STAIRS?2:out==Items.BARREL?9:
                        out==Items.CRAFTING_TABLE?4:out==Items.OAK_DOOR?6:0;
            }
            keep=q.isEmpty()?0:item==Items.OAK_LOG?(boards+3)/4:boards;
        }
        return Math.max(0,count-keep);
    }
    static boolean pending(Allay a){return jobs.containsKey(a);}
    static void stop(Allay a){
        var job=jobs.remove(a);
        if(job!=null){
            Trail.release(a);Depot.stop(a);Production.stop(a);Expedition.stop(a);ResourceWork.cancel(a);Smelting.stop(a);
            var rest=job.tasks.remove(a.getUUID());
            if(!job.tasks.isEmpty()&&!rest.isEmpty()){
                var next=job.tasks.values().iterator().next();
                next.addAll(rest);next.sort(Comparator.comparingInt(job.cells::indexOf));
            }
            job.save();
        }
    }
    private boolean valid(ServerPlayer p){
        var w=p.level();
        if(!p.mayBuild()||p.isSpectator()||!p.isAlive())return false;
        int r=type==1?3:type==2?1:2;
        for(int z=1;z<=(type==1?1:5);z++)for(int x=-r;x<=r;x++){
            var base=origin.relative(direction,z).relative(direction.getClockWise(),x);
            for(int h=-1;h<(type==3?5:type==0?3:2);h++){
                var b=base.above(h);
                if(w.isOutsideBuildHeight(b)||!w.hasChunkAt(b)||!w.getWorldBorder().isWithinBounds(b)||!w.mayInteract(p,b))return false;
                var s=w.getBlockState(b);
                if(done.contains(b)){
                    var target=cells.stream().filter(c->c.pos.equals(b)).findFirst().orElseThrow();
                    if(!s.is(target.state.getBlock()))return false;
                    if(s.is(Blocks.OAK_DOOR)&&(!w.getBlockState(b.above()).is(Blocks.OAK_DOOR)||s.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER))return false;
                    continue;
                }
                if(type==3&&done.contains(b.below())&&w.getBlockState(b.below()).is(Blocks.OAK_DOOR)&&s.is(Blocks.OAK_DOOR))continue;
                if(w.getBlockEntity(b)!=null||!s.getFluidState().isEmpty())return false;
                if(h<0){
                    if(!s.isSolidRender())return false;
                    if(type==2&&(!(s.is(Blocks.DIRT)||s.is(Blocks.GRASS_BLOCK))||PlacedResources.of(w).contains(b)))return false;
                }else if(!s.isAir())return false;
                var old=expected.putIfAbsent(b,s);
                if(old!=null&&!old.equals(s))return false;
            }
        }
        return true;
    }
    private static int fail(ServerPlayer p,String msg){p.sendSystemMessage(Component.literal(msg));return 0;}
    static int order(ServerPlayer p,String args){
        if(args.equals("memory"))return Expedition.report(p);
        if(args.equals("stop")){
            for(var a:new ArrayList<>(jobs.keySet()))if(jobs.get(a).owner.equals(p.getUUID()))stop(a);
            Expedition.clearSaved(p);
            WorkSites.of(p.level().getServer()).clear(p.getUUID(),KEY);
            p.sendSystemMessage(Component.literal("蓝图已停工，保留已建部分和背包余料"));return 1;
        }
        var parts=args.split("_");
        if(parts.length!=3||!parts[0].matches("[0123]")||!parts[1].matches("[0123]"))return 0;
        if(!parts[2].equals(Long.toString(p.blockPosition().asLong())))return fail(p,"起点已变，请重新预览");
        if(!WorkSites.of(p.level().getServer()).load(p.getUUID(),KEY).isEmpty()||jobs.values().stream().anyMatch(j->j.owner.equals(p.getUUID())))return fail(p,"请先停止上一张蓝图");
        var job=new Blueprint(p,p.blockPosition(),List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST).get(Integer.parseInt(parts[1])),Integer.parseInt(parts[0]));
        if(!job.valid(p))return fail(p,"占地不安全，请选平整空地。道路仅替换未受保护的草方块和泥土");
        var crew=Team.builders(p);
        if(crew.isEmpty())return fail(p,"附近没有空闲跟随的伙伴");
        int i=0;
        for(var a:crew){
            ResourceWork.followOnly(a);jobs.put(a,job);job.tasks.put(a.getUUID(),new ArrayList<>());
            Voices.say(a,Voices.Cue.ORDER);
            WorkFeedback.ordered(a);
        }
        for(var cell:job.cells){
            int index=(cell.item()==Items.GLASS||cell.item()==Items.LANTERN)?0:i%crew.size();
            job.tasks.get(crew.get(index).getUUID()).add(cell);i++;
        }
        job.save();
        if(job.type==3)Expedition.base(p,job.origin);
        p.sendSystemMessage(Component.literal(crew.size()+" 人施工 · "+cost(job.cells)));
        return 1;
    }

    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var job=jobs.get(a);
        if(job.world!=p.level()||!job.owner.equals(p.getUUID())){stop(a);return false;}
        return job.step(p,a,k,bag);
    }
    private boolean step(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var queue=tasks.get(a.getUUID());
        WorkFeedback.begin(a,"蓝图 "+done.size()+"/"+cells.size());
        if(queue.isEmpty()){Voices.say(a,Voices.Cue.WORK_DONE);stop(a);WorkFeedback.idle(a,"跟随","分工完成");return false;}
        if(p.isShiftKeyDown()||bag.busy()||p.distanceToSqr(Vec3.atCenterOf(origin))>256){
            WorkFeedback.work(a,"暂停 · 靠近起点、松开潜行并关闭背包");return true;
        }
        if(a.tickCount%20==0&&!valid(p)){p.sendSystemMessage(Component.literal("施工区域发生变化或无法操作"));order(p,"stop");return false;}
        if(Smelting.pending(a)){Smelting.tick(p,a,k,bag);return true;}
        if(type==3&&ResourceWork.buildingMine(p,a,k,bag))return true;
        if(type==3&&ResourceWork.buildingTree(a)){ResourceWork.buildingOak(p,a,k,bag);return true;}
        if(type==3&&Expedition.tick(p,a,k,bag))return true;
        var cell=queue.getFirst();var b=cell.pos;var w=p.level();
        var item=cell.item();
        java.util.function.Predicate<ItemStack> match=s->s.is(item)&&!s.isEmpty()&&s.getComponentsPatch().isEmpty();
        var material=bag.getItems().stream().filter(match).findFirst().orElse(null);
        if(material==null){
            int qty=(int)queue.stream().filter(c->c.item()==item).count();
            if(Depot.supply(p,a,bag,match,qty))return true;
            if(type==3&&Team.material(p,a,bag,item,qty))return true;
            if(type==3){Production.make(p,a,k,bag,item,qty,origin);return true;}
            WorkFeedback.notice(p,a,"BLUE_MAT","缺"+new ItemStack(item).getHoverName().getString()+" × "+qty);
            return true;
        }
        if(a.position().distanceToSqr(Vec3.atBottomCenterOf(cell.station))>.49||Trail.approaching(a)){
            if(!Trail.returnTo(p,a,k,cell.station))WorkFeedback.notice(p,a,"BLUE_PATH","到不了施工位，请清理通路");
            return true;
        }
        Trail.release(a);
        if(type==3||type==0){
            var delta=Vec3.atBottomCenterOf(cell.station).subtract(a.position()).multiply(1,0,1);
            if(delta.lengthSqr()>.0225){
                a.move(net.minecraft.world.entity.MoverType.SELF,delta.normalize().scale(.12));return true;
            }
        }
        if(a.tickCount%9!=0)return true;
        if(!valid(p)){p.sendSystemMessage(Component.literal("施工区域发生变化或无法操作"));order(p,"stop");return false;}
        if(type!=2&&!w.getEntities((net.minecraft.world.entity.Entity)null,new AABB(b).expandTowards(0,item==Items.OAK_DOOR?1:0,0),e->e.isAlive()&&!e.isSpectator()&&e.isPickable()).isEmpty()){
            WorkFeedback.notice(p,a,"BLUE_BLOCK","施工位被挡住了");return true;
        }
        if(type==3){
            int layer=b.getY()-origin.getY();
            if(layer>=2&&cells.stream().anyMatch(c->c.pos.getY()<b.getY()&&c.item()!=Items.OAK_DOOR&&
                (c.item()==Items.OAK_PLANKS||c.item()==Items.GLASS||c.item()==Items.OAK_STAIRS)&&!done.contains(c.pos)))return true;
            if(item==Items.OAK_DOOR&&done.size()!=cells.size()-1)return true;
            if(!cell.state.canSurvive(w,b))return true;
        }
        if(type==0&&b.getY()==origin.getY()+2&&done.size()<cells.size()-25){WorkFeedback.work(a,"等待墙体完成");return true;}
        if(type!=2&&b.getY()==origin.getY()+1&&!done.contains(b.below()))return true;
        var drops=type==2?Block.getDrops(w.getBlockState(b),w,b,null,a,ItemStack.EMPTY):List.<ItemStack>of();
        if(!bag.canStore(a,drops)){WorkFeedback.notice(p,a,"BLUE_FULL","背包装不下路面掉落物");return true;}
        if(item==Items.OAK_DOOR){
            if(!w.setBlock(b,cell.state,2))return true;
            if(!w.setBlockAndUpdate(b.above(),cell.state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER))){
                w.setBlockAndUpdate(b,Blocks.AIR.defaultBlockState());return true;
            }
        }else if(!w.setBlockAndUpdate(b,cell.state))return true;
        material.shrink(1);bag.deposit(a,drops);bag.setChanged();
        a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        done.add(b);queue.removeFirst();save();
        if(done.size()==cells.size())p.sendSystemMessage(Component.literal("蓝图完工 · 已铺设 "+done.size()+" 件材料"));
        return true;
    }
}
