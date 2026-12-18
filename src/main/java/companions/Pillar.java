package companions;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.*;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.phys.*;

final class Pillar {
    private static final Map<Allay,Pillar> active=new WeakHashMap<>();
    private final BlockPos base;
    private final Vec3 origin;
    private record Step(BlockPos at,Block block){}
    private final Deque<Step> column=new ArrayDeque<>();
    private final Deque<BlockPos> borrowed=new ArrayDeque<>();
    private BlockPos digging;
    private int hits;
    private static final List<Item> natural=List.of(Items.DIRT,Items.COARSE_DIRT,Items.ROOTED_DIRT,
        Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,Items.STONE,Items.ANDESITE,Items.DIORITE,Items.GRANITE,
        Items.TUFF,Items.DEEPSLATE,Items.NETHERRACK,Items.BLACKSTONE,Items.BASALT,Items.END_STONE);
    private static int rank(ItemStack s){
        if(s.isEmpty()||!(s.getItem() instanceof BlockItem)||!s.getComponentsPatch().isEmpty())return Integer.MAX_VALUE;
        int i=natural.indexOf(s.getItem());
        if(i>=0)return i;
        return s.is(ItemTags.PLANKS)?natural.size():Integer.MAX_VALUE;
    }
    private static boolean safe(ServerPlayer p,Allay a,BlockPos b){
        var w=p.level();
        if(!w.hasChunkAt(b)||!w.mayInteract(p,b)||!w.getWorldBorder().isWithinBounds(b)
                ||PlacedResources.of(w).contains(b)||!w.isEmptyBlock(b.above())||!w.isEmptyBlock(b.above(2))
                ||!w.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(b.above()).inflate(.35,.2,.35)).isEmpty()
                ||!ResourceWork.topVisible(a,b))return false;
        var s=w.getBlockState(b);
        if(!s.is(Blocks.DIRT)&&!s.is(Blocks.GRASS_BLOCK))return false;
        var below=w.getBlockState(b.below());
        if(!below.is(Blocks.DIRT)&&!below.is(Blocks.GRASS_BLOCK)&&!below.is(Blocks.STONE))return false;
        for(var dir:Direction.Plane.HORIZONTAL){
            var n=b.relative(dir);
            if(!w.hasChunkAt(n))return false;
            var side=w.getBlockState(n);
            if(!side.isAir()&&!side.is(Blocks.DIRT)&&!side.is(Blocks.GRASS_BLOCK)&&!side.is(Blocks.STONE))return false;
            var above=w.getBlockState(n.above());
            if(!above.isAir()&&!above.is(Blocks.DIRT)&&!above.is(Blocks.GRASS_BLOCK))return false;
        }
        return true;
    }
    private void clearCracks(Allay a){
        if(digging!=null)a.level().destroyBlockProgress(a.getId(),digging,-1);
        digging=null;hits=0;
    }
    private void gather(ServerPlayer p,Allay a,Packs.Bag bag){
        var w=p.level();
        if(digging!=null&&!safe(p,a,digging))clearCracks(a);
        if(digging==null){
            for(int dy=0;dy>=-1 && digging==null;dy--){
                for(var b:BlockPos.betweenClosed(base.offset(-3,dy,-3),base.offset(3,dy,3))){
                    if(b.distSqr(base)<4||new AABB(b.above()).inflate(.55).contains(origin)
                       ||borrowed.stream().anyMatch(old->old.distManhattan(b)<=1))continue;
                    if(safe(p,a,b)){digging=b.immutable();break;}
                }
            }
        }
        if(digging==null){
            WorkFeedback.notice(p,a,"NEED_SOIL","够不到了，需要泥土或圆石垫脚；附近没有我能取土的地方，请给我一些。");
            retreat(a);return;
        }
        WorkFeedback.work(a,"正在挖土做垫脚方块");
        var look=Vec3.atCenterOf(digging).subtract(a.position());
        float yaw=(float)Math.toDegrees(Math.atan2(-look.x,look.z));
        a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);a.setXRot(38);
        if(hits%6==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        w.destroyBlockProgress(a.getId(),digging,hits*10/18);
        if(++hits<18)return;
        var b=digging;
        clearCracks(a);
        var drops=Block.getDrops(w.getBlockState(b),w,b,null,a,ItemStack.EMPTY);
        if(drops.size()!=1||!drops.getFirst().is(Items.DIRT)){retreat(a);return;}
        if(!bag.canStore(a,drops)){WorkFeedback.notice(p,a,"BAG_FULL","背包满了，挖起来的土装不下。");retreat(a);return;}
        if(!safe(p,a,b)||!w.destroyBlock(b,false,a,512)){
            WorkFeedback.notice(p,a,"GATHER_SOIL_BLOCKED","取土时被挡住了，这一块挖不动。");retreat(a);return;
        }
        borrowed.push(b);
        bag.deposit(a,drops);
        save(a);
    }
    private boolean refill(ServerPlayer p,Allay a,Packs.Bag bag){
        if(borrowed.isEmpty())return false;
        var w=p.level();
        var b=borrowed.peek();
        if(!w.hasChunkAt(b)){
            WorkFeedback.notice(p,a,"REFILL_BLOCKED","取土的坑还没加载出来，等它加载好我再回填。");
            return true;
        }
        if(!w.isEmptyBlock(b)){
            // Someone (or grass) already filled the hole: never overwrite it and never refund a second time.
            borrowed.pop();save(a);return true;
        }
        var stack=bag.getItems().stream().filter(i->i.is(Items.DIRT)&&rank(i)==0).findFirst();
        if(stack.isEmpty()){
            WorkFeedback.notice(p,a,"REFILL_NO_DIRT","还有取土的坑没回填，可我背包里没有泥土了，请给我一些。");
            return true;
        }
        if(!w.mayInteract(p,b)||!p.mayBuild()||!w.getWorldBorder().isWithinBounds(b)||!w.getEntities(a,new AABB(b)).isEmpty()){
            WorkFeedback.notice(p,a,"REFILL_BLOCKED","取土的坑现在被占着或不能放方块，等能让开再回填。");
            return true;
        }
        if(w.setBlockAndUpdate(b,Blocks.DIRT.defaultBlockState())){
            stack.get().shrink(1);bag.setChanged();
            a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
            borrowed.pop();save(a);
        } else {
            WorkFeedback.notice(p,a,"REFILL_BLOCKED","取土的坑没能回填，可能被挡住了。");
        }
        return true;
    }
    private int frame,delay;
    private boolean returning;
    private Pillar(Allay a,BlockPos base){this(a,base,a.position());}
    private Pillar(Allay a,BlockPos base,Vec3 origin){this.base=base;this.origin=origin;Trail.stop(a);}
    private void save(Allay a){
        var tokens=new ArrayList<String>();
        tokens.add("v1");
        tokens.add(a.level().dimension().identifier().toString());
        tokens.add("b|"+base.getX()+"|"+base.getY()+"|"+base.getZ());
        tokens.add("o|"+Double.toString(origin.x)+"|"+Double.toString(origin.y)+"|"+Double.toString(origin.z));
        for(var step:column)tokens.add("s|"+step.at.getX()+"|"+step.at.getY()+"|"+step.at.getZ()+"|"+BuiltInRegistries.BLOCK.getId(step.block));
        for(var hole:borrowed)tokens.add("h|"+hole.getX()+"|"+hole.getY()+"|"+hole.getZ());
        WorkSites.of(a.level().getServer()).store(a.getUUID(),"pillar",tokens);
    }
    private static void forget(Allay a){
        if(a.level()!=null&&a.level().getServer()!=null)WorkSites.of(a.level().getServer()).clear(a.getUUID(),"pillar");
    }
    private static void drop(Allay a){active.remove(a);forget(a);}
    /** Called after an entity loads: any persisted column/holes are unfinished cleanup, never a resume-climbing shortcut. */
    static void recover(Allay a){
        if(active.containsKey(a)||a.level()==null||a.level().getServer()==null)return;
        var sites=WorkSites.of(a.level().getServer());
        var tokens=sites.load(a.getUUID(),"pillar");
        if(tokens.isEmpty())return;
        String dim=a.level().dimension().identifier().toString();
        if(tokens.size()<4||!"v1".equals(tokens.getFirst())||!dim.equals(tokens.get(1)))return;
        try{
            BlockPos base=null;Vec3 origin=null;var column=new ArrayDeque<Step>();var holes=new ArrayDeque<BlockPos>();
            for(var token:tokens.subList(2,tokens.size())){
                var p=token.split("\\|",-1);
                switch(p[0]){
                    case "b" -> base=new BlockPos(Integer.parseInt(p[1]),Integer.parseInt(p[2]),Integer.parseInt(p[3]));
                    case "o" -> origin=new Vec3(Double.parseDouble(p[1]),Double.parseDouble(p[2]),Double.parseDouble(p[3]));
                    case "s" -> {
                        int id=Integer.parseInt(p[4]);
                        if(id<0||id>=BuiltInRegistries.BLOCK.size())throw new IllegalArgumentException("block id");
                        var block=BuiltInRegistries.BLOCK.byId(id);
                        if(block==Blocks.AIR)throw new IllegalArgumentException("air step");
                        column.addLast(new Step(new BlockPos(Integer.parseInt(p[1]),Integer.parseInt(p[2]),Integer.parseInt(p[3])),block));
                    }
                    case "h" -> holes.addLast(new BlockPos(Integer.parseInt(p[1]),Integer.parseInt(p[2]),Integer.parseInt(p[3])));
                    default -> throw new IllegalArgumentException("token");
                }
            }
            if(base==null||origin==null||!origin.isFinite())throw new IllegalArgumentException("header");
            var c=new Pillar(a,base,origin);
            c.column.addAll(column);c.borrowed.addAll(holes);c.returning=true;c.delay=column.isEmpty()?15:0;
            active.put(a,c);
        }catch(RuntimeException error){
            // A corrupt record must not trap the entity forever. Do not guess blocks to break.
            System.err.println("companions: invalid pillar work-site record: "+error);
            sites.clear(a.getUUID(),"pillar");
        }
    }
    static boolean busy(Allay a){return active.containsKey(a);}
    static boolean pending(Allay a){
        if(busy(a))return true;
        return a.level()!=null&&a.level().getServer()!=null&&!WorkSites.of(a.level().getServer()).load(a.getUUID(),"pillar").isEmpty();
    }
    static boolean digging(Allay a){var c=active.get(a);return c!=null&&c.digging!=null;}
    static boolean jumping(Allay a){var c=active.get(a);return c!=null && c.frame>0;}
    static void retreat(Allay a){
        var c=active.get(a);
        if(c!=null){c.clearCracks(a);c.returning=true;c.frame=0;}
    }
    static boolean descending(Allay a){var c=active.get(a);return c!=null&&c.returning;}
    private static boolean move(Allay a,Vec3 dest){
        var delta=dest.subtract(a.position()).multiply(1,0,1);
        if(delta.length()<.08)return true;
        a.move(MoverType.SELF,delta.normalize().scale(Math.min(.18,delta.length())));
        return false;
    }
    static boolean rise(ServerPlayer p,Allay a,Packs.Bag bag,BlockPos base,BlockPos log,int needed){
        var c=active.computeIfAbsent(a,key->new Pillar(a,base));
        var w=p.level();
        var feet=c.base.above(c.column.size());
        if(!move(a,Vec3.atBottomCenterOf(feet)))return false;
        if(c.frame==0&&Math.abs(a.getY()-feet.getY())>.04)return false;
        if(c.frame==0&&log.getY()-feet.getY()<=3)return true;
        if(c.column.isEmpty()&&bag.getItems().stream().filter(i->rank(i)<Integer.MAX_VALUE).mapToInt(ItemStack::getCount).sum()<needed){
            WorkFeedback.work(a,"背包里的垫脚方块不够，正在找土石");
            c.gather(p,a,bag);return false;
        }
        WorkFeedback.work(a,"正在垫高，想够到上面的目标");
        c.clearCracks(a);
        var stack=bag.getItems().stream().filter(i->rank(i)<Integer.MAX_VALUE)
                .min(Comparator.comparingInt(Pillar::rank));
        if(stack.isEmpty()){
            WorkFeedback.notice(p,a,"NEED_SOIL","垫脚的泥土或圆石用完了，请再给我一些。");
            retreat(a);return false;
        }
        var material=((BlockItem)stack.get().getItem()).getBlock();
        if(!w.isEmptyBlock(feet)||!w.isEmptyBlock(feet.above())||!w.isEmptyBlock(feet.above(2))
            ||!w.getBlockState(feet.below()).isSolidRender()||!w.mayInteract(p,feet)
            ||!w.getWorldBorder().isWithinBounds(feet)||!w.getEntities(a,new AABB(feet)).isEmpty()){
            WorkFeedback.notice(p,a,"PILLAR_BLOCKED","这里放不下垫脚方块，可能被挡住了。");
            retreat(a);return false;
        }
        a.setXRot(65);
        int step=++c.frame;
        double height=1.13*(1-Math.pow(1-step/6.0,2));
        a.move(MoverType.SELF,new Vec3(0,feet.getY()+height-a.getY(),0));
        if(step==6){
            c.frame=0;
            if(a.getY()<feet.getY()+1||!w.setBlockAndUpdate(feet,material.defaultBlockState())){
                WorkFeedback.notice(p,a,"PILLAR_BLOCKED","垫脚方块没能放下，可能被挡住了。");
                retreat(a);return false;
            }
            c.column.push(new Step(feet,material));
            stack.get().shrink(1);bag.setChanged();
            a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
            c.save(a);
        }
        return false;
    }
    static void down(ServerPlayer p,Allay a,Packs.Bag bag){
        var c=active.get(a);
        var w=p.level();
        if(c==null||!c.returning||bag.busy())return;
        WorkFeedback.work(a,c.column.isEmpty()?"正在落地收尾":"正在回收垫脚方块");
        a.setXRot(70);
        if(c.column.isEmpty()){
            if(a.getY()>c.base.getY()+.05&&c.delay++<15)return;
            if(c.refill(p,a,bag))return;
            if(!move(a,c.origin)&&c.delay++<45)return;
            drop(a);return;
        }
        var step=c.column.peek();
        var b=step.at();
        if(!w.hasChunkAt(b)){
            WorkFeedback.notice(p,a,"RECYCLE_BLOCKED","垫脚方块所在的区域还没加载，我等加载好再回收。");
            return;
        }
        if(!w.getBlockState(b).is(step.block())){
            // Player replaced/removed it, or it is no longer ours. Forget this block only; never break or refund it.
            c.column.pop();c.delay=0;c.save(a);
            WorkFeedback.notice(p,a,"RECYCLE_CHANGED","有一块垫脚方块已经被换掉或拆走了，那块我不动，也不收回。");
            return;
        }
        if(!w.mayInteract(p,b)||!p.mayBuild()||!w.getWorldBorder().isWithinBounds(b)
                ||a.position().distanceToSqr(Vec3.atCenterOf(b))>3
                ||!w.getEntities(a,new AABB(b.above())).isEmpty()){
            WorkFeedback.notice(p,a,"RECYCLE_BLOCKED","垫脚方块拆不回来了，可能被占住或受保护。");
            return;
        }
        if(c.delay==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        w.destroyBlockProgress(a.getId(),b,c.delay);
        if(++c.delay<10)return;
        c.delay=0;
        w.destroyBlockProgress(a.getId(),b,-1);
        if(!ResourceWork.topVisible(a,b)||!w.destroyBlock(b,false,a,512)){
            WorkFeedback.notice(p,a,"RECYCLE_BLOCKED","垫脚方块拆不下来，可能被挡住了。");
            return;
        }
        c.column.pop();
        bag.deposit(a,List.of(new ItemStack(step.block())));
        c.save(a);
    }
}
