package companions;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.tags.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.Kind;

final class ResourceWork {
    enum Mode {
        HAND("按手持工具"), AUTO("自动"), WOOD("砍树"), MINE("挖矿"), GATHER("采集"), OFF("停工");
        final String title;
        Mode(String s){title=s;}
        String tag(){return "companions.job."+name();}
    }
    private record Target(BlockPos pos, Mode type, BlockState state, int height, Set<BlockPos> logs) {
        Target(BlockPos pos, Mode type, BlockState state,int height){this(pos,type,state,height,Set.of());}
    }
    private static final Map<Allay,ResourceWork> jobs=new WeakHashMap<>();
    private static final String FINISHED="companions.job.finished";
    private Target target;
    private boolean sourcing;
    private static final String LUMBER="companions.supply.lumber";
    private int scan,started,progress;
    private final Map<BlockPos,Integer> skipped=new HashMap<>();

    static Mode mode(Allay a){
        for(var m:Mode.values())if(a.entityTags().contains(m.tag()))return m;
        return Mode.HAND;
    }
    static int command(ServerPlayer player,Mode selected,Kind only){
        var save=CompanionSave.of(player.level().getServer());
        var messages=new ArrayList<String>();
        for(var k:Kind.values()){
            if(only!=null && only!=k)continue;
            var e=save.find(k);
            if(e==null || !player.getUUID().equals(e.owner()) || !(player.level().getEntity(e.entity()) instanceof Allay a))continue;
            if(selected!=null){
                Smelting.stop(a);
                standDown(a);
                a.addTag(selected.tag());
                if(selected!=Mode.OFF)Voices.say(a,Voices.Cue.ORDER);
                WorkFeedback.ordered(a);
            }
            messages.add(Companions.name(k)+" · "+mode(a).title);
        }
        player.sendSystemMessage(Component.literal(messages.isEmpty()?"请先召唤伙伴":String.join("  |  ",messages)));
        return messages.size();
    }
    static void cancel(Allay a){
        var work=jobs.remove(a);
        if(work!=null)work.reset(a,false);
    }
    static void followOnly(Allay a){
        Smelting.stop(a);
        standDown(a);
        Trail.release(a);
        WorkFeedback.idle(a,"跟随","已停工");
    }
    static void manualStop(Allay a){
        Blueprint.stop(a);Team.leave(a);
        Depot.stop(a);
        Farm.stop(a);
        Guard.stop(a);
        Fetch.stop(a);
        Scout.stop(a);
        Construction.stop(a);
        Smelting.stop(a);
        a.removeTag(FINISHED);
        a.removeTag(CraftOrders.DONE_TAG);
        CraftOrders.interrupt(a);
    }
    /** Stop resource work and any crafting order, leaving the companion safely idle. */
    static void standDown(Allay a){
        Blueprint.stop(a);Team.leave(a);
        Depot.stop(a);
        Farm.stop(a);
        Guard.stop(a);
        Fetch.stop(a);
        Scout.stop(a);
        Construction.stop(a);
        cancel(a);
        CraftOrders.interrupt(a);
        for(var m:Mode.values())a.removeTag(m.tag());
        a.removeTag(FINISHED);
        a.removeTag(CraftOrders.DONE_TAG);
        a.addTag(Mode.OFF.tag());
    }
    // The nearby batch is complete: drop the work mode and follow the owner.
    private static void finishOrder(ServerPlayer p,Allay a,Kind k){
        jobs.remove(a);
        for(var m:Mode.values())a.removeTag(m.tag());
        a.addTag(Mode.OFF.tag());
        Blueprint.stop(a);Team.leave(a);
        a.addTag(FINISHED);
        if(!Fetch.active(a))Voices.say(a,Voices.Cue.WORK_DONE);
        Fetch.complete(a);
        Depot.send(p,a);
        CompanionSave.of(p.level().getServer()).update(k,Companions.snapshot(a,p.getUUID(),CompanionRoster.Mode.FOLLOW));
        WorkFeedback.idle(a,"跟随","附近的活做完啦，回来跟着你");
    }
    private void reset(Allay a,boolean failed){
        Pillar.retreat(a);
        if(target!=null){
            a.level().destroyBlockProgress(a.getId(),timber!=null&&!timber.remaining.isEmpty()?timber.remaining.peek():target.pos,-1);
            timber=null;
            nextSwing=0;
            if(failed)skipped.put(target.pos,a.tickCount+180);
            Trail.release(a);
        }
        target=null;
        sourcing=false;
        progress=0;
        scan=a.tickCount+10;
    }
    static boolean idle(Allay a){
        var m=mode(a);
        return m==Mode.OFF||m==Mode.HAND&&specialty(a.getMainHandItem())==Mode.OFF;
    }
    private static Mode specialty(ItemStack s){
        if(s.is(ItemTags.AXES))return Mode.WOOD;
        if(s.is(ItemTags.PICKAXES))return Mode.MINE;
        if(s.is(ItemTags.HOES))return Mode.GATHER;
        return Mode.OFF;
    }
    static boolean usable(ItemStack s,Mode type,BlockState state){
        return specialty(s)==type && (!s.isDamageableItem()||!s.nextDamageWillBreak())
            && (type!=Mode.MINE||s.isCorrectToolForDrops(state));
    }
    private static boolean hasUsableTool(Allay a,Packs.Bag bag,Mode type,BlockState state){
        if(usable(a.getMainHandItem(),type,state))return true;
        for(var s:bag.getItems())if(usable(s,type,state))return true;
        return false;
    }
    /** HAND normally ignores spare bag tools; if the held one is spent, move a good spare into the hand instead. */
    private static boolean promoteHandTool(Allay a,Packs.Bag bag,Mode type,BlockState state){
        if(mode(a)!=Mode.HAND)return false;
        int bestSlot=-1;float speed=-1;
        for(int i=0;i<bag.getContainerSize();i++){
            var s=bag.getItem(i);
            if(!usable(s,type,state))continue;
            float v=s.getDestroySpeed(state);
            if(v>speed){speed=v;bestSlot=i;}
        }
        if(bestSlot<0)return false;
        var fresh=bag.getItem(bestSlot).copy();
        var old=a.getMainHandItem();
        bag.setItem(bestSlot,old);
        a.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,fresh);
        bag.setChanged();
        return true;
    }
    private static ItemStack tool(Allay a,Packs.Bag bag,Mode type,BlockState state){
        var held=a.getMainHandItem();
        if(usable(held,type,state))return held;
        if(mode(a)==Mode.HAND)return null;
        ItemStack best=null;
        for(var stack:bag.getItems())if(usable(stack,type,state)
                && (best==null || stack.getDestroySpeed(state)>best.getDestroySpeed(state)))best=stack;
        return best!=null?best:type==Mode.GATHER?ItemStack.EMPTY:null;
    }
    private static String toolName(Mode type){return type==Mode.WOOD?"斧头":type==Mode.MINE?"镐":type==Mode.GATHER?"锄头":"工具";}
    private record ToolNeed(String code,String detail){}
    private static ToolNeed missingTool(Allay a,Packs.Bag bag,Mode type,BlockState state){
        String needed=toolName(type), heldName=a.getMainHandItem().isEmpty()?"":a.getMainHandItem().getHoverName().getString();
        if(mode(a)==Mode.HAND){
            var held=a.getMainHandItem();
            if(!held.isEmpty()&&specialty(held)==type){
                if(held.isDamageableItem()&&held.nextDamageWillBreak())return new ToolNeed("TOOL_WORN","手里的"+heldName+"快坏了，换一把或修一修。");
                if(type==Mode.MINE&&!held.isCorrectToolForDrops(state))return new ToolNeed("TOOL_TIER","手里的"+heldName+"等级不够，挖不了这种矿石。");
            }
            return held.isEmpty()?new ToolNeed("NO_TOOL","手里空着，需要一把"+needed+"。"):new ToolNeed("WRONG_TOOL","手里的"+heldName+"用不上，这活需要"+needed+"。");
        }
        boolean right=false,worn=false,weak=false;
        var stacks=new ArrayList<ItemStack>(bag.getItems());stacks.add(a.getMainHandItem());
        for(var s:stacks){
            if(s.isEmpty()||specialty(s)!=type)continue;
            right=true;
            if(s.isDamageableItem()&&s.nextDamageWillBreak()){worn=true;continue;}
            if(type==Mode.MINE&&!s.isCorrectToolForDrops(state)){weak=true;continue;}
            if(usable(s,type,state))return new ToolNeed("NO_TOOL","我需要一把能用的"+needed+"。");
        }
        if(right&&weak&&!worn)return new ToolNeed("TOOL_TIER","我的镐等级不够，挖不了这种矿石。");
        if(right&&worn)return new ToolNeed("TOOL_WORN","背包里的"+needed+"都快坏了，帮我修一修或换一把。");
        return new ToolNeed("NO_TOOL","背包里没有合适的"+needed+"，给我一把"+needed+"吧。");
    }
    private static boolean exposed(ServerLevel w,BlockPos pos){
        for(var dir:Direction.values())if(w.isEmptyBlock(pos.relative(dir)))return true;
        return false;
    }
    private static boolean protectedAt(ServerLevel w,BlockPos pos){
        return !w.hasChunkAt(pos)||!w.getWorldBorder().isWithinBounds(pos)||w.getBlockEntity(pos)!=null
            ||PlacedResources.of(w).contains(pos);
    }
    private static boolean danger(ServerLevel w,BlockPos pos){
        for(var dir:Direction.values()){
            var b=pos.relative(dir);
            if(!w.hasChunkAt(b)||!w.getFluidState(b).isEmpty()||w.getBlockEntity(b)!=null
                ||w.getBlockState(b).is(BlockTags.PLANKS))return true;
        }
        return w.getBlockState(pos.above()).getBlock() instanceof FallingBlock
            ||!w.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new AABB(pos.above()).deflate(.01)).isEmpty();
    }
    private static boolean soil(BlockState soil){
        return soil.is(BlockTags.DIRT)||soil.is(Blocks.GRASS_BLOCK)||soil.is(Blocks.PODZOL)
            ||soil.is(Blocks.MOSS_BLOCK)||soil.is(Blocks.MYCELIUM);
    }
    private static Block sapling(BlockState s){
        if(s.is(Blocks.OAK_LOG))return Blocks.OAK_SAPLING;
        if(s.is(Blocks.DARK_OAK_LOG))return Blocks.DARK_OAK_SAPLING;
        if(s.is(Blocks.BIRCH_LOG))return Blocks.BIRCH_SAPLING;
        if(s.is(Blocks.SPRUCE_LOG))return Blocks.SPRUCE_SAPLING;
        if(s.is(Blocks.JUNGLE_LOG))return Blocks.JUNGLE_SAPLING;
        if(s.is(Blocks.CHERRY_LOG))return Blocks.CHERRY_SAPLING;
        if(s.is(Blocks.ACACIA_LOG))return Blocks.ACACIA_SAPLING;
        if(s.is(Blocks.PALE_OAK_LOG))return Blocks.PALE_OAK_SAPLING;
        return null;
    }
    private static Target tree(ServerLevel w,BlockPos root,BlockState base){
        if(!soil(w.getBlockState(root.below()))||sapling(base)==null)return null;
        var logs=new LinkedHashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();
        queue.add(root.immutable());
        logs.add(root.immutable());
        int top=0;
        var crown=new HashSet<BlockPos>();
        while(!queue.isEmpty()){
            var b=queue.remove();
            int h=b.getY()-root.getY();
            if(h<0||h>=40||Math.abs(b.getX()-root.getX())>9||Math.abs(b.getZ()-root.getZ())>9
                    ||protectedAt(w,b)||danger(w,b))return null;
            if(h==0 && (!soil(w.getBlockState(b.below()))||
                    w.getBlockState(b).getValue(BlockStateProperties.AXIS)!=Direction.Axis.Y))return null;
            top=Math.max(h,top);
            for(var n:BlockPos.betweenClosed(b.offset(-1,-1,-1),b.offset(1,1,1))){
                if(!w.hasChunkAt(n))return null;
                var state=w.getBlockState(n);
                if(state.is(base.getBlock())){
                    if(logs.add(n.immutable()))queue.add(n.immutable());
                    if(logs.size()>256)return null;
                }else if(naturalLeaf(state)){
                    if(h>=2)crown.add(n.immutable());
                }else if(b.distManhattan(n)==1 && n.getY()>=root.getY() && !state.isAir()
                    && (!state.getCollisionShape(w,n).isEmpty()||state.is(BlockTags.LOGS)))return null;
            }
        }
        var roots=logs.stream().filter(b->b.getY()==root.getY()).toList();
        if(top<2||crown.size()<6||roots.size()!=1&&roots.size()!=4)return null;
        for(var a:roots)for(var b:roots)
            if(Math.abs(a.getX()-b.getX())>1||Math.abs(a.getZ()-b.getZ())>1)return null;
        return new Target(root.immutable(),Mode.WOOD,base,logs.size(),logs);
    }
    // Only take leaves whose shortest support paths all lead to this tree.
    private static Set<BlockPos> canopy(ServerLevel w,Set<BlockPos> logs){
        var result=new LinkedHashSet<BlockPos>();
        Set<BlockPos> layer=logs;
        for(int d=1;d<=6&&!layer.isEmpty();d++){
            var next=new HashSet<BlockPos>();
            for(var b:layer)for(var dir:Direction.values()){
                var n=b.relative(dir);
                if(!w.hasChunkAt(n))continue;
                var state=w.getBlockState(n);
                if(!naturalLeaf(state)||!state.hasProperty(LeavesBlock.DISTANCE)
                        ||state.getValue(LeavesBlock.DISTANCE)!=d||!state.getFluidState().isEmpty())continue;
                boolean shared=false;
                for(var side:Direction.values()){
                    var adj=n.relative(side);
                    if(!w.hasChunkAt(adj)){shared=true;break;}
                    var s=w.getBlockState(adj);
                    if(s.is(BlockTags.LOGS)&&!logs.contains(adj)||
                            s.hasProperty(LeavesBlock.DISTANCE)&&s.getValue(LeavesBlock.DISTANCE)<d&&!result.contains(adj)){
                        shared=true;break;
                    }
                }
                if(!shared)next.add(n);
            }
            result.addAll(next);
            if(result.size()>1200)return Set.of();
            layer=next;
        }
        return result;
    }
    private static final class Timber {
        final Target tree;
        final ArrayDeque<BlockPos> remaining;
        final Set<BlockPos> leaves;
        Timber(ServerLevel w,Target t){
            tree=t;
            var logs=new ArrayList<>(t.logs);
            logs.sort(Comparator.comparingInt((BlockPos b)->b.getY()).thenComparingDouble(b->b.distSqr(t.pos)));
            remaining=new ArrayDeque<>(logs);
            leaves=canopy(w,t.logs);
        }
        Timber(Target t,Collection<BlockPos> left,Collection<BlockPos> oldLeaves){
            tree=t;remaining=new ArrayDeque<>(left);leaves=new LinkedHashSet<>(oldLeaves);
        }
    }
    // Keep partially cut trees available after a pause or a change of tools.
    private static final Map<ServerLevel,List<Timber>> unfinished=new WeakHashMap<>();
    private Timber timber;
    private int nextSwing;
    private boolean restored;
    private static void forgetTimber(Allay a){
        a.removeTag(LUMBER);
        if(a.level()!=null&&a.level().getServer()!=null)WorkSites.of(a.level().getServer()).clear(a.getUUID(),"timber");
    }
    static void forget(Allay a){a.removeTag(LUMBER);forgetTimber(a);CraftOrders.interrupt(a);}
    private static void saveTimber(Allay a,Timber t){
        var tokens=new ArrayList<String>();
        tokens.add("v1");tokens.add(a.level().dimension().identifier().toString());
        tokens.add("root|"+t.tree.pos.getX()+"|"+t.tree.pos.getY()+"|"+t.tree.pos.getZ());
        tokens.add("block|"+BuiltInRegistries.BLOCK.getId(t.tree.state.getBlock()));
        for(var pos:t.tree.logs)tokens.add("all|"+pos.getX()+"|"+pos.getY()+"|"+pos.getZ());
        for(var pos:t.remaining)tokens.add("left|"+pos.getX()+"|"+pos.getY()+"|"+pos.getZ());
        for(var pos:t.leaves)tokens.add("leaf|"+pos.getX()+"|"+pos.getY()+"|"+pos.getZ());
        WorkSites.of(a.level().getServer()).store(a.getUUID(),"timber",tokens);
    }
    private static BlockPos readPos(String[] p,int at){return new BlockPos(Integer.parseInt(p[at]),Integer.parseInt(p[at+1]),Integer.parseInt(p[at+2]));}
    /** Rebuild only the remaining plan; every existing log is checked against the live world again when cut. */
    private boolean restoreTimber(ServerPlayer p,Allay a,Mode request){
        var sites=WorkSites.of(p.level().getServer());
        var tokens=sites.load(a.getUUID(),"timber");
        if(tokens.isEmpty()||(request!=Mode.WOOD&&request!=Mode.AUTO))return false;
        if(tokens.size()<4||!"v1".equals(tokens.getFirst())||!p.level().dimension().identifier().toString().equals(tokens.get(1)))return false;
        try{
            BlockPos root=null;int blockId=-1;var all=new LinkedHashSet<BlockPos>();var left=new ArrayDeque<BlockPos>();var leaves=new LinkedHashSet<BlockPos>();
            for(var token:tokens.subList(2,tokens.size())){
                var s=token.split("\\|",-1);
                switch(s[0]){
                    case "root" -> root=readPos(s,1);
                    case "block" -> blockId=Integer.parseInt(s[1]);
                    case "all" -> all.add(readPos(s,1));
                    case "left" -> left.addLast(readPos(s,1));
                    case "leaf" -> leaves.add(readPos(s,1));
                    default -> throw new IllegalArgumentException("token");
                }
            }
            if(root==null||!all.contains(root)||blockId<0||blockId>=BuiltInRegistries.BLOCK.size())throw new IllegalArgumentException("header");
            var block=BuiltInRegistries.BLOCK.byId(blockId);
            if(block==Blocks.AIR)throw new IllegalArgumentException("air");
            var plans=unfinished.computeIfAbsent(p.level(),ignored->new ArrayList<>());
            Timber found=null;for(var old:plans)if(old.tree.pos.equals(root)){found=old;break;}
            if(found!=null){timber=found;target=found.tree;}
            else{
                left.removeIf(pos->p.level().hasChunkAt(pos)&&!p.level().getBlockState(pos).is(block));
                var t=new Target(root,Mode.WOOD,block.defaultBlockState(),all.size(),all);
                timber=new Timber(t,left,leaves);target=t;plans.add(timber);
            }
            started=a.tickCount;nextSwing=0;progress=0;
            WorkFeedback.work(a,"恢复上次没砍完的树，继续收尾");
            saveTimber(a,timber);
            return true;
        }catch(RuntimeException error){
            sites.clear(a.getUUID(),"timber");return false;
        }
    }
    private static void replant(ServerPlayer p,Allay a,Packs.Bag bag,Timber plan){
        var w=p.level();
        var t=plan.tree;
        var roots=t.logs.stream().filter(b->b.getY()==t.pos.getY()).toList();
        for(var b:plan.leaves){
            if(!w.hasChunkAt(b)||!w.mayInteract(p,b)||protectedAt(w,b)||!reaches(w,a,a.position(),b))continue;
            var s=w.getBlockState(b);
            if(!naturalLeaf(s)||!s.getFluidState().isEmpty()||s.getValue(LeavesBlock.DISTANCE)!=7)continue;
            var drops=Block.getDrops(s,w,b,null,a,ItemStack.EMPTY);
            if(bag.canStore(a,drops)&&w.destroyBlock(b,false,a,512))bag.deposit(a,drops);
        }
        var plant=sapling(t.state);
        var seed=plant.asItem();
        if(bag.countItem(seed)<roots.size())return;
        for(var b:roots)if(!w.mayInteract(p,b)||!w.isEmptyBlock(b)||!plant.defaultBlockState().canSurvive(w,b)
            ||!w.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,new AABB(b)).isEmpty())return;
        for(var b:roots){
            if(w.setBlockAndUpdate(b,plant.defaultBlockState())){
                for(var stack:bag.getItems())if(stack.is(seed)){stack.shrink(1);bag.setChanged();break;}
            }
        }
        return;
    }
    static void avoid(Allay a,BlockPos b){
        jobs.computeIfAbsent(a,ignored->new ResourceWork()).skipped.put(b.immutable(),a.tickCount+400);
    }
    static boolean avoided(Allay a,BlockPos b){
        var j=jobs.get(a);return j!=null&&j.skipped.getOrDefault(b,0)>a.tickCount;
    }
    static boolean canExplore(ServerPlayer p,Allay a,BlockPos b,Item i){
        var j=jobs.computeIfAbsent(a,ignored->new ResourceWork());var w=p.level();
        if(j.claimed(a,b)||avoided(a,b))return false;
        int r=i==Items.OAK_LOG?11:1;
        for(int x:new int[]{-r,r})for(int z:new int[]{-r,r})if(!w.hasChunkAt(b.offset(x,0,z)))return false;
        if(i==Items.OAK_LOG)return identify(w,b,Mode.WOOD)!=null;
        if(!w.isEmptyBlock(b.above())||!w.getBlockState(b.below()).isSolidRender())return false;
        return i==Items.COBBLESTONE?j.stone(w,b)!=null:identify(w,b,Mode.MINE)!=null;
    }
    static void beginRemote(ServerPlayer p,Allay a,Packs.Bag bag,BlockPos b,Item item){
        var j=jobs.computeIfAbsent(a,ignored->new ResourceWork());var w=p.level();
        var t=item==Items.COBBLESTONE?j.stone(w,b):identify(w,b,item==Items.OAK_LOG?Mode.WOOD:Mode.MINE);
        if(t==null)return;
        if(t.type==Mode.MINE){
            var pick=supplyTool(a,bag,Mode.MINE,t.state);
            if(pick==null||Block.getDrops(t.state,w,b,null,a,pick).stream().noneMatch(s->s.is(item))){avoid(a,b);return;}
        }
        j.restored=true;j.target=t;j.started=a.tickCount;j.sourcing=true;
    }
    static boolean buildingMine(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var j=jobs.get(a);
        if(j==null||!j.sourcing||j.target==null||j.target.type!=Mode.MINE)return false;
        var t=j.target;
        if(Blueprint.reserved(a,t.pos)||!p.mayBuild()||!p.level().mayInteract(p,t.pos)
                ||protectedAt(p.level(),t.pos)||danger(p.level(),t.pos)||supplyTool(a,bag,Mode.MINE,t.state)==null){
            j.reset(a,true);return true;
        }
        j.run(p,a,k,bag,Mode.MINE);
        return true;
    }
    static boolean buildingPick(Allay a,Packs.Bag bag,Item wanted){
        var state=(wanted==Items.RAW_IRON?Blocks.IRON_ORE:wanted==Items.COAL?Blocks.COAL_ORE:Blocks.STONE).defaultBlockState();
        return supplyTool(a,bag,Mode.MINE,state)!=null;
    }
    static void quarry(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,Item wanted,int goal){
        var j=jobs.computeIfAbsent(a,ignored->new ResourceWork());
        if(a.tickCount<j.scan)return;
        j.scan=a.tickCount+30;
        var w=p.level();var center=p.blockPosition();
        double best=400;
        for(var pos:BlockPos.betweenClosed(center.offset(-8,-3,-8),center.offset(8,3,8))){
            double d=pos.distToCenterSqr(a.position());
            if(d>=best||!w.hasChunkAt(pos)||Fetch.far(a,p,pos,72))continue;
            var s=w.getBlockState(pos);
            if(wanted==Items.COBBLESTONE?!s.is(Blocks.STONE):
               wanted==Items.COAL?!(s.is(Blocks.COAL_ORE)||s.is(Blocks.DEEPSLATE_COAL_ORE)):
               !(s.is(Blocks.IRON_ORE)||s.is(Blocks.DEEPSLATE_IRON_ORE)))continue;
            if(j.skipped.getOrDefault(pos,0)>a.tickCount||j.claimed(a,pos)||Blueprint.reserved(a,pos)
                ||!w.mayInteract(p,pos)||!w.isEmptyBlock(pos.above())||!w.getBlockState(pos.below()).isSolidRender())continue;
            var t=wanted==Items.COBBLESTONE?j.stone(w,pos):identify(w,pos,Mode.MINE);
            if(t==null)continue;
            var pick=supplyTool(a,bag,Mode.MINE,s);
            if(pick==null||Block.getDrops(s,w,pos,null,a,pick).stream().noneMatch(drop->drop.is(wanted)))continue;
            best=d;j.target=t;
        }
        if(j.target==null){
            Expedition.seek(p,a,wanted,goal);
            return;
        }
        Expedition.remember(p,j.target.pos);
        j.restored=true;j.sourcing=true;j.started=a.tickCount;
        buildingMine(p,a,k,bag);
    }
    static boolean buildingTree(Allay a){
        var job=jobs.get(a);
        return job!=null&&job.sourcing&&job.target!=null&&job.target.type==Mode.WOOD||a.entityTags().contains(LUMBER);
    }
    static void buildingOak(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var j=jobs.computeIfAbsent(a,ignored->new ResourceWork());
        var w=p.level();
        if(j.target==null&&a.entityTags().contains(LUMBER)){
            if(!j.restoreTimber(p,a,Mode.WOOD))a.removeTag(LUMBER);
            else j.sourcing=true;
        }
        if(j.target==null){
            if(a.tickCount<j.scan)return;
            j.scan=a.tickCount+30;
            var center=p.blockPosition();
            double best=256;
            for(var pos:BlockPos.betweenClosed(center.offset(-8,-3,-8),center.offset(8,3,8))){
                double d=pos.distToCenterSqr(a.position());
                if(d>=best||!w.hasChunkAt(pos)||!w.getBlockState(pos).is(Blocks.OAK_LOG)
                    ||j.skipped.getOrDefault(pos,0)>a.tickCount||!w.mayInteract(p,pos)
                    ||!w.getWorldBorder().isWithinBounds(pos)||j.claimed(a,pos))continue;
                var t=identify(w,pos,Mode.WOOD);
                if(t!=null){j.target=t;best=d;}
            }
            if(j.target==null){Expedition.seek(p,a,Items.OAK_LOG,1);return;}
            Expedition.remember(p,j.target.pos);
            j.sourcing=true;j.started=a.tickCount;
        }
        if(a.tickCount-j.started>180){j.reset(a,true);return;}
        j.chop(p,a,k,bag,supplyTool(a,bag,Mode.WOOD,j.target.state));
    }
    private boolean chop(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,ItemStack axe){
        var w=p.level();
        var plans=unfinished.computeIfAbsent(w,ignored->new ArrayList<>());
        if(timber==null){
            if(Trail.approaching(a)||!reaches(w,a,a.position(),target.pos)||a.isInWater()){
                if(!Trail.approach(p,a,k,target.pos)){
                    if(a.isInWater())WorkFeedback.notice(p,a,"WATER","我在水里够不到目标，先让我上岸。");
                    else WorkFeedback.notice(p,a,"UNREACHABLE","走不到这棵树旁边，可能被挡住了。");
                    reset(a,true);return false;
                }
                WorkFeedback.work(a,"正在走近要砍的树");
                return true;
            }
            if(!target.equals(identify(w,target.pos,Mode.WOOD))){
                WorkFeedback.notice(p,a,"TARGET_LOST","这棵树变了或者少了一截，我重新找一棵。");
                reset(a,true);return false;
            }
            timber=new Timber(w,target);
            if(Blueprint.pending(a)&&sourcing)a.addTag(LUMBER);
            saveTimber(a,timber);
        }
        if(a.tickCount<nextSwing){WorkFeedback.work(a,axe.isEmpty()?"先徒手收集制工具的木材":"正在砍树，挥舞斧头");return true;}
        if(timber.remaining.isEmpty()){
            if(Pillar.busy(a)){Pillar.retreat(a);return true;}
            replant(p,a,bag,timber);
            plans.remove(timber);
            forgetTimber(a);
            WorkFeedback.work(a,"这一棵树砍完了，看看附近还有没有");
            reset(a,false);
            return true;
        }
        var b=timber.remaining.peek();
        if(b.getY()-target.pos.getY()>=4){
            if(!Pillar.rise(p,a,bag,target.pos,b,timber.remaining.stream().mapToInt(pos->pos.getY()-target.pos.getY()-3).max().orElse(0))){
                if(Pillar.descending(a))reset(a,true);
                else if(Pillar.digging(a))started=a.tickCount;
                return true;
            }
        }
        var aim=surface(w,a,a.position(),b,4.5);
        if(aim==null||Trail.approaching(a)||a.isInWater()){
            if(progress>0){w.destroyBlockProgress(a.getId(),b,-1);progress=0;}
            if(!Trail.approaching(a)&&!a.isInWater()){
                BlockPos next=null;
                for(var other:timber.remaining){
                    if(other.getY()>b.getY())break;
                    if(surface(w,a,a.position(),other,4.5)!=null){next=other;break;}
                }
                if(next!=null){
                    timber.remaining.remove(next);
                    timber.remaining.addFirst(next);
                    WorkFeedback.work(a,"这一面被挡住了，换个方向砍");
                    saveTimber(a,timber);
                    return true;
                }
            }
            if(Pillar.busy(a)){WorkFeedback.notice(p,a,"UNREACHABLE","垫高后还是够不到这截原木，我先退回来。");reset(a,true);return false;}
            if(!Trail.approach(p,a,k,b)){
                if(a.isInWater())WorkFeedback.notice(p,a,"WATER","我在水里够不到目标，先让我上岸。");
                else WorkFeedback.notice(p,a,"UNREACHABLE","这截原木被挡住了，我走不过去也够不着。");
                reset(a,true);return false;
            }
            WorkFeedback.work(a,"正在绕到能砍到这截原木的位置");
            return true;
        }
        var state=w.getBlockState(b);
        if(!state.is(target.state.getBlock())||protectedAt(w,b)||!w.mayInteract(p,b)||danger(w,b)){
            if(!state.is(target.state.getBlock()))WorkFeedback.notice(p,a,"TARGET_LOST","这截原木已经不在了，我重新找。");
            else if(protectedAt(w,b))WorkFeedback.notice(p,a,"PROTECTED","这块木头受保护，我不能拆。");
            else if(!w.mayInteract(p,b))WorkFeedback.notice(p,a,"NO_PERMISSION","这里不让我拆方块，我没有权限。");
            else WorkFeedback.notice(p,a,"DANGER","旁边有水、岩浆、木板或掉落风险，这里不能砍。");
            if(!state.is(target.state.getBlock())||protectedAt(w,b)){plans.remove(timber);forgetTimber(a);}
            reset(a,true);return false;
        }
        var dir=aim.subtract(a.position().add(0,.95,0));
        float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
        a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);
        a.setXRot((float)Math.clamp(-Math.toDegrees(Math.atan2(dir.y,dir.horizontalDistance())),-75,45));
        int duration=Math.clamp((int)Math.ceil(30*state.getDestroySpeed(w,b)/Math.max(1,axe.getDestroySpeed(state))),6,98);
        if(progress%6==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        w.destroyBlockProgress(a.getId(),b,Math.min(9,progress*10/duration));
        WorkFeedback.work(a,axe.isEmpty()?"先徒手收集制工具的木材":"正在砍树，挥舞斧头");
        if(++progress<duration)return true;
        var drops=Block.getDrops(state,w,b,null,a,axe);
        if(!bag.canStore(a,drops)){Depot.send(p,a);WorkFeedback.notice(p,a,"BAG_FULL","背包满了，掉下来的木头装不下。");reset(a,true);return false;}
        if(surface(w,a,a.position(),b,4.5)==null){WorkFeedback.notice(p,a,"OCCLUDED","这截原木突然被挡住了，我看不见也砍不到。");reset(a,true);return false;}
        if(!w.destroyBlock(b,false,a,512)){WorkFeedback.notice(p,a,"CANNOT_BREAK","这块原木现在拆不动，可能被保护或挡住了。");reset(a,true);return false;}
        w.destroyBlockProgress(a.getId(),b,-1);
        if(axe.isDamageableItem())axe.hurtAndBreak(1,w,null,ignored->{});
        if(!sourcing){
            Fetch.record(a,drops);
            Depot.record(p,a,bag,target==null?Mode.GATHER:target.type,drops);
        }
        bag.deposit(a,drops);
        if(!sourcing&&bag.getItems().stream().noneMatch(ItemStack::isEmpty))Depot.send(p,a);
        timber.remaining.remove();
        saveTimber(a,timber);
        if(!plans.contains(timber))plans.add(timber);
        progress=0;
        started=a.tickCount;
        nextSwing=started+5;
        return true;
    }
    private static boolean naturalLeaf(BlockState s){
        return s.is(BlockTags.LEAVES)&&s.hasProperty(BlockStateProperties.PERSISTENT)&&!s.getValue(BlockStateProperties.PERSISTENT);
    }
    private static Item seed(BlockState s) {
        if(s.is(Blocks.WHEAT))return Items.WHEAT_SEEDS;
        if(s.is(Blocks.BEETROOTS))return Items.BEETROOT_SEEDS;
        if(s.is(Blocks.CARROTS))return Items.CARROT;
        if(s.is(Blocks.POTATOES))return Items.POTATO;
        return null;
    }
    static Mode survey(ServerLevel w,BlockPos b,Mode mode){var t=identify(w,b,mode);return t==null?null:t.type;}
    private static Target identify(ServerLevel w,BlockPos b,Mode request){
        var s=w.getBlockState(b);
        if(request==Mode.AUTO||request==Mode.GATHER){
            boolean ripe=s.getBlock() instanceof CropBlock crop && seed(s)!=null && crop.isMaxAge(s);
            boolean berry=s.is(Blocks.SWEET_BERRY_BUSH)&&s.getValue(SweetBerryBushBlock.AGE)==3;
            boolean cane=s.is(Blocks.SUGAR_CANE)&&w.getBlockState(b.below()).is(Blocks.SUGAR_CANE)&&w.isEmptyBlock(b.above());
            if(ripe||berry||cane)return new Target(b.immutable(),Mode.GATHER,s,1);
        }
        if((request==Mode.AUTO||request==Mode.MINE)&&s.is(BlockTags.ORES)&&exposed(w,b)
                &&!protectedAt(w,b)&&!danger(w,b)){
            for(var dir:Direction.values()){
                var neighbor=w.getBlockState(b.relative(dir));
                if(neighbor.is(BlockTags.STONE_ORE_REPLACEABLES)||neighbor.is(Blocks.DEEPSLATE)||neighbor.is(Blocks.NETHERRACK))
                    return new Target(b.immutable(),Mode.MINE,s,1);
            }
        }
        if((request==Mode.AUTO||request==Mode.WOOD)&&s.is(BlockTags.LOGS)){
            return tree(w,b,s);
        }
        return null;
    }
    // Trace to a point just inside the face. A miss never counts as permission to break.
    private static boolean firstHit(ServerLevel w,Allay a,Vec3 eyes,BlockPos b,Vec3 end,double range){
        if(eyes.distanceToSqr(end)>range*range||BlockPos.containing(eyes).equals(b))return false;
        var hit=w.clip(new ClipContext(eyes,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,a));
        return hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(b);
    }
    static boolean topVisible(Allay a,BlockPos b){
        return firstHit((ServerLevel)a.level(),a,a.position().add(0,.95,0),b,Vec3.atCenterOf(b).add(0,a.level().getBlockState(b).is(Blocks.FARMLAND)?.43:.49,0),3.45);
    }
    private static Vec3 surface(ServerLevel w,Allay a,Vec3 feet,BlockPos b,double reach){
        var eyes=feet.add(0,.95,0);
        var center=Vec3.atCenterOf(b);
        if(eyes.distanceToSqr(center)>(reach+1)*(reach+1)||!w.hasChunkAt(b))return null;
        if(firstHit(w,a,eyes,b,center,reach))return center;
        for(var face:Direction.values()){
            var normal=Vec3.atLowerCornerOf(face.getUnitVec3i());
            if(eyes.subtract(center).dot(normal)<=.5)continue;
            var aim=center.add(normal.scale(.49));
            if(firstHit(w,a,eyes,b,aim,reach))return aim;
        }
        return null;
    }
    static boolean reaches(ServerLevel w,Allay a,Vec3 feet,BlockPos b){
        return feet.distanceToSqr(Vec3.atCenterOf(b))>=.60&&surface(w,a,feet,b,3.45)!=null;
    }
    static String assignment(Allay a){
        var job=jobs.get(a);
        if(job==null||job.target==null)return "寻找目标";
        return job.target.type.title+" "+job.target.pos.toShortString();
    }
    private static double rank(Allay a,Packs.Bag bag,Target t,double distance){
        if(!Team.joined(a))return distance;
        double score=distance;
        if(!hasUsableTool(a,bag,t.type,t.state))score+=160;
        for(var pair:jobs.entrySet()){
            var peer=pair.getKey();var other=pair.getValue().target;
            if(peer!=null&&peer!=a&&peer.isAlive()&&peer.level()==a.level()&&Team.joined(peer)
                &&other!=null&&other.type==t.type)score+=110;
        }
        return score;
    }
    private boolean claimed(Allay a,BlockPos b){
        for(var pair:jobs.entrySet()){
            var other=pair.getKey();
            var job=pair.getValue();
            if(other!=null&&other!=a&&other.isAlive()&&other.level()==a.level()&&job.target!=null&&(job.target.pos.equals(b)||job.target.logs.contains(b)))return true;
        }
        return false;
    }
    private static ItemStack supplyTool(Allay a,Packs.Bag bag,Mode type,BlockState state){
        if(usable(a.getMainHandItem(),type,state))return a.getMainHandItem();
        for(var s:bag.getItems())if(usable(s,type,state))return s;
        return type==Mode.WOOD?ItemStack.EMPTY:null;
    }
    private final Set<BlockPos> quarried=new HashSet<>();
    private Target stone(ServerLevel w,BlockPos b){
        var s=w.getBlockState(b);
        if((!s.is(Blocks.STONE)&&!s.is(Blocks.DEEPSLATE))||protectedAt(w,b)||danger(w,b)
                ||!exposed(w,b)||!w.isEmptyBlock(b.above()))return null;
        var below=w.getBlockState(b.below());
        if(!below.is(Blocks.STONE)&&!below.is(Blocks.DEEPSLATE)&&!soil(below))return null;
        int natural=0;
        for(var d:Direction.Plane.HORIZONTAL){
            var n=b.relative(d);
            var side=w.getBlockState(n);
            if(side.isAir()){if(quarried.contains(n))natural++;continue;}
            if(!side.is(Blocks.STONE)&&!side.is(Blocks.DEEPSLATE)&&!side.is(BlockTags.ORES)&&!soil(side))return null;
            if(!PlacedResources.of(w).contains(n))natural++;
        }
        if(natural==0&&!below.is(Blocks.STONE)&&!below.is(Blocks.DEEPSLATE))return null;
        return new Target(b.immutable(),Mode.MINE,s,1);
    }
    private boolean source(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,Mode need,BlockState forBlock){
        if(Pillar.busy(a)||CraftOrders.pending(a)||Smelting.pending(a))return false;
        var w=p.level();
        var center=Fetch.center(a,p);
        boolean mining=need==Mode.MINE;
        boolean tier=mining&&!usable(new ItemStack(Items.WOODEN_PICKAXE),Mode.MINE,forBlock);
        var stoneState=Blocks.STONE.defaultBlockState();
        boolean canPick=supplyTool(a,bag,Mode.MINE,stoneState)!=null;
        boolean wantStone=tier && (usable(new ItemStack(Items.STONE_PICKAXE),Mode.MINE,forBlock)
            ||supplyTool(a,bag,Mode.MINE,Blocks.IRON_ORE.defaultBlockState())==null);
        int rocks=bag.countItem(Items.COBBLESTONE)+bag.countItem(Items.COBBLED_DEEPSLATE)+bag.countItem(Items.BLACKSTONE);
        int woodNeeded=(bag.countItem(Items.STICK)>=2?0:2)+(tier&&canPick?0:need==Mode.GATHER?2:3);
        if(Bench.needsKit(p,a,bag))woodNeeded+=4;
        boolean wood=CraftOrders.lumber(bag)<woodNeeded;
        if(wood&&Team.ask(p,a,bag,need,forBlock,true))return true;
        if(!wood&&tier&&!canPick){
            String why=CraftOrders.startTool(p,a,k,bag,Mode.MINE,stoneState);
            if(why==null)return true;
            return false;
        }
        boolean furnaceStone=tier&&!wantStone&&bag.countItem(Items.RAW_IRON)>0
            &&bag.countItem(Items.FURNACE)==0&&bag.countItem(Items.COBBLESTONE)<8
            &&bag.countItem(Items.COAL)+bag.countItem(Items.CHARCOAL)>0;
        if(!wood&&!(wantStone&&rocks<3)&&!furnaceStone)return false;
        Target best=null;
        double distance=Fetch.active(a)?Double.MAX_VALUE:100;
        for(var b:BlockPos.betweenClosed(center.offset(-8,wood?-3:0,-8),center.offset(8,3,8))){
            double d=b.distToCenterSqr(a.position());
            if(d>=distance||Fetch.far(a,p,b,72)||!w.hasChunkAt(b)||skipped.containsKey(b)
                ||!w.mayInteract(p,b)||!w.getWorldBorder().isWithinBounds(b))continue;
            var found=wood?identify(w,b,Mode.WOOD):stone(w,b);
            if(found==null||claimed(a,b))continue;
            if(!wood){
                var pick=supplyTool(a,bag,Mode.MINE,found.state);
                if(pick==null)continue;
                var material=furnaceStone?Items.COBBLESTONE:found.state.is(Blocks.STONE)?Items.COBBLESTONE:Items.COBBLED_DEEPSLATE;
                if(Block.getDrops(found.state,w,b,null,a,pick).stream().noneMatch(s->s.is(material)))continue;
            }
            distance=d;best=found;
        }
        if(best==null)return false;
        sourcing=true;
        target=best;
        started=a.tickCount;
        if(wood)a.addTag(LUMBER);
        WorkFeedback.work(a,wood?"缺木材，先取一棵天然树":"准备挖取露出的石材");
        return true;
    }
    private void search(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,Mode request){
        var w=p.level();
        var center=Fetch.center(a,p);
        scan=a.tickCount+26;
        skipped.values().removeIf(until->until<=a.tickCount);
        double best=Fetch.active(a)||Team.joined(a)?Double.MAX_VALUE:100;
        boolean sawMissing=false,sawDenied=false,sawClaimed=false;
        Mode missingType=null;BlockState missingState=null;
        ToolNeed missing=null;
        if(request==Mode.WOOD||request==Mode.AUTO){
            for(var plan:unfinished.getOrDefault(w,List.of())){
                var t=plan.tree;
                if(Fetch.far(a,p,t.pos,72)||!w.hasChunkAt(t.pos)||skipped.containsKey(t.pos)
                    ||claimed(a,t.pos))continue;
                if(tool(a,bag,Mode.WOOD,t.state)==null){
                    sawMissing=true;if(missing==null)missing=missingTool(a,bag,Mode.WOOD,t.state);
                    if(missingType==null){missingType=Mode.WOOD;missingState=t.state;}
                    continue;
                }
                timber=plan;target=t;started=a.tickCount;return;
            }
        }
        for(var b:BlockPos.betweenClosed(center.offset(-8,-3,-8),center.offset(8,3,8))){
            double score=b.distToCenterSqr(a.position());
            if(score>=best||Fetch.far(a,p,b,72)||!w.hasChunkAt(b)||skipped.containsKey(b))continue;
            var found=identify(w,b,request);
            if(found==null)continue;
            if(claimed(a,b)){sawClaimed=true;continue;}
            if(!w.mayInteract(p,b)||!w.getWorldBorder().isWithinBounds(b)){sawDenied=true;continue;}
            if(tool(a,bag,found.type,found.state)==null){
                sawMissing=true;if(missing==null)missing=missingTool(a,bag,found.type,found.state);
                if(missingType==null){missingType=found.type;missingState=found.state;}
                continue;
            }
            score=rank(a,bag,found,score);
            if(score>=best)continue;
            best=score;
            target=found;
        }
        started=a.tickCount;
        if(target!=null)return;
        if(sawMissing){
            if(missingType!=null){
                if(promoteHandTool(a,bag,missingType,missingState)){scan=a.tickCount;return;}
                var needed=missingType;var wanted=missingState;
                if(Depot.supply(p,a,bag,s->usable(s,needed,wanted),1)){scan=a.tickCount;return;}
                if(Team.ask(p,a,bag,needed,wanted,false)){scan=a.tickCount;return;}
                if(Team.joined(a)&&sawClaimed){
                    WorkFeedback.work(a,"队友正在处理，等待下一处目标");return;
                }
                String why=CraftOrders.startTool(p,a,k,bag,missingType,missingState);
                if(why!=null&&!why.contains("空位")&&source(p,a,k,bag,missingType,missingState))return;
                if(why==null)return;
                missing=new ToolNeed(missing.code(),missing.detail()+" 想自己做，材料还不够："+why+"。");
            }
            WorkFeedback.notice(p,a,missing.code(),missing.detail());
        }
        else if(sawDenied)WorkFeedback.notice(p,a,"NO_PERMISSION","附近的目标不能动，我没有权限或它超出了边界。");
        else if(sawClaimed&&Team.joined(a))WorkFeedback.work(a,"队友已接手，等待下一处目标");
        else if(sawClaimed)WorkFeedback.notice(p,a,"CLAIMED","附近的目标已经有姐妹在忙了，我等一等。");
        else if(skipped.values().stream().anyMatch(until->until>a.tickCount))return;
        else finishOrder(p,a,k);
    }
    static boolean harvest(ServerPlayer p,Allay a,Packs.Bag bag,BlockPos pos,ItemStack hoe){
        var t=identify(p.level(),pos,Mode.GATHER);
        return t!=null&&new ResourceWork().finish(p,a,bag,t,hoe);
    }
    private boolean finish(ServerPlayer p,Allay a,Packs.Bag bag,Target t,ItemStack tool){
        var w=p.level();
        if(!t.equals(t.type==Mode.MINE&&(t.state.is(Blocks.STONE)||t.state.is(Blocks.DEEPSLATE))?stone(w,t.pos):identify(w,t.pos,t.type))){
            WorkFeedback.notice(p,a,"TARGET_LOST","目标变了，我重新找。");
            return false;
        }
        if(!reaches(w,a,a.position(),t.pos)){
            WorkFeedback.notice(p,a,"OCCLUDED","目标突然被挡住了，我看不见也够不到。");
            return false;
        }
        if(t.type==Mode.WOOD)return false;
        var drops=new ArrayList<ItemStack>();
        BlockState replacement=null;
        boolean berry=t.state.is(Blocks.SWEET_BERRY_BUSH);
        if(berry){
            drops.add(new ItemStack(Items.SWEET_BERRIES,2+w.getRandom().nextInt(2)));
            replacement=t.state.setValue(SweetBerryBushBlock.AGE,1);
        }
        for(int i=0;i<t.height;i++){
            var b=t.pos.above(i);
            if(!w.mayInteract(p,b)||!w.getWorldBorder().isWithinBounds(b)){
                WorkFeedback.notice(p,a,"NO_PERMISSION","这里不让我收获，我没有权限或超出了边界。");
                return false;
            }
            if(!berry)drops.addAll(Block.getDrops(w.getBlockState(b),w,b,null,a,tool));
        }
        if(t.state.getBlock() instanceof CropBlock crop){
            var seed=seed(t.state);
            var stock=drops.stream().filter(s->s.is(seed)).findFirst();
            if(stock.isEmpty()){
                WorkFeedback.notice(p,a,"NO_SEED","收获后没有种子可以补种，先给我些"+new ItemStack(seed).getHoverName().getString()+"。");
                return false;
            }
            stock.get().shrink(1);
            replacement=crop.getStateForAge(0);
        }
        if(!bag.canStore(a,drops)){
            Depot.send(p,a);
            WorkFeedback.notice(p,a,"BAG_FULL","背包满了，收获的东西装不下。");
            return false;
        }
        if(replacement!=null){
            if(!w.setBlockAndUpdate(t.pos,replacement)){
                WorkFeedback.notice(p,a,"CANNOT_BREAK","这里没能改种，可能被占住或受保护了。");
                return false;
            }
            w.levelEvent(2001,t.pos,Block.getId(t.state));
        }else{
            for(int i=t.height-1;i>=0;i--){
                if(!reaches(w,a,a.position(),t.pos.above(i))){
                    WorkFeedback.notice(p,a,"OCCLUDED","收获时突然被挡住了，我看不见目标。");
                    return false;
                }
                if(!w.destroyBlock(t.pos.above(i),false,a,512)){
                    WorkFeedback.notice(p,a,"CANNOT_BREAK","这根作物现在拆不动，可能被保护或挡住了。");
                    return false;
                }
            }
        }
        if(t.type!=Mode.GATHER&&tool.isDamageableItem())
            tool.hurtAndBreak(t.height,w,null,ignored->{});
        if(!sourcing){
            Fetch.record(a,drops);
            Depot.record(p,a,bag,target==null?Mode.GATHER:target.type,drops);
        }
        bag.deposit(a,drops);
        if(!sourcing&&bag.getItems().stream().noneMatch(ItemStack::isEmpty))Depot.send(p,a);
        return true;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var selected=mode(a);
        var held=a.getMainHandItem();
        var request=selected==Mode.HAND?specialty(held):selected;
        if(selected==Mode.OFF){
            if(a.tickCount%40==0&&Depot.resume(p,a))return true;
            cancel(a);
            if(a.entityTags().contains(FINISHED))WorkFeedback.idle(a,"跟随","附近的活做完啦，回来跟着你");
            else if(a.entityTags().contains(CraftOrders.DONE_TAG))WorkFeedback.idle(a,"跟随","合成完成，东西都放进背包了");
            else WorkFeedback.idle(a,"跟随","已停工");
            return false;
        }
        if(request==Mode.OFF){
            cancel(a);
            WorkFeedback.begin(a,"按手持工具");
            WorkFeedback.quietly(a,held.isEmpty()?"手里空着，没有工具":"手里的"+held.getHoverName().getString()+"不是工具");
            if(WorkFeedback.justOrdered(a))WorkFeedback.notice(p,a,"NO_TOOL",held.isEmpty()?"手里没有工具，给我斧头、镐或锄头。":"手里的"+held.getHoverName().getString()+"不是工具，给我斧头、镐或锄头。");
            return false;
        }
        String task=selected==Mode.HAND?"按手持工具 · "+request.title:selected.title;
        if(Team.joined(a))task="协作 · "+assignment(a);
        WorkFeedback.begin(a,task);
        if(bag.busy()){
            cancel(a);
            WorkFeedback.idle(a,task,"背包开着，先暂停工作");
            return false;
        }
        if(!p.mayBuild()){
            cancel(a);
            WorkFeedback.notice(p,a,"NO_PERMISSION","这里不让我改动方块，我需要建造权限。");
            return false;
        }
        if(p.isShiftKeyDown()){
            cancel(a);
            WorkFeedback.idle(a,task,"你正在潜行，先暂停工作");
            return false;
        }
        if(!Pillar.busy(a)&&a.distanceTo(p)>(Fetch.active(a)?26:10)){
            cancel(a);
            WorkFeedback.notice(p,a,"TOO_FAR","离你太远了，靠近一点我才能干活。");
            return false;
        }
        var job=jobs.computeIfAbsent(a,ignored->new ResourceWork());
        return job.run(p,a,k,bag,request);
    }
    private boolean run(ServerPlayer p,Allay a,Kind k,Packs.Bag bag,Mode request){
        var w=p.level();
        if(!restored){
            restored=true;
            boolean supply=a.entityTags().contains(LUMBER);
            if(supply&&request==Mode.GATHER)supply=false;
            if(restoreTimber(p,a,supply?Mode.WOOD:request))sourcing=supply;
        }
        if(target==null){
            if(a.tickCount<scan||Trail.approaching(a))return Fetch.active(a)&&!Trail.approaching(a);
            search(p,a,k,bag,request);
            if(target==null)return Depot.pending(a)||Team.waiting(a);
            if(request==Mode.GATHER&&target.type==Mode.GATHER&&!hasUsableTool(a,bag,Mode.GATHER,target.state)
                    &&!Pillar.busy(a)){
                var crop=target.state;
                if(Depot.supply(p,a,bag,s->usable(s,Mode.GATHER,crop),1)){reset(a,false);return true;}
                if(CraftOrders.startTool(p,a,k,bag,Mode.GATHER,crop)==null)return true;
            }
        }
        var t=target;
        var b=t.pos;
        var tool=sourcing?supplyTool(a,bag,t.type,t.state):tool(a,bag,t.type,t.state);
        if(a.tickCount-started>145||(timber==null&&t.state!=w.getBlockState(b))||tool==null
                || (!sourcing&&request!=Mode.AUTO&&request!=t.type)||(Fetch.far(a,p,b,85)&&!Expedition.permits(a,b))
                || (tool.isDamageableItem() && tool.getMaxDamage()-tool.getDamageValue()<=1)){
            if(a.tickCount-started>145)WorkFeedback.notice(p,a,"STUCK","试了一会儿还是够不到或做不完，我先换一个目标。");
            else if(timber==null&&t.state!=w.getBlockState(b))WorkFeedback.notice(p,a,"TARGET_LOST","目标方块不在了，我换一个。");
            else if(tool==null){
                var need=missingTool(a,bag,t.type,t.state);
                if(t.type==Mode.WOOD||t.type==Mode.MINE||t.type==Mode.GATHER){
                    if(promoteHandTool(a,bag,t.type,t.state)){reset(a,false);return true;}
                    if(Depot.supply(p,a,bag,s->usable(s,t.type,t.state),1)){reset(a,false);return true;}
                    if(Team.ask(p,a,bag,t.type,t.state,false)){reset(a,false);return true;}
                    String why=CraftOrders.startTool(p,a,k,bag,t.type,t.state);
                    if(why==null){reset(a,false);return true;}
                    need=new ToolNeed(need.code(),need.detail()+" 想自己做，材料还不够："+why+"。");
                }
                WorkFeedback.notice(p,a,need.code(),need.detail());
            }
            else if(!sourcing&&request!=Mode.AUTO&&request!=t.type)WorkFeedback.notice(p,a,"TASK_CHANGED","工作方式变了，我重新找目标。");
            else if(Fetch.far(a,p,b,85))WorkFeedback.notice(p,a,"TOO_FAR_TARGET","你离目标太远了，回来我才能接着干。");
            else WorkFeedback.notice(p,a,"TOOL_WORN","手里的"+tool.getHoverName().getString()+"快坏了，帮我换一把或修一修。");
            reset(a,true);return false;
        }
        if(t.type==Mode.WOOD){
            if(sourcing&&tool.isEmpty()&&progress==0&&timber!=null&&!timber.remaining.isEmpty()
                    &&!Pillar.busy(a)&&(request==Mode.WOOD||request==Mode.AUTO)&&CraftOrders.handles(bag)
                    &&CraftOrders.startTool(p,a,k,bag,Mode.WOOD,t.state)==null)return true;
            return chop(p,a,k,bag,tool);
        }
        var point=surface(w,a,a.position(),b,3.45);
        var aim=(point==null?Vec3.atCenterOf(b):point).subtract(a.position().add(0,.95,0));
        float yaw=(float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
        a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);
        a.setXRot((float)Math.clamp(-Math.toDegrees(Math.atan2(aim.y,aim.horizontalDistance())),-75,75));
        if(Trail.approaching(a)||!reaches(w,a,a.position(),b)||a.isInWater()){
            if(progress>0){w.destroyBlockProgress(a.getId(),b,-1);progress=0;}
            if(!Trail.approach(p,a,k,b)){
                if(a.isInWater())WorkFeedback.notice(p,a,"WATER","我在水里够不到目标，先让我上岸。");
                else WorkFeedback.notice(p,a,"UNREACHABLE","走不到目标旁边，可能被挡住了。");
                reset(a,true);return false;
            }
            WorkFeedback.work(a,"正在走近目标");
            return true;
        }
        if(!w.mayInteract(p,b)){
            WorkFeedback.notice(p,a,"NO_PERMISSION","这里不让我采，我没有权限或超出了边界。");
            reset(a,true);return false;
        }
        int duration=t.type==Mode.GATHER?12:Math.clamp((int)Math.ceil(
            30*t.state.getDestroySpeed(w,b)*t.height/Math.max(1,tool.getDestroySpeed(t.state))),10,98);
        if(progress%7==0)a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        w.destroyBlockProgress(a.getId(),b,Math.min(9,progress*10/duration));
        WorkFeedback.work(a,sourcing?"正在补充石材":t.type==Mode.MINE?"正在挥镐挖矿":"正在收获作物");
        if(++progress>=duration){
            boolean done=finish(p,a,bag,t,tool);
            if(done&&sourcing&&t.type==Mode.MINE)quarried.add(t.pos);
            reset(a,!done);
        }
        return true;
    }
}






