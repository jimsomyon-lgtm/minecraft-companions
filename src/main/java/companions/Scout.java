package companions;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;
import static companions.CompanionRoster.Kind;

/** A bounded survey. Only record a site after walking into line of sight. */
final class Scout {
    private static final Map<Allay,Scout> active=new WeakHashMap<>();
    private static final String KEY="survey";
    private final BlockPos origin;
    private final ResourceWork.Mode request;
    private int cursor, attempts, walking;
    private BlockPos target;
    private boolean fetch;
    private static final List<BlockPos> offsets=BlockPos.betweenClosedStream(-14,-4,-14,14,4,14)
        .filter(b->b.distSqr(BlockPos.ZERO)<=196).map(BlockPos::immutable)
        .sorted(Comparator.comparingDouble(b->b.distSqr(BlockPos.ZERO))).toList();
    private Scout(BlockPos start,ResourceWork.Mode type){origin=start;request=type;}
    static boolean pending(Allay a){return active.containsKey(a);}
    static void stop(Allay a){if(active.remove(a)!=null)Trail.release(a);}
    static int start(ServerPlayer p,Allay a,Kind k,String action){
        var w=p.level();
        var sites=WorkSites.of(w.getServer());
        if(action.equals("spot")){
            var row=sites.load(a.getUUID(),KEY);
            String msg="还没有记下资源点";
            if(row.size()==3){
                var pos=BlockPos.of(Long.parseLong(row.get(1)));
                msg=" "+pos.toShortString()+" · "+row.get(0);
                if(w.dimension().identifier().toString().equals(row.get(0)) && w.hasChunkAt(pos)
                    && (!w.getBlockState(pos).getBlock().getDescriptionId().equals(row.get(2)) || ResourceWork.survey(w,pos,ResourceWork.Mode.AUTO)==null))msg+="（已失效）";
            }
            var line=Component.literal(Companions.name(k)+" · ");
            if(row.size()==3)line.append(Component.translatable(row.get(2)));
            p.sendSystemMessage(line.append(msg));
            return 1;
        }
        if(Pillar.busy(a)){
            p.sendSystemMessage(Component.literal("请等安全下柱后再探索"));return 0;
        }
        boolean fetch=action.startsWith("fetch");
        if(fetch)action=action.substring(5);
        ResourceWork.followOnly(a);
        CompanionSave.of(w.getServer()).update(k,Companions.snapshot(a,p.getUUID(),CompanionRoster.Mode.FOLLOW));
        var type=switch(action){case "trees"->ResourceWork.Mode.WOOD;case "ores"->ResourceWork.Mode.MINE;default->ResourceWork.Mode.GATHER;};
        active.put(a,new Scout(a.blockPosition(),type));
        active.get(a).fetch=fetch;
        Voices.say(a,Voices.Cue.ORDER);
        WorkFeedback.begin(a,fetch?"采送 · 搜索":"探索");
        return 1;
    }
    private static boolean finish(ServerPlayer p,Allay a,Kind k,String msg){
        stop(a);
        WorkFeedback.idle(a,"跟随",msg);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · "+msg));
        return false;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k){
        var s=active.get(a);
        var w=p.level();
        if(p.isShiftKeyDown()){WorkFeedback.work(a,"探索暂停");return true;}
        if(a.distanceTo(p)>26)return finish(p,a,k,"离你太远，先回来");
        if(s.target==null){
            WorkFeedback.work(a,"正在寻找"+label(s.request));
            for(int n=0;n<96 && s.cursor<offsets.size();n++){
                var b=s.origin.offset(offsets.get(s.cursor++));
                if(!w.getWorldBorder().isWithinBounds(b)||!w.hasChunkAt(b.offset(-6,0,-6))
                    ||!w.hasChunkAt(b.offset(6,0,6))||!w.hasChunkAt(b.offset(6,0,-6))||!w.hasChunkAt(b.offset(-6,0,6)))continue;
                if(ResourceWork.survey(w,b,s.request)!=null){s.target=b;s.walking=0;break;}
            }
            if(s.target==null){
                if(s.cursor<offsets.size())return true;
                return finish(p,a,k,"附近没有可到达的"+label(s.request));
            }
        }
        var b=s.target;
        if(Trail.approaching(a)){Trail.approach(p,a,k,b);return true;}
        if(w.hasChunkAt(b)&&ResourceWork.survey(w,b,s.request)!=null){
            if(ResourceWork.reaches(w,a,a.position(),b)){
                Expedition.remember(p,b);
                var name=w.getBlockState(b).getBlock().getDescriptionId();
                WorkSites.of(w.getServer()).store(a.getUUID(),KEY,List.of(w.dimension().identifier().toString(),Long.toString(b.asLong()),name));
                stop(a);
                if(s.fetch){
                    Fetch.begin(p,a,k,b,s.request);
                    p.sendSystemMessage(Component.literal(Companions.name(k)+" · 在 "+b.toShortString()+" 找到"+label(s.request)+"，开始采送"));
                    return true;
                }
                Voices.say(a,Voices.Cue.WORK_DONE);
                WorkFeedback.idle(a,"跟随","已记录"+label(s.request));
                p.sendSystemMessage(Component.literal(Companions.name(k)+" · 发现").append(Component.translatable(name)).append(" "+b.toShortString()+"，回来啦"));
                return false;
            }
            WorkFeedback.work(a,"前往"+label(s.request)+" "+b.toShortString());
            if(++s.walking<=240 && Trail.approach(p,a,k,b))return true;
        }
        Trail.release(a);s.target=null;
        if(++s.attempts>=12)return finish(p,a,k,"多处目标无法到达，先回来");
        return true;
    }
    private static String label(ResourceWork.Mode type){
        return type==ResourceWork.Mode.WOOD?"树木":type==ResourceWork.Mode.MINE?"露天矿石":"成熟作物";
    }
}
