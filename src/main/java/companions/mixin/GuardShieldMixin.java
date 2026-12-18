package companions.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlocksAttacks.class)
public abstract class GuardShieldMixin {
    // Vanilla only charges players. Use the shield's own wear curve on confirmed blocks.
    @Inject(method="hurtBlockingItem",at=@At("HEAD"))
    private void companions$shieldWear(Level level, ItemStack stack, LivingEntity actor,
                                       InteractionHand hand, float amount, CallbackInfo ci){
        if(level instanceof ServerLevel w && actor instanceof Allay a && a.entityTags().contains("companions.guard")){
            int wear=((BlocksAttacks)(Object)this).itemDamage().apply(amount);
            if(wear>0)stack.hurtAndBreak(wear,w,null,ignored->a.stopUsingItem());
        }
    }
}
