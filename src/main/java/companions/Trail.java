package companions;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static companions.CompanionRoster.*;

final class Trail {
    private static final Map<Allay, Trail> routes = new WeakHashMap<>();
    private record Step(Vec3 point, boolean water, boolean leap) {}
    private record Node(Step step, Node prev, double cost, double score) {}
    private record Jump(Vec3 start, Vec3 end, int tick) {}
    private final Deque<Step> path = new ArrayDeque<>();
    private Vec3 ownerAt, last;
    private boolean walking, grounded;
    private BlockPos task;
    private boolean pursuing,foraging,exact;
    static boolean approaching(Allay a) {
        var route=routes.get(a);
        return route!=null && route.jump!=null;
    }
    static void release(Allay a) {
        var route=routes.get(a);
        if(route!=null && route.task!=null) {
            route.path.clear();
            route.task=null;
            route.pursuing=false;route.foraging=false;route.exact=false;
            route.retry=0;
            route.walking=true;
        }
    }
    private double ownerY;
    private int retry, stalled;
    private Jump jump;
    static void stop(Allay a) { routes.remove(a); }

    private static boolean unsafe(ServerLevel w, BlockPos b) {
        var s=w.getBlockState(b);
        return s.getFluidState().is(FluidTags.LAVA) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.FIRE)
            || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.CACTUS) || s.is(Blocks.POWDER_SNOW)
            || s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE) || s.is(Blocks.SWEET_BERRY_BUSH);
    }
    static boolean safe(ServerLevel w, BlockPos b) {
        return !unsafe(w,b) && !unsafe(w,b.above()) && !unsafe(w,b.below());
    }
    private static AABB space(Vec3 v) {
        return new AABB(v.x-.3,v.y+.001,v.z-.3,v.x+.3,v.y+1.51,v.z+.3);
    }
    private static Step surface(ServerLevel w, Vec3 from, int x, int z) {
        int high=(int)Math.floor(from.y+1.001);
        for(int y=high;y>=high-3;y--) {
            var b=new BlockPos(x,y,z);
            if (!w.hasChunkAt(b) || !w.getWorldBorder().isWithinBounds(b) || w.isOutsideBuildHeight(b)) return null;
            var state=w.getBlockState(b);
            boolean water=state.getFluidState().is(FluidTags.WATER) && state.getCollisionShape(w,b).isEmpty();
            var shape=state.getCollisionShape(w,b);
            if(!water && shape.isEmpty()) continue;
            double top=water ? .59 : shape.max(Direction.Axis.Y);
            if(top>1.01 || top+y>from.y+1.01 || top+y<from.y-1.26) continue;
            var pos=new Vec3(x+.5,y+top,z+.5);
            if(unsafe(w,b)||unsafe(w,b.above())||unsafe(w,b.above(2))) continue;
            if(water && !w.getFluidState(b.above()).isEmpty()) continue;
            if(w.noCollision(space(pos))) return new Step(pos,water,false);
        }
        return null;
    }
    private static double distance(Vec3 a,Vec3 b){ return Math.hypot(a.x-b.x,a.z-b.z); }
    private static final int[][] DIR={{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private static double estimate(Vec3 v, Vec3 goal) {
        return Math.max(0,distance(v,goal)-3.3)+Math.abs(v.y-goal.y)*.65;
    }
    private void plan(ServerLevel w, Allay a, Vec3 goal, List<Vec3> peers, Kind kind) {
        path.clear();
        ownerAt=goal;
        var start=a.position();
        // Prefer an arc on the approach side. Turning in place never rotates the formation.
        double bearing=Math.atan2(start.x-goal.x,start.z-goal.z);
        if(!peers.isEmpty()) bearing+=kind==Kind.FISH?.51:kind==Kind.DRAGON?-.51:0;
        var ideal=goal.add(3.25*Math.sin(bearing),0,3.25*Math.cos(bearing));
        var queue=new PriorityQueue<Node>(Comparator.comparingDouble(Node::score));
        var best=new HashMap<Vec3,Double>();
        queue.add(new Node(new Step(start,a.isInWater(),false),null,0,0));
        Node finish=null;
        double price=Double.MAX_VALUE;
        for(int n=0;n<240 && !queue.isEmpty();n++) {
            var node=queue.poll();
            var v=node.step.point;
            if(node.score>=price) break;
            if(node.cost>best.getOrDefault(v,0.0)) continue;
            double range=distance(v,goal);
            if(exact&&task!=null&&node.prev!=null&&!node.step.water&&range<.1&&Math.abs(task.getY()-v.y)<.1){finish=node;break;}
            if (!exact && task!=null && node.prev!=null && !node.step.water && (foraging || range>=1.05 || task.getY()>=v.y+2) && range<=2.85
                    && (pursuing ? range<=(foraging?1.05:2.2) && Math.abs(v.y-task.getY())<1.5
                    && w.clip(new net.minecraft.world.level.ClipContext(v.add(0,.45,0),goal,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,a)).getType()==net.minecraft.world.phys.HitResult.Type.MISS
                    : ResourceWork.reaches(w,a,v,task))) { finish=node; break; }
            if(task==null && node.prev!=null && range>=2.55 && range<=3.83 && Math.abs(v.y-goal.y)<1.3
                    && w.clip(new net.minecraft.world.level.ClipContext(v.add(0,.85,0),goal.add(0,1.35,0),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,a)).getType()==net.minecraft.world.phys.HitResult.Type.MISS) {
                double cost=node.cost+1.95*distance(ideal,v)+2*Math.abs(range-3.25)+2*Math.abs(v.y-goal.y)+(node.step.water?2:0);
                for(var q:peers)cost+=5*Math.max(0,1.95-distance(q,v));
                if(cost<price){price=cost;finish=node;}
            }
            var base=BlockPos.containing(v);
            for(var dir:DIR) {
                int dx=dir[0],dz=dir[1];
                boolean diagonal=dx*dz!=0;
                var step=surface(w,v,base.getX()+dx,base.getZ()+dz);
                if(step==null && !diagonal && !node.step.water) {
                    var mid=base.offset(dx,0,dz);
                    if(!w.hasChunkAt(mid)||!w.getWorldBorder().isWithinBounds(mid)||!safe(w,mid)
                            ||!w.isEmptyBlock(mid)||!w.isEmptyBlock(mid.below()))continue;
                    var far=surface(w,v,base.getX()+2*dx,base.getZ()+2*dz);
                    if(far==null||far.water||Math.abs(far.point.y-v.y)>.05)continue;
                    step=new Step(far.point,false,true);
                }
                if(step==null)continue;
                var to=step.point;
                double dy=to.y-v.y;
                if(diagonal && Math.abs(dy)>.05)continue;
                if(diagonal && (surface(w,v,base.getX()+dx,base.getZ())==null ||
                        surface(w,v,base.getX(),base.getZ()+dz)==null))continue;
                double cost=node.cost+distance(v,to)+Math.abs(dy)*.42+(step.water?.55:0)+(step.leap?.55:0);
                if(cost>=best.getOrDefault(to,Double.MAX_VALUE))continue;
                var up=v.add(0,Math.max(0,dy),0);
                var across=space(up).expandTowards(to.x-v.x,0,to.z-v.z);
                if(!w.noCollision(across) || ((step.leap||dy>.08)&&!w.noCollision(across.expandTowards(0,step.leap?.78:.17,0))))continue;
                best.put(to,cost);
                queue.add(new Node(step,node,cost,cost+estimate(to,goal)));
            }
        }
        for(var node=finish;node!=null&&node.prev!=null;node=node.prev)path.addFirst(node.step);
        retry=a.tickCount+(finish==null?16:6);
    }

    private void hop(Allay a){
        int frame=jump.tick+1;
        double t=frame/11.0, rise=jump.end.y-jump.start.y;
        double h=rise<.08 ? 2.8*t*(1-t) : t<.64 ? (rise+.16)*(1-Math.pow(1-t/.64,2))
                : rise+.08*(1+Math.cos(Math.PI*(t-.64)/.36));
        var travel=jump.end.subtract(jump.start);
        var target=jump.start.add(travel.x*t,h,travel.z*t);
        var diff=target.subtract(a.position());
        a.move(MoverType.SELF,new Vec3(0,Math.clamp(diff.y,-.27,.32),0));
        var horizontal=new Vec3(diff.x,0,diff.z);
        if(horizontal.length()>.30)horizontal=horizontal.normalize().scale(.30);
        a.move(MoverType.SELF,horizontal);
        if(frame>=11 || a.getY()<target.y-.16)jump=null;
        else jump=new Jump(jump.start,jump.end,frame);
    }
    static void settle(Allay a){
        a.setDeltaMovement(Vec3.ZERO);
        var route=routes.get(a);
        if(route!=null && route.jump!=null)return;
        if(a.isInWater() || a.level().getFluidState(a.blockPosition()).is(FluidTags.WATER)){
            var b=a.blockPosition();
            if(a.level().getFluidState(b).is(FluidTags.WATER)){
                double dy=a.level().getFluidState(b.above()).is(FluidTags.WATER)?.15:b.getY()+.59-a.getY();
                a.move(MoverType.SELF,new Vec3(0,Math.clamp(dy,-.12,.15),0));
                return;
            }
        }
        if(!a.isInLava()) a.move(MoverType.SELF,new Vec3(0,-.29,0));
    }
    static boolean retreat(ServerPlayer p,Allay a,net.minecraft.world.entity.Mob enemy){
        var v=a.position();
        var w=p.level();
        var from=BlockPos.containing(v);
        Vec3 best=null;
        double score=0;
        for(var dir:DIR){
            var step=surface(w,v,from.getX()+dir[0],from.getZ()+dir[1]);
            if(step==null||step.water||Math.abs(step.point.y-v.y)>.08)continue;
            var d=step.point.subtract(v);
            if(!w.noCollision(space(v).expandTowards(d)))continue;
            double gain=distance(step.point,enemy.position())-distance(v,enemy.position())
                +.45*(distance(v,p.position())-distance(step.point,p.position()));
            if(gain>score){score=gain;best=d;}
        }
        if(best==null)return false;
        a.move(MoverType.SELF,best.normalize().scale(.22));
        return true;
    }
    static boolean returnTo(ServerPlayer p,Allay a,Kind k,BlockPos b){
        routes.computeIfAbsent(a,ignored->new Trail()).exact=true;
        return approach(p,a,k,b);
    }
    static boolean forFood(ServerPlayer p,Allay a,Kind k,BlockPos target){
        var route=routes.computeIfAbsent(a,ignored->new Trail());
        route.foraging=true;
        return pursue(p,a,k,target);
    }
    static boolean pursue(ServerPlayer p,Allay a,Kind k,BlockPos target){
        routes.computeIfAbsent(a,ignored->new Trail()).pursuing=true;
        return approach(p,a,k,target);
    }
    static boolean approach(ServerPlayer p,Allay a,Kind k,BlockPos target) {
        var route=routes.computeIfAbsent(a,ignored->new Trail());
        if(route.jump==null && (!target.equals(route.task)||route.path.isEmpty())) {
            route.task=target;
            route.walking=true;
            route.plan(p.level(),a,Vec3.atCenterOf(target),List.of(),k);
            if(route.path.isEmpty())return false;
        }
        route.tick(p,a,k);
        return true;
    }
    static void follow(ServerPlayer p,Allay a,Kind k){
        routes.computeIfAbsent(a,ignored->new Trail()).tick(p,a,k);
    }
    private void tick(ServerPlayer p,Allay a,Kind k){
        boolean mirror = grounded && !p.onGround() && p.getY()-ownerY>.12
                && !p.getAbilities().flying && !p.isInWater() && !p.isFallFlying()
                && !a.isInWater() && !walking && a.distanceTo(p)<5;
        grounded=p.onGround();
        ownerY=p.getY();
        if(jump!=null){hop(a);return;}
        if(mirror && !a.level().noCollision(a,a.getBoundingBox().move(0,-.06,0))
                && a.level().noCollision(space(a.position()).expandTowards(0,.8,0))){
            jump=new Jump(a.position(),a.position(),0);
            hop(a);
            return;
        }
        var w=p.level();
        var goal=task==null ? p.position() : Vec3.atCenterOf(task);
        double range=distance(a.position(),goal);
        if(task==null && (range>18||Math.abs(goal.y-a.getY())>8)){
            var spot=Companions.landing(w,p,a,k);
            if(spot!=null){a.snapTo(spot);stop(a);return;}
        }
        if(range>5 || Math.abs(goal.y-a.getY())>1.5)walking=true;
        if(!walking && a.tickCount%12==0 && range>1.6 && !a.hasLineOfSight(p))walking=true;
        if(!walking)return;
        if(task==null && range<2.45 && Math.abs(goal.y-a.getY())<1.2 && a.hasLineOfSight(p)){
            path.clear();
            walking=false;
            return;
        }
        if(last!=null && distance(a.position(),last)<.01 && !path.isEmpty())stalled++;else stalled=0;
        last=a.position();
        if(stalled>9){path.clear();stalled=0;}
        if(task==null && a.tickCount>=retry && (path.isEmpty()||ownerAt.distanceToSqr(goal)>2.25)){
            var peers=new ArrayList<Vec3>();
            var roster=CompanionSave.of(w.getServer());
            for(var kind:Kind.values()){
                var e=roster.find(kind);
                if(kind==k||e==null||!p.getUUID().equals(e.owner())||!(w.getEntity(e.entity()) instanceof Allay other))continue;
                var route=routes.get(other);
                peers.add(route!=null&&!route.path.isEmpty()?route.path.getLast().point:other.position());
            }
            plan(w,a,goal,peers,k);
        }
        if(path.isEmpty())return;
        var step=path.peekFirst();
        var v=a.position();
        double remaining=distance(v,step.point);
        if(remaining<.10){
            if(Math.abs(v.y-step.point.y)>.16)return;
            path.removeFirst();
            if(path.isEmpty()){walking=false;return;}
            step=path.peekFirst();
            remaining=distance(v,step.point);
        }
        if(remaining<.001)return;
        var delta=step.point.subtract(v);
        if(!safe(w,BlockPos.containing(step.point)) || !w.noCollision(space(step.point))) {
            path.clear();
            return;
        }
        if(step.leap||delta.y>.09){
            if(!a.isInWater() && w.noCollision(a,a.getBoundingBox().move(0,-.08,0)))return;
            if(delta.y>1.02){path.clear();return;}
            jump=new Jump(v,step.point,0);
            hop(a);
            return;
        }
        double speed=Math.min(a.isInWater()?.155:p.isShiftKeyDown()?.115:p.isSprinting()?.385:.36,.115+.055*Math.max(0,range-3.25));

        a.move(MoverType.SELF,new Vec3(delta.x,0,delta.z).scale(Math.min(1,speed/remaining)));
    }
}

