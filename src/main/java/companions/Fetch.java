package companions;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import static companions.CompanionRoster.Kind;

/** Fetch jobs only. Reserve the original inventory and cap transfers at actual harvest drops. */
final class Fetch {
    private static final String KEY="fetch";
    private static final Map<Allay,Fetch> jobs=new WeakHashMap<>();
    private final BlockPos site;
    private final String dimension;
    private final Map<String,Integer> reserve=new TreeMap<>(), cargo=new TreeMap<>();
    private boolean returning;
    private int delivered;
    private Fetch(BlockPos site,String dimension){this.site=site;this.dimension=dimension;}
    private static String id(ItemStack s){return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();}
    private static boolean plain(ItemStack s){
        return !s.isEmpty() && ItemStack.isSameItemSameComponents(s,new ItemStack(s.getItem()));
    }
    private static WorkSites journal(Allay a){return WorkSites.of(a.level().getServer());}
    private void save(Allay a){
        var row=new ArrayList<>(List.of(dimension,""+site.asLong(),""+returning,""+delivered));
        reserve.forEach((key,n)->row.add("r "+key+" "+n));
        cargo.forEach((key,n)->row.add("c "+key+" "+n));
        journal(a).store(a.getUUID(),KEY,row);
    }
    static void stop(Allay a){
        jobs.remove(a);
        if(a.level().getServer()!=null)journal(a).clear(a.getUUID(),KEY);
    }
    static void begin(ServerPlayer p,Allay a,Kind k,BlockPos b,ResourceWork.Mode mode){
        var f=new Fetch(b,p.level().dimension().identifier().toString());
        for(var s:Packs.of(p.level().getServer()).bag(p.getUUID(),k).getItems())
            if(plain(s))f.reserve.merge(id(s),s.getCount(),Integer::sum);
        a.removeTag(ResourceWork.Mode.OFF.tag());
        a.addTag(mode.tag());
        jobs.put(a,f);
        f.save(a);
        WorkFeedback.ordered(a);
    }
    static BlockPos center(Allay a,ServerPlayer p){
        var f=jobs.get(a);
        return f==null?p.blockPosition():f.site;
    }
    static boolean far(Allay a,ServerPlayer p,BlockPos b,int limit){
        var f=jobs.get(a);
        return f==null?b.distToCenterSqr(p.position())>limit:b.distSqr(f.site)>36;
    }
    static boolean active(Allay a){return jobs.containsKey(a);}
    static void record(Allay a,List<ItemStack> drops){
        var f=jobs.get(a);
        if(f==null||f.returning)return;
        for(var s:drops)if(plain(s))f.cargo.merge(id(s),s.getCount(),Integer::sum);
        f.save(a);
    }
    static void complete(Allay a){
        var f=jobs.get(a);
        if(f==null)return;
        f.returning=true;
        f.save(a);
        Trail.release(a);
    }
    static boolean returning(ServerPlayer p,Allay a){
        var f=jobs.get(a);
        if(f==null){
            var row=journal(a).load(a.getUUID(),KEY);
            if(row.isEmpty())return false;
            try{
                f=new Fetch(BlockPos.of(Long.parseLong(row.get(1))),row.get(0));
                f.returning=Boolean.parseBoolean(row.get(2));
                f.delivered=Integer.parseInt(row.get(3));
                for(int i=4;i<row.size();i++){
                    var parts=row.get(i).split(" ");
                    (parts[0].equals("r")?f.reserve:f.cargo).put(parts[1],Integer.parseInt(parts[2]));
                }
                jobs.put(a,f);
            }catch(RuntimeException bad){ResourceWork.followOnly(a);return false;}
        }
        if(!f.dimension.equals(p.level().dimension().identifier().toString())){
            ResourceWork.followOnly(a);
            p.sendSystemMessage(Component.literal("维度变化，采送已停止，物品保留在伙伴背包里"));
            return false;
        }
        return f.returning;
    }
    static boolean deliver(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var f=jobs.get(a);
        WorkFeedback.begin(a,"返程交货");
        if(a.distanceTo(p)>4.5||!a.hasLineOfSight(p)){WorkFeedback.work(a,"正在把收获带回来");return false;}
        if(bag.busy()||p.isShiftKeyDown()){WorkFeedback.work(a,"交货暂停");return true;}
        if(a.tickCount%10!=0)return true;
        var inv=p.getInventory();
        boolean full=false;
        for(var s:bag.getItems()){
            if(s.isEmpty()||!f.cargo.containsKey(id(s))||!plain(s))continue;
            var key=id(s);
            int count=0;
            for(var x:bag.getItems())if(ItemStack.isSameItemSameComponents(x,s))count+=x.getCount();
            int left=Math.min(s.getCount(),Math.min(f.cargo.get(key),count-f.reserve.getOrDefault(key,0)));
            // Explicit main inventory slots avoid creative-mode deletion of overflow.
            for(int pass=0;pass<2&&left>0;pass++)for(int i=0;i<36&&left>0;i++){
                var dst=inv.getItem(i);
                if(pass==0?(dst.isEmpty()||!ItemStack.isSameItemSameComponents(dst,s)):!dst.isEmpty())continue;
                int n=Math.min(left,s.getMaxStackSize()-dst.getCount());
                if(n<=0)continue;
                if(dst.isEmpty())inv.setItem(i,s.copyWithCount(n));else dst.grow(n);
                s.shrink(n);left-=n;f.delivered+=n;
                f.cargo.put(key,f.cargo.get(key)-n);
            }
            if(left>0)full=true;
        }
        bag.sort();inv.setChanged();
        if(full){
            f.save(a);
            WorkFeedback.notice(p,a,"PLAYER_FULL","你的背包满了，余货我先保管，腾出位置再给你。");
            return false;
        }
        stop(a);
        if(f.delivered>0)Voices.say(a,Voices.Cue.WORK_DONE);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · 已交付 "+f.delivered+" 件，本次采送结束"));
        return false;
    }
}
