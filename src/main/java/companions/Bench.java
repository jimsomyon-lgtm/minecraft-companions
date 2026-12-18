package companions;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

final class Bench {
    private static final String KEY="bench";
    private static WorkSites sites(Allay a){return WorkSites.of(a.level().getServer());}
    static boolean pending(Allay a){return !sites(a).load(a.getUUID(),KEY).isEmpty();}
    static void playerPlaced(ServerLevel w,BlockPos pos){
        var roster=CompanionSave.of(w.getServer());
        var journal=WorkSites.of(w.getServer());
        var location=List.of(w.dimension().identifier().toString(),Long.toString(pos.asLong()));
        for(var k:CompanionRoster.Kind.values()){
            var entry=roster.find(k);
            if(entry!=null&&journal.load(entry.entity(),KEY).equals(location))journal.clear(entry.entity(),KEY);
        }
    }
    private static BlockPos owned(Allay a){
        var row=sites(a).load(a.getUUID(),KEY);
        if(row.size()!=2||!row.getFirst().equals(a.level().dimension().identifier().toString()))return null;
        try{return BlockPos.of(Long.parseLong(row.get(1)));}catch(NumberFormatException bad){return null;}
    }
    private static boolean allowed(ServerLevel w,ServerPlayer p,BlockPos b){
        return p!=null&&p.level()==w&&p.mayBuild()&&!p.isSpectator()&&w.hasChunkAt(b)
            &&w.getWorldBorder().isWithinBounds(b)&&w.mayInteract(p,b);
    }
    static ItemStack portable(Packs.Bag bag){
        for(var s:bag.getItems())if(s.is(Items.CRAFTING_TABLE)&&s.getComponentsPatch().isEmpty())return s;
        return ItemStack.EMPTY;
    }
    static BlockPos near(ServerPlayer p,Allay a){
        var w=p.level();
        var c=a.blockPosition();
        if(a.level()!=w)return null;
        BlockPos best=null;
        double dist=18;
        for(var n:BlockPos.betweenClosed(c.offset(-3,-1,-3),c.offset(3,1,3))){
            if(!w.hasChunkAt(n)||!w.getBlockState(n).is(Blocks.CRAFTING_TABLE))continue;
            double d=n.distToCenterSqr(a.position());
            if(d<dist&&allowed(w,p,n)&&ResourceWork.reaches(w,a,a.position(),n)){best=n.immutable();dist=d;}
        }
        return best;
    }
    static boolean needsKit(ServerPlayer p,Allay a,Packs.Bag bag){
        return portable(bag).isEmpty()&&near(p,a)==null;
    }
    static BlockPos space(ServerPlayer p,Allay a){
        var w=p.level();var c=BlockPos.containing(a.position().add(0,.08,0));
        for(int radius=1;radius<=2;radius++)for(var n:BlockPos.betweenClosed(c.offset(-radius,0,-radius),c.offset(radius,0,radius))){
            var b=n.immutable();
            if(Blueprint.reserved(a,b)||!allowed(w,p,b)||PlacedResources.of(w).contains(b)||!w.isEmptyBlock(b)||!w.isEmptyBlock(b.above())
                ||!w.getBlockState(b.below()).isSolidRender()||w.getBlockEntity(b.below())!=null
                ||!w.getEntities(null,new AABB(b).inflate(.18,0,.18)).isEmpty()
                ||!ResourceWork.topVisible(a,b.below()))continue;
            boolean safe=true;
            for(var side:Direction.Plane.HORIZONTAL){
                var q=b.relative(side);
                if(!w.hasChunkAt(q)||w.getBlockEntity(q)!=null||!w.getFluidState(q).isEmpty())safe=false;
            }
            if(safe)return b;
        }
        return null;
    }
    private static void face(Allay a,BlockPos pos){
        var v=Vec3.atCenterOf(pos).subtract(a.position().add(0,.95,0));
        float yaw=(float)Math.toDegrees(Math.atan2(-v.x,v.z));
        a.setYRot(yaw);a.setYHeadRot(yaw);a.setYBodyRot(yaw);
        a.setXRot((float)-Math.toDegrees(Math.atan2(v.y,v.horizontalDistance())));
    }
    // Wait one action interval after placement, then check the live table again.
    static boolean ready(ServerPlayer p,Allay a,Packs.Bag bag){
        var w=p.level();
        var b=near(p,a);
        if(b!=null){face(a,b);return true;}
        if(pending(a)){
            WorkFeedback.notice(p,a,"TABLE_LOST","工作台被挡住或移走了，放回附近才能继续");return false;
        }
        var stack=portable(bag);
        if(stack.isEmpty()){WorkFeedback.notice(p,a,"TABLE_MISSING","需要一张工作台或 4 块木板");return false;}
        b=space(p,a);
        if(b==null||!a.onGround()||!w.setBlockAndUpdate(b,Blocks.CRAFTING_TABLE.defaultBlockState())){
            WorkFeedback.notice(p,a,"TABLE_SPACE","附近没有安全的工作台摆放位置");return false;
        }
        stack.shrink(1);bag.setChanged();
        sites(a).store(a.getUUID(),KEY,List.of(w.dimension().identifier().toString(),Long.toString(b.asLong())));
        face(a,b);a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        WorkFeedback.work(a,"已摆好工作台，准备合成");
        return false;
    }
    static void collect(ServerPlayer p,Allay a,Packs.Bag bag){
        var b=owned(a);var w=p.level();
        if(bag.busy())return;
        sites(a).clear(a.getUUID(),KEY);
        if(b==null||!allowed(w,p,b)||!w.getBlockState(b).is(Blocks.CRAFTING_TABLE)
            ||PlacedResources.of(w).contains(b)||!ResourceWork.reaches(w,a,a.position(),b)
            ||!w.isEmptyBlock(b.above())||!w.getEntities(null,new AABB(b.above())).isEmpty()
            ||!bag.canStore(a,List.of(new ItemStack(Items.CRAFTING_TABLE)))){
            p.sendSystemMessage(Component.literal(a.getName().getString()+" · 工作台位置已变或暂时无法回收，未拆除"+(b==null?"":" "+b.toShortString())));
            return;
        }
        for(var side:Direction.Plane.HORIZONTAL){
            var q=b.relative(side);
            if(!w.getBlockState(q).isAir()&&!w.getBlockState(q).isSolidRender()){
                p.sendSystemMessage(Component.literal("工作台旁有附着物，已留在 "+b.toShortString()));return;
            }
        }
        if(w.destroyBlock(b,false,a,512)){
            bag.deposit(a,List.of(new ItemStack(Items.CRAFTING_TABLE)));
            face(a,b);a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        }
    }
}

