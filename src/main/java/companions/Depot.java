package companions;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.Kind;

final class Depot {
    private enum Bin {
        WOOD("木材"), MINE("矿物"), GATHER("农产"), SUPPLY("补给");
        final String label;
        Bin(String label){this.label=label;}
        String key(){return "depot."+name();}
    }
    private record Address(String dimension,BlockPos pos,String mark){}
    private static final String CARGO="depot.cargo";
    private static final Map<Allay,Depot> visits=new WeakHashMap<>();
    private static final Map<Allay,Integer> retry=new WeakHashMap<>();
    private final Bin bin;
    private final Address address;
    private final Predicate<ItemStack> need;
    private final int quantity;
    private int steps,wait;
    private Depot(Bin bin,Address address,Predicate<ItemStack> need,int quantity){
        this.bin=bin;this.address=address;this.need=need;this.quantity=quantity;
    }
    private static WorkSites log(Allay a){return WorkSites.of(a.level().getServer());}
    private static WorkSites log(ServerPlayer p){return WorkSites.of(p.level().getServer());}
    private static Address address(ServerPlayer p,Bin bin){
        var row=log(p).load(p.getUUID(),bin.key());
        if(row.size()!=3)return null;
        try{return new Address(row.get(0),BlockPos.of(Long.parseLong(row.get(1))),row.get(2));}
        catch(NumberFormatException bad){return null;}
    }
    private static ChestBlockEntity chest(ServerPlayer p,BlockPos b){
        var w=p.level();
        if(!p.isAlive()||p.isSpectator()||!p.mayBuild()||!w.hasChunkAt(b)||!w.getWorldBorder().isWithinBounds(b)
            ||!w.mayInteract(p,b)||!w.getBlockState(b).is(Blocks.CHEST)
            ||w.getBlockState(b).getValue(ChestBlock.TYPE)!=ChestType.SINGLE
            ||!(w.getBlockEntity(b) instanceof ChestBlockEntity c)||c.isRemoved()||c.getLootTable()!=null
            ||c.isLocked()||!c.canOpen(p)||ChestBlock.isChestBlockedAt(w,b)||ChestBlockEntity.getOpenCount(w,b)>0)return null;
        return c;
    }
    private static int message(ServerPlayer p,String text){p.sendSystemMessage(Component.literal(text));return 0;}
    static int bind(ServerPlayer p,String action,String position){
        if(action.equals("list")){
            for(var bin:Bin.values()){
                var addr=address(p,bin);
                message(p,bin.label+"箱 · "+(addr==null?"未绑定":addr.pos.toShortString()+" "+addr.dimension));
            }
            return 1;
        }
        if(action.equals("clear")){
            for(var bin:Bin.values())log(p).clear(p.getUUID(),bin.key());
            message(p,"已取消全部仓库绑定，箱内物品不变");return 1;
        }
        Bin bin;BlockPos b;
        try{bin=Bin.valueOf(action.toUpperCase(Locale.ROOT));b=BlockPos.of(Long.parseLong(position));}
        catch(IllegalArgumentException bad){return 0;}
        if(!(p.pick(5,1,false) instanceof BlockHitResult hit)||hit.getType()!=HitResult.Type.BLOCK||!hit.getBlockPos().equals(b))
            return message(p,"请在 5 格内对准要指定的箱子");
        var c=chest(p,b);
        if(c==null)return message(p,"需要可打开、未上锁、无人使用的普通单箱");
        var mark=(DepotMark)c;
        String dim=p.level().dimension().identifier().toString();
        String token=mark.companions$mark();
        if(!token.isEmpty()&&!token.startsWith(p.getUUID()+"/")){
            UUID previous;
            try{previous=UUID.fromString(token.split("/",2)[0]);}
            catch(IllegalArgumentException invalid){return message(p,"箱子标记无效，未修改绑定");}
            for(var slot:Bin.values()){
                var old=log(p).load(previous,slot.key());
                if(old.size()==3&&old.get(2).equals(token))return message(p,"这个箱子已被其他玩家指定");
            }
        }
        if(token.isEmpty()||!token.startsWith(p.getUUID()+"/"))token=p.getUUID()+"/"+UUID.randomUUID();
        mark.companions$mark(token);c.setChanged();
        var prev=address(p,bin);
        if(prev!=null&&prev.mark.equals(token)&&prev.dimension.equals(dim)&&prev.pos.equals(b)){
            log(p).clear(p.getUUID(),bin.key());message(p,"已解除"+bin.label+"箱");return 1;
        }
        for(var slot:Bin.values()){
            var other=address(p,slot);
            if(other!=null&&other.mark.equals(token))log(p).clear(p.getUUID(),slot.key());
        }
        log(p).store(p.getUUID(),bin.key(),List.of(dim,""+b.asLong(),token));
        message(p,"三姐妹共用"+bin.label+"箱 · "+b.toShortString());return 1;
    }
    private static ChestBlockEntity resolve(ServerPlayer p,Address addr){
        if(addr==null||!addr.dimension.equals(p.level().dimension().identifier().toString())
            ||addr.pos.distToCenterSqr(p.position())>144)return null;
        var c=chest(p,addr.pos);
        return c!=null&&((DepotMark)c).companions$mark().equals(addr.mark)?c:null;
    }
    static void reconcile(Allay a,Packs.Bag bag){
        var lots=read(a);
        if(lots.isEmpty())return;
        for(var lot:List.copyOf(lots.values())){
            int count=bag.getItems().stream().filter(s->!s.isEmpty()&&s.getComponentsPatch().isEmpty()&&key(s).equals(lot.item)).mapToInt(ItemStack::getCount).sum();
            int due=Math.min(lot.count,count-lot.reserve);
            if(due<=0)lots.remove(lot.item);else lots.put(lot.item,new Lot(lot.bin,lot.item,count-due,due));
        }
        save(a,lots);
    }
    static boolean resume(ServerPlayer p,Allay a){
        return !log(a).load(a.getUUID(),CARGO).isEmpty()&&send(p,a);
    }
    static boolean pending(Allay a){return visits.containsKey(a);}
    static void stop(Allay a){
        if(visits.remove(a)!=null)Trail.release(a);
        retry.remove(a);
        if(a.level().getServer()!=null)log(a).clear(a.getUUID(),CARGO);
    }
    private static String key(ItemStack s){return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();}
    private record Lot(Bin bin,String item,int reserve,int count){}
    private static Map<String,Lot> read(Allay a){
        var lots=new LinkedHashMap<String,Lot>();
        for(var token:log(a).load(a.getUUID(),CARGO)){
            var x=token.split(" ");
            if(x.length!=4)continue;
            try{lots.put(x[1],new Lot(Bin.valueOf(x[0]),x[1],Integer.parseInt(x[2]),Integer.parseInt(x[3])));}
            catch(IllegalArgumentException ignored){}
        }
        return lots;
    }
    private static void save(Allay a,Map<String,Lot> lots){
        if(lots.isEmpty())log(a).clear(a.getUUID(),CARGO);
        else log(a).store(a.getUUID(),CARGO,lots.values().stream().map(l->l.bin.name()+" "+l.item+" "+l.reserve+" "+l.count).toList());
    }
    // Called before deposit: only plain new drops beyond the previous stock may leave the pack.
    static void record(ServerPlayer p,Allay a,Packs.Bag bag,ResourceWork.Mode mode,List<ItemStack> drops){
        if(Fetch.active(a))return;
        var bin=Bin.valueOf(mode.name());
        if(address(p,bin)==null)return;
        var lots=read(a);
        for(var s:drops){
            if(s.isEmpty()||!s.getComponentsPatch().isEmpty())continue;
            var id=key(s);
            var old=lots.getOrDefault(id,new Lot(bin,id,plainCount(bag,s),0));
            lots.put(id,new Lot(bin,id,old.reserve,old.count+s.getCount()));
        }
        save(a,lots);
    }
    private static int plainCount(Packs.Bag bag,ItemStack s){
        return bag.getItems().stream().filter(x->ItemStack.isSameItemSameComponents(x,s)).mapToInt(ItemStack::getCount).sum();
    }
    static boolean send(ServerPlayer p,Allay a){
        if(pending(a))return true;
        if(Pillar.pending(a)||Fetch.active(a)||Trail.approaching(a)||a.tickCount<retry.getOrDefault(a,0))return false;
        for(var lot:read(a).values()){
            var addr=address(p,lot.bin);
            if(addr==null)continue;
            visits.put(a,new Depot(lot.bin,addr,null,0));Trail.release(a);return true;
        }
        return false;
    }
    static boolean supply(ServerPlayer p,Allay a,Packs.Bag bag,Predicate<ItemStack> need,int qty){
        if(pending(a))return true;
        if(Pillar.pending(a)||Trail.approaching(a)||a.tickCount<retry.getOrDefault(a,0))return false;
        var addr=address(p,Bin.SUPPLY);
        var c=resolve(p,addr);
        if(c==null)return false;
        for(int i=0;i<c.getContainerSize();i++){
            var s=c.getItem(i);
            if(!s.isEmpty()&&need.test(s)&&bag.canStore(a,List.of(s.copyWithCount(1)))){
                visits.put(a,new Depot(Bin.SUPPLY,addr,need,qty));Trail.release(a);return true;
            }
        }
        return false;
    }
    private static void end(Allay a){
        visits.remove(a);Trail.release(a);
    }
    private static int store(ChestBlockEntity c,ItemStack s,int max){
        int left=max;
        for(int pass=0;pass<2&&left>0;pass++)for(int i=0;i<c.getContainerSize()&&left>0;i++){
            var dst=c.getItem(i);
            if(pass==0?(dst.isEmpty()||!ItemStack.isSameItemSameComponents(dst,s)):!dst.isEmpty())continue;
            int n=Math.min(left,s.getMaxStackSize()-dst.getCount());
            if(n<=0)continue;
            if(dst.isEmpty())c.setItem(i,s.copyWithCount(n));else dst.grow(n);
            s.shrink(n);left-=n;
        }
        return max-left;
    }
    private int deposit(Allay a,Packs.Bag bag,ChestBlockEntity c){
        var lots=read(a);
        int total=0;
        for(var lot:List.copyOf(lots.values())){
            if(lot.bin!=bin)continue;
            int due=lot.count;
            for(var s:bag.getItems()){
                if(s.isEmpty()||!s.getComponentsPatch().isEmpty()||!key(s).equals(lot.item))continue;
                int n=Math.min(s.getCount(),Math.min(due,plainCount(bag,s)-lot.reserve));
                if(n<=0)continue;
                int moved=store(c,s,n);total+=moved;due-=moved;
            }
            int remaining=bag.getItems().stream().filter(s->!s.isEmpty()&&s.getComponentsPatch().isEmpty()&&key(s).equals(lot.item)).mapToInt(ItemStack::getCount).sum();
            due=Math.min(due,remaining-lot.reserve);
            if(due<=0)lots.remove(lot.item);else lots.put(lot.item,new Lot(bin,lot.item,lot.reserve,due));
        }
        save(a,lots);return total;
    }
    private int ingredientTarget;
    static boolean ingredient(ServerPlayer p,Allay a,Packs.Bag bag,Predicate<ItemStack> need,int target){
        if(pending(a))return true;
        int have=bag.getItems().stream().filter(need).mapToInt(ItemStack::getCount).sum();
        if(have>=target||!supply(p,a,bag,need,target-have))return false;
        visits.get(a).ingredientTarget=target;return true;
    }
    private int withdraw(Packs.Bag bag,Allay a,ChestBlockEntity c){
        for(int i=0;i<c.getContainerSize();i++){
            var s=c.getItem(i);
            if(s.isEmpty()||!need.test(s))continue;
            int n=Math.min(quantity,s.getCount());
            if(ingredientTarget>0)n=Math.min(n,ingredientTarget-bag.getItems().stream().filter(need).mapToInt(ItemStack::getCount).sum());
            while(n>0&&!bag.canStore(a,List.of(s.copyWithCount(n))))n--;
            if(n<=0)return 0;
            var left=bag.addItem(s.copyWithCount(n));n-=left.getCount();
            s.shrink(n);return n;
        }
        return 0;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var v=visits.get(a);
        WorkFeedback.begin(a,"仓储 · "+v.bin.label);
        if(bag.busy()||p.isShiftKeyDown()||a.tickCount<v.wait)return true;
        if(v.need!=null&&v.ingredientTarget==0&&(a.getMainHandItem().isDamageableItem()&&v.need.test(a.getMainHandItem())||bag.getItems().stream().anyMatch(v.need))){
            end(a);return true;
        }
        if(!v.address.equals(address(p,v.bin))){end(a);return true;}
        var c=resolve(p,v.address);
        if(c==null){
            WorkFeedback.notice(p,a,"STORE_OFF","箱子忙、太远或已变化，物品未转移。请检查"+v.bin.label+"箱。");
            v.wait=a.tickCount+40;
            if(++v.steps<5)return true;
            end(a);retry.put(a,a.tickCount+100);return false;
        }
        var b=v.address.pos;
        if(Trail.approaching(a)||!ResourceWork.reaches(p.level(),a,a.position(),b)){
            if(++v.steps<180&&Trail.approach(p,a,k,b)){WorkFeedback.work(a,"正在去"+v.bin.label+"箱");return true;}
            WorkFeedback.notice(p,a,"STORE_PATH","走不到"+v.bin.label+"箱，东西留在原处");
            end(a);retry.put(a,a.tickCount+100);return false;
        }
        int n=v.need==null?v.deposit(a,bag,c):v.withdraw(bag,a,c);
        if(n>0){
            bag.sort();c.setChanged();a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
            WorkFeedback.work(a,(v.need==null?"存入":"领取")+n+" 件");
        }
        if(v.need==null&&read(a).values().stream().anyMatch(l->l.bin==v.bin)){
            WorkFeedback.notice(p,a,"STORE_FULL",v.bin.label+"箱满了，余货留在我包里，腾出空位后继续。");
            v.wait=a.tickCount+40;return true;
        }
        end(a);
        if(v.need==null)send(p,a);
        return true;
    }
}
