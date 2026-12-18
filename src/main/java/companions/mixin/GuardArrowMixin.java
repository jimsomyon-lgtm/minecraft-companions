package companions.mixin;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
public abstract class GuardArrowMixin {
    @Inject(method="tick",at=@At("HEAD"),cancellable=true)
    private void companions$flight(CallbackInfo ci){
        var arrow=(AbstractArrow)(Object)this;
        if(arrow.level().isClientSide()||!arrow.entityTags().contains("companions.shot"))return;
        var start=arrow.position();
        var end=start.add(arrow.getDeltaMovement());
        var box=new net.minecraft.world.phys.AABB(start,end).inflate(.65);
        boolean stop=arrow.tickCount>12;
        for(var e:arrow.level().getEntities(arrow,box,e->e instanceof net.minecraft.world.entity.LivingEntity
            &&e.isAlive()&&e!=arrow.getOwner()&&!arrow.entityTags().contains("companions.aim."+e.getUUID()))){
            var bounds=e.getBoundingBox().inflate(.55);
            if(bounds.contains(start)||bounds.clip(start,end).isPresent()){stop=true;break;}
        }
        if(stop){arrow.discard();ci.cancel();}
    }
    @Inject(method="onHitEntity",at=@At("HEAD"),cancellable=true)
    private void companions$checkTarget(EntityHitResult hit,CallbackInfo ci){
        var arrow=(AbstractArrow)(Object)this;
        if(arrow.entityTags().contains("companions.shot")
            &&!arrow.entityTags().contains("companions.aim."+hit.getEntity().getUUID())){
            arrow.discard();ci.cancel();
        }
    }
}
