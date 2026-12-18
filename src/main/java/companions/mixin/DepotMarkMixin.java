package companions.mixin;

import companions.DepotMark;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChestBlockEntity.class)
public abstract class DepotMarkMixin implements DepotMark {
    @Unique private String companions$id="";
    public String companions$mark(){return companions$id;}
    public void companions$mark(String value){companions$id=value;}
    @Inject(method="loadAdditional",at=@At("TAIL"))
    private void companions$load(ValueInput input,CallbackInfo ci){
        companions$id=input.getStringOr("companions_depot","");
    }
    @Inject(method="saveAdditional",at=@At("TAIL"))
    private void companions$save(ValueOutput output,CallbackInfo ci){
        if(!companions$id.isEmpty())output.putString("companions_depot",companions$id);
    }
}
