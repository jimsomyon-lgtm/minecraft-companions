package companions.mixin;

import companions.Assist;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class AttackFocusMixin {
    // Sweep damage uses the same damage type as the primary melee hit.
    @Inject(method="attack",at=@At("HEAD"))
    private void companions$beginAttack(Entity target,CallbackInfo ci){
        if((Object)this instanceof ServerPlayer p)Assist.primary(p,target);
    }
    @Inject(method="attack",at=@At("RETURN"))
    private void companions$endAttack(Entity target,CallbackInfo ci){
        if((Object)this instanceof ServerPlayer p)Assist.primary(p,null);
    }
}
