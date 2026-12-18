package companions;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static companions.CompanionRoster.Kind;
import static net.minecraft.world.item.Items.*;

/** A shared, dimension-specific cache of leads. A lead never authorizes a block break. */
final class Expedition {
    private static final List<Item> ITEMS=List.of(OAK_LOG,SAND,COBBLESTONE,COAL,RAW_IRON);
    private static final List<String> LABELS=List.of("橡树","沙地","石头","煤矿","铁矿");
    private static final Map<Allay,Expedition> trips=new WeakHashMap<>();
    private static final Map<Allay,Integer> retry=new WeakHashMap<>();
    private static final List<BlockPos> scan=BlockPos.betweenClosedStream(-24,-4,-24,24,4,24)
        .map(BlockPos::immutable).filter(q->q.distSqr(BlockPos.ZERO)<=576)
        .sorted(Comparator.comparingDouble(q->q.distSqr(BlockPos.ZERO))).toList();
    private static final String TRIP="expedition37";
    private final Item item;
    private final BlockPos home;
    private BlockPos target;
    private int cursor,walking,goal,before;
    private boolean returning,harvesting;
    private Expedition(Item i,BlockPos origin){item=i;home=origin;}
    private static String key(ServerPlayer p,String name){
        return "sites37/"+p.level().dimension().identifier()+"/"+name;
    }
    private static WorkSites log(ServerPlayer p){return WorkSites.of(p.level().getServer());}
    static void base(ServerPlayer p,BlockPos pos){
        log(p).store(p.getUUID(),key(p,"base"),List.of(pos.toShortString()));
    }
    private static boolean matches(ServerPlayer p,BlockPos b,Item i){
        var w=p.level();
        if(w.isOutsideBuildHeight(b)||!w.hasChunkAt(b)||!w.getWorldBorder().isWithinBounds(b))return false;
        var s=w.getBlockState(b);
        boolean ok=i==OAK_LOG?s.is(Blocks.OAK_LOG):i==SAND?s.is(Blocks.SAND):i==COBBLESTONE?s.is(Blocks.STONE):
                i==COAL?s.is(Blocks.COAL_ORE)||s.is(Blocks.DEEPSLATE_COAL_ORE):
                s.is(Blocks.IRON_ORE)||s.is(Blocks.DEEPSLATE_IRON_ORE);
        return ok&&!PlacedResources.of(w).contains(b)&&w.mayInteract(p,b);
    }
    private static String category(ServerPlayer p,Item i){return key(p,LABELS.get(ITEMS.indexOf(i)));}
    private static List<BlockPos> known(ServerPlayer p,Item i){
        var sites=log(p);var key=category(p,i);
        var old=sites.load(p.getUUID(),key);
        var result=new ArrayList<BlockPos>();
        for(var token:old)try{
            var b=BlockPos.of(Long.parseLong(token));
            if(!p.level().hasChunkAt(b)||matches(p,b,i))result.add(b);
        }catch(NumberFormatException ignored){}
        if(old.size()!=result.size())sites.store(p.getUUID(),key,result.stream().map(b->""+b.asLong()).toList());
        return result;
    }
    static void remember(ServerPlayer p,BlockPos b){
        for(var i:ITEMS)if(matches(p,b,i)){
            var key=category(p,i);
            var list=new ArrayList<>(log(p).load(p.getUUID(),key));
            var value=""+b.asLong();
            if(list.contains(value))return;
            list.addFirst(value);
            log(p).store(p.getUUID(),key,list.subList(0,Math.min(24,list.size())));
            return;
        }
    }
    static int report(ServerPlayer p){
        var base=log(p).load(p.getUUID(),key(p,"base"));
        p.sendSystemMessage(Component.literal("共享资源记忆 · 最近木屋起点 "+(base.isEmpty()?"未记录":base.getFirst())));
        for(var i:ITEMS){
            var points=known(p,i);
            points.sort(Comparator.comparingDouble(b->b.distToCenterSqr(p.position())));
            String nearest=points.isEmpty()?"暂无":points.getFirst().toShortString()+" · 共 "+points.size()+" 处";
            p.sendSystemMessage(Component.literal(LABELS.get(ITEMS.indexOf(i))+"  "+nearest));
        }
        return 1;
    }
    static void seek(ServerPlayer p,Allay a,Item i,int goal){
        if(retry.getOrDefault(a,0)>a.tickCount||trips.containsKey(a))return;
        var job=new Expedition(i,Blueprint.home(a));
        job.goal=goal;trips.put(a,job);
        Trail.release(a);
        var points=known(p,i);
        points.sort(Comparator.comparingDouble(b->b.distSqr(job.home)));
        for(var b:points)if(job.candidate(p,a,b)){
            job.choose(p,a,b,true);break;
        }
    }
    private boolean candidate(ServerPlayer p,Allay a,BlockPos b){
        if(b.distSqr(home)>576||Math.abs(b.getY()-home.getY())>4||!matches(p,b,item)||Blueprint.reserved(a,b))return false;
        for(var entry:trips.entrySet())if(entry.getKey()!=a&&entry.getKey().level()==p.level()&&b.equals(entry.getValue().target))return false;
        if(item==SAND)return Production.sandSafe(p,a,b);
        return ResourceWork.canExplore(p,a,b,item);
    }
    private void choose(ServerPlayer p,Allay a,BlockPos b,boolean cached){
        target=b.immutable();
        remember(p,b);
        log(p).store(a.getUUID(),TRIP,List.of(""+home.asLong(),""+ITEMS.indexOf(item)));
        p.sendSystemMessage(Component.literal(a.getName().getString()+(cached?" · 按记忆前往":" · 外出寻找")+LABELS.get(ITEMS.indexOf(item))+" "+b.toShortString()));
    }
    static boolean permits(Allay a,BlockPos b){
        var t=trips.get(a);
        return t!=null&&t.harvesting&&b.equals(t.target)&&Blueprint.pending(a);
    }
    static void stop(Allay a){
        trips.remove(a);retry.remove(a);
        WorkSites.of(a.level().getServer()).clear(a.getUUID(),TRIP);
    }
    static void clearSaved(ServerPlayer p){
        var roster=CompanionSave.of(p.level().getServer());
        for(var k:Kind.values()){
            var e=roster.find(k);
            if(e!=null&&p.getUUID().equals(e.owner()))log(p).clear(e.entity(),TRIP);
        }
    }
    static boolean away(Allay a){return !WorkSites.of(a.level().getServer()).load(a.getUUID(),TRIP).isEmpty();}
    static void resume(Allay a,BlockPos origin){
        var row=WorkSites.of(a.level().getServer()).load(a.getUUID(),TRIP);
        if(row.size()!=2||!row.getFirst().equals(""+origin.asLong()))return;
        try{
            var trip=new Expedition(ITEMS.get(Integer.parseInt(row.get(1))),origin);
            trip.returning=true;trips.put(a,trip);Trail.release(a);
        }catch(NumberFormatException|IndexOutOfBoundsException ex){stop(a);}
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var t=trips.get(a);
        if(t==null)return false;
        t.step(p,a,k,bag);return true;
    }
    private int count(Packs.Bag bag){
        return bag.getItems().stream().filter(s->s.is(item)&&s.getComponentsPatch().isEmpty()).mapToInt(ItemStack::getCount).sum();
    }
    private void back(Allay a){
        returning=true;walking=0;Trail.release(a);
    }
    private void step(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        String label=LABELS.get(ITEMS.indexOf(item));
        if(returning){
            WorkFeedback.work(a,"返回木屋工地 "+home.toShortString());
            if(!Trail.approaching(a)&&a.position().distanceToSqr(Vec3.atBottomCenterOf(home))<1.5){
                Trail.release(a);stop(a);known(p,item);return;
            }
            if(!Trail.returnTo(p,a,k,home)){
                if(a.position().distanceToSqr(Vec3.atBottomCenterOf(home))<=6.25){Trail.release(a);stop(a);known(p,item);return;}
                WorkFeedback.notice(p,a,"BASE_BLOCKED","回工地的路被挡住了，请检查 "+home.toShortString());}
            return;
        }
        if(target==null){
            WorkFeedback.work(a,"搜索附近的"+label);
            for(int n=0;n<384&&cursor<scan.size();n++){
                var b=home.offset(scan.get(cursor++));
                if(candidate(p,a,b)){choose(p,a,b,false);break;}
            }
            if(target==null&&cursor==scan.size()){
                stop(a);retry.put(a,a.tickCount+160);
                WorkFeedback.notice(p,a,"NO_SITE_"+label,"工地 24 格内没找到可用的"+label+"，请补给或清理通路");
            }
            return;
        }
        if(harvesting){
            if(item==SAND&&Production.digRemote(p,a,k,bag,home,target))return;
            int have=count(bag);
            if(item!=OAK_LOG&&have>before&&have<goal){
                var points=known(p,item);
                points.sort(Comparator.comparingDouble(b->b.distToCenterSqr(a.position())));
                for(var b:points)if(b.distSqr(target)<=49&&candidate(p,a,b)){
                    Trail.release(a);target=b;walking=0;harvesting=false;return;
                }
            }
            back(a);return;
        }
        WorkFeedback.work(a,"前往"+label+" "+target.toShortString());
        if(!matches(p,target,item)||++walking>360){
            ResourceWork.avoid(a,target);back(a);return;
        }
        if(Trail.approaching(a)||!(item==SAND?ResourceWork.topVisible(a,target):ResourceWork.reaches(p.level(),a,a.position(),target))){
            if(!Trail.approach(p,a,k,target)){ResourceWork.avoid(a,target);back(a);}
            return;
        }
        Trail.release(a);
        if(!candidate(p,a,target)){ResourceWork.avoid(a,target);back(a);return;}
        int radius=item==OAK_LOG?5:3;
        for(var q:BlockPos.betweenClosed(target.offset(-radius,-1,-radius),target.offset(radius,1,radius))){
            if(q.equals(target)||!candidate(p,a,q))continue;
            remember(p,q);
        }
        before=count(bag);harvesting=true;
        if(item!=SAND)ResourceWork.beginRemote(p,a,bag,target,item);
    }
}

