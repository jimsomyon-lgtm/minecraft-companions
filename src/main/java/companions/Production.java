package companions;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.Kind;
import static net.minecraft.world.item.Items.*;

final class Production {
    private static final Map<Allay,BlockPos> digging=new WeakHashMap<>();
    static void stop(Allay a){digging.remove(a);}
    private final ServerPlayer p;
    private final Allay a;
    private final Kind k;
    private final Packs.Bag bag;
    private final BlockPos origin;
    private Production(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,BlockPos origin){
        this.p=p;this.a=a;this.k=k;this.bag=bag;this.origin=origin;
    }
    static void make(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,Item item,int qty,BlockPos origin){
        new Production(p,a,k,bag,origin).produce(item,qty);
    }
    private void note(String s){WorkFeedback.notice(p,a,"COTTAGE_"+s,s);}
    private boolean plain(ItemStack s,Item i){return s.is(i)&&!s.isEmpty()&&s.getComponentsPatch().isEmpty();}
    private int count(Item i){return bag.getItems().stream().filter(s->plain(s,i)).mapToInt(ItemStack::getCount).sum();}
    private boolean fetch(Item i,int n){return Depot.ingredient(p,a,bag,s->plain(s,i),n)||Team.material(p,a,bag,i,n-count(i));}
    private boolean station(){
        if(a.position().distanceToSqr(Vec3.atBottomCenterOf(origin))<1&&!Trail.approaching(a)){
            Trail.release(a);return true;
        }
        if(!Trail.returnTo(p,a,k,origin))note("请让出蓝图起点和通道");
        return false;
    }
    private void craft(Item result,int qty,boolean table,Map<Item,Integer> inputs){
        if(!bag.canStore(a,List.of(new ItemStack(result,qty)))){note("制作零件需要背包空位");return;}
        if(table){
            if(!station())return;
            if(Bench.near(p,a)==null&&count(CRAFTING_TABLE)==0){
                if(!fetch(CRAFTING_TABLE,1))produce(CRAFTING_TABLE,1);
                return;
            }
            if(!Bench.ready(p,a,bag))return;
        }
        if(a.tickCount%8!=0)return;
        for(var e:inputs.entrySet())if(count(e.getKey())<e.getValue())return;
        for(var e:inputs.entrySet()){
            int n=e.getValue();
            for(var s:bag.getItems())if(plain(s,e.getKey())){
                int used=Math.min(n,s.getCount());s.shrink(used);n-=used;if(n==0)break;
            }
        }
        var out=new ItemStack(result,qty);
        bag.deposit(a,List.of(out));bag.setChanged();
        WorkFeedback.work(a,"木屋备料 · "+new ItemStack(result).getHoverName().getString()+" × "+qty);
        if(table&&Bench.pending(a))Bench.collect(p,a,bag);
    }
    private boolean need(Item i,int n){
        if(count(i)>=n)return false;
        if(!fetch(i,n))produce(i,n-count(i));
        return true;
    }
    private boolean fuel(){
        if(count(COAL)+count(CHARCOAL)>0)return true;
        if(!fetch(COAL,1)&&!fetch(CHARCOAL,1))mine(COAL,1);
        return false;
    }
    private void mine(Item product,int goal){
        if(ResourceWork.buildingPick(a,bag,product)){
            ResourceWork.quarry(p,a,k,bag,product,goal);return;
        }
        boolean stone=product==RAW_IRON;
        var pick=stone?STONE_PICKAXE:WOODEN_PICKAXE;
        var state=(stone?Blocks.IRON_ORE:Blocks.STONE).defaultBlockState();
        if(Depot.supply(p,a,bag,s->ResourceWork.usable(s,ResourceWork.Mode.MINE,state),1))return;
        if(need(STICK,2))return;
        if(stone&&count(COBBLESTONE)<3){
            if(!fetch(COBBLESTONE,3))mine(COBBLESTONE,3);
            return;
        }
        if(!stone&&need(OAK_PLANKS,3))return;
        craft(pick,1,true,Map.of(STICK,2,stone?COBBLESTONE:OAK_PLANKS,3));
    }
    private void smelt(String recipe,int n){
        if(!fuel()||!station())return;
        if(!Smelting.hasKiln(p,a)&&count(FURNACE)==0){
            if(fetch(FURNACE,1))return;
            if(count(COBBLESTONE)<8){if(!fetch(COBBLESTONE,8))mine(COBBLESTONE,8);return;}
            craft(FURNACE,1,true,Map.of(COBBLESTONE,8));return;
        }
        if(a.tickCount%40==0)Smelting.order(p,k,a,bag,recipe,n,true);
    }
    private void produce(Item i,int n){
        if(i==OAK_PLANKS){
            if(count(OAK_LOG)>0)craft(i,4,false,Map.of(OAK_LOG,1));
            else if(!fetch(OAK_LOG,(n+3)/4))ResourceWork.buildingOak(p,a,k,bag);
        }else if(i==GLASS){
            if(count(SAND)<n&&!fetch(SAND,n)){sand(n);return;}
            if(count(SAND)>=n)smelt("glass",n);
        }else if(i==BARREL){
            if(!need(OAK_SLAB,2)&&!need(OAK_PLANKS,6))craft(i,1,true,Map.of(OAK_SLAB,2,OAK_PLANKS,6));
        }else if(i==LANTERN){
            if(!need(IRON_NUGGET,8)&&!need(TORCH,1))craft(i,1,true,Map.of(IRON_NUGGET,8,TORCH,1));
        }else if(i==IRON_NUGGET){
            if(count(IRON_INGOT)>0)craft(i,9,false,Map.of(IRON_INGOT,1));
            else if(!fetch(IRON_INGOT,1)){
                if(count(RAW_IRON)>0)smelt("iron_ingot",1);
                else if(!fetch(RAW_IRON,1))mine(RAW_IRON,1);
            }
        }else if(i==TORCH){
            if(!need(STICK,1)&&fuel())craft(i,4,false,Map.of(STICK,1,count(COAL)>0?COAL:CHARCOAL,1));
        }else if(i==STICK||i==OAK_SLAB||i==CRAFTING_TABLE||i==OAK_DOOR||i==OAK_STAIRS){
            int boards=i==STICK?2:i==OAK_SLAB?3:i==CRAFTING_TABLE?4:6;
            int yield=i==OAK_DOOR?3:i==OAK_SLAB?6:i==CRAFTING_TABLE?1:4;
            if(!need(OAK_PLANKS,boards))craft(i,yield,boards==3||boards==6,Map.of(OAK_PLANKS,boards));
        }
    }
    static boolean sandSafe(ServerPlayer p,Allay a,BlockPos b){
        return !ResourceWork.avoided(a,b)&&safe(p,a,b);
    }
    static boolean digRemote(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,BlockPos home,BlockPos b){
        var prod=new Production(p,a,k,bag,home);
        if(!prod.safe(b)||!ResourceWork.topVisible(a,b)){stop(a);return false;}
        digging.put(a,b);prod.sand(1);return digging.containsKey(a);
    }
    private boolean safe(BlockPos b){return safe(p,a,b);}
    private static boolean safe(ServerPlayer p,Allay a,BlockPos b){
        var w=p.level();
        if(!p.mayBuild()||!w.hasChunkAt(b)||!w.getWorldBorder().isWithinBounds(b)||!w.mayInteract(p,b)
            ||Blueprint.reserved(a,b)||PlacedResources.of(w).contains(b)||!w.getBlockState(b).is(Blocks.SAND)
            ||!w.isEmptyBlock(b.above())||!w.getBlockState(b.below()).isSolidRender()
            ||!w.getEntities(null,new AABB(b.above())).isEmpty())return false;
        for(var side:Direction.Plane.HORIZONTAL){
            var q=b.relative(side);
            if(!w.hasChunkAt(q)||!w.getFluidState(q).isEmpty()||w.getBlockEntity(q)!=null)return false;
        }
        return true;
    }
    private void sand(int goal){
        var w=p.level();var b=digging.get(a);
        if(b==null||!safe(b)){
            stop(a);if(a.tickCount%15!=0)return;
            double best=225;b=null;
            var c=p.blockPosition();
            for(var q:BlockPos.betweenClosed(c.offset(-8,-2,-8),c.offset(8,2,8))){
                double d=q.distToCenterSqr(a.position());
                if(d<best&&w.hasChunkAt(q)&&w.getBlockState(q).is(Blocks.SAND)&&!ResourceWork.avoided(a,q)&&safe(q)){best=d;b=q.immutable();}
            }
            if(b==null){Expedition.seek(p,a,SAND,goal);return;}
            Expedition.remember(p,b);
            digging.put(a,b);
        }
        if(!ResourceWork.topVisible(a,b)||Trail.approaching(a)){
            if(!Trail.approach(p,a,k,b)){ResourceWork.avoid(a,b);stop(a);note("无法靠近沙地");}
            return;
        }
        Trail.release(a);WorkFeedback.work(a,"木屋备料 · 采集表层沙子");
        if(a.tickCount%16!=0)return;
        var drops=net.minecraft.world.level.block.Block.getDrops(w.getBlockState(b),w,b,null,a,ItemStack.EMPTY);
        if(!bag.canStore(a,drops)){note("背包装不下沙子");return;}
        if(safe(b)&&ResourceWork.topVisible(a,b)&&w.destroyBlock(b,false,a,512)){bag.deposit(a,drops);bag.setChanged();}
        stop(a);
    }
}
