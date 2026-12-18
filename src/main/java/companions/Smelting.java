package companions;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.*;
import static companions.CompanionRoster.*;

/** One real, pre-funded vanilla furnace batch. Only a receipt is saved on the actor.
 * The input, fuel, cook time and result live solely in the furnace, even on reload. */
final class Smelting {
    private static final String PREFIX="companions.smelt/";
    private record Recipe(Item raw,Item output,String label){}
    private static final Map<String,Recipe> recipes=new java.util.HashMap<>(Map.of(
        "iron_ingot",new Recipe(Items.RAW_IRON,Items.IRON_INGOT,"铁锭"),
        "copper_ingot",new Recipe(Items.RAW_COPPER,Items.COPPER_INGOT,"铜锭"),
        "gold_ingot",new Recipe(Items.RAW_GOLD,Items.GOLD_INGOT,"金锭"),
        "baked_potato",new Recipe(Items.POTATO,Items.BAKED_POTATO,"烤马铃薯"),
        "cooked_beef",new Recipe(Items.BEEF,Items.COOKED_BEEF,"牛排"),
        "cooked_porkchop",new Recipe(Items.PORKCHOP,Items.COOKED_PORKCHOP,"熟猪排"),
        "cooked_chicken",new Recipe(Items.CHICKEN,Items.COOKED_CHICKEN,"熟鸡肉"),
        "cooked_mutton",new Recipe(Items.MUTTON,Items.COOKED_MUTTON,"熟羊肉"),
        "cooked_cod",new Recipe(Items.COD,Items.COOKED_COD,"熟鳕鱼"),
        "cooked_salmon",new Recipe(Items.SALMON,Items.COOKED_SALMON,"熟鲑鱼")));
    static {recipes.put("glass",new Recipe(Items.SAND,Items.GLASS,"玻璃"));}
    static boolean accepts(String item){return recipes.containsKey(item);}
    private static String receipt(Allay a){
        for(var tag:a.entityTags())if(tag.startsWith(PREFIX))return tag;
        return null;
    }
    static boolean pending(Allay a){return receipt(a)!=null;}
    static void stop(Allay a){
        var tag=receipt(a);
        if(tag!=null){a.removeTag(tag);Trail.stop(a);}
    }
    private static int count(Packs.Bag bag,Item item){
        return bag.getItems().stream().filter(s->s.is(item)&&s.getComponentsPatch().isEmpty()).mapToInt(ItemStack::getCount).sum();
    }
    private static void take(Packs.Bag bag,Item item,int left){
        for(var s:bag.getItems())if(s.is(item)&&s.getComponentsPatch().isEmpty()){
            int n=Math.min(left,s.getCount());s.shrink(n);left-=n;if(left==0)break;
        }
        bag.setChanged();
    }
    private static String marker(Allay a){return "companions.kiln."+a.getUUID();}
    private static boolean own(Allay a,FurnaceBlockEntity f){
        var name=f.getCustomName();
        return name!=null&&marker(a).equals(name.getStyle().getInsertion());
    }
    private static int fail(ServerPlayer p,Kind k,String msg){
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · "+msg));return 0;
    }
    private static boolean allowed(ServerPlayer p,BlockPos b){
        var w=p.level();
        return p.mayBuild()&&!p.isSpectator()&&w.hasChunkAt(b)&&w.getWorldBorder().isWithinBounds(b)&&w.mayInteract(p,b);
    }
    private static BlockPos site(ServerPlayer p,Allay a){
        var w=p.level();
        BlockPos free=null;
        var center=BlockPos.containing(a.position().add(0,.08,0));
        for(var pos:BlockPos.betweenClosed(center.offset(-3,0,-3),center.offset(3,0,3))){
            var b=pos.immutable();
            if(!allowed(p,b)||b.distToCenterSqr(p.position())>64)continue;
            if(w.getBlockEntity(b) instanceof FurnaceBlockEntity f&&own(a,f)&&ResourceWork.reaches(w,a,a.position(),b)
                    &&f.getItem(0).isEmpty()&&f.getItem(2).isEmpty()
                    &&(f.getItem(1).isEmpty()||f.getItem(1).is(Items.COAL)||f.getItem(1).is(Items.CHARCOAL)))return b;
            if(Blueprint.reserved(a,b)||free!=null||!w.isEmptyBlock(b)||!w.isEmptyBlock(b.above())
                    ||!w.getEntities(null,new AABB(b).inflate(.15,0,.15)).isEmpty()
                    ||!w.getBlockState(b.below()).isSolidRender()||w.getBlockEntity(b.below())!=null
                    ||!ResourceWork.topVisible(a,b.below()))continue;
            boolean clear=true;
            for(var side:Direction.values()){
                var near=b.relative(side);
                if(!w.hasChunkAt(near)||w.getBlockEntity(near)!=null||!w.getFluidState(near).isEmpty())clear=false;
            }
            if(clear)free=b;
        }
        return free;
    }
    static boolean hasKiln(ServerPlayer p,Allay a){
        var pos=site(p,a);return pos!=null&&!p.level().isEmptyBlock(pos);
    }
    static boolean supply(ServerPlayer p,Kind k,Allay a,Packs.Bag bag,int need){
        if(count(bag,Items.RAW_IRON)<need||bag.busy()||pending(a)||Pillar.pending(a)
                ||!a.onGround()||a.isInWater()||a.distanceTo(p)>8||!bag.canStore(a,List.of(new ItemStack(Items.IRON_INGOT,need))))return false;
        var b=site(p,a);
        if(b==null)return false;
        if(p.level().isEmptyBlock(b)&&count(bag,Items.FURNACE)==0&&count(bag,Items.COBBLESTONE)<8)return false;
        if(count(bag,Items.COAL)+count(bag,Items.CHARCOAL)==0&&
            (!(p.level().getBlockEntity(b) instanceof FurnaceBlockEntity furnace)||furnace.getItem(1).isEmpty()))return false;
        return order(p,k,a,bag,"iron_ingot",need,true)==1;
    }
    static int order(ServerPlayer p,Kind k,Allay a,Packs.Bag bag,String item,int qty){
        return order(p,k,a,bag,item,qty,false);
    }
    static int order(ServerPlayer p,Kind k,Allay a,Packs.Bag bag,String item,int qty,boolean support){
        var w=p.level();
        var r=recipes.get(item);
        if(qty<1||qty>64)return fail(p,k,"每炉可订 1 到 64 份");
        if(p.isSpectator()||!p.mayBuild()||a.distanceTo(p)>8||!a.onGround()||a.isInWater())
            return fail(p,k,"请靠近伙伴，等她在地面站稳后再下单");
        if(bag.busy()||Pillar.pending(a)||CraftOrders.pending(a)||pending(a))
            return fail(p,k,"请先关闭背包，等当前订单或垫脚任务结束");
        if(count(bag,r.raw)<qty)return fail(p,k,"还缺 "+(qty-count(bag,r.raw))+" 份原料，无法制作"+r.label);
        var b=site(p,a);
        if(b==null)return fail(p,k,"附近没有能看到且能安全放炉的空地");
        boolean place=w.isEmptyBlock(b);
        boolean make=place&&count(bag,Items.FURNACE)==0;
        if(make&&count(bag,Items.COBBLESTONE)<8)return fail(p,k,"需要一个普通熔炉，或 8 块圆石制炉");
        var existing=place?ItemStack.EMPTY:((FurnaceBlockEntity)w.getBlockEntity(b)).getItem(1);
        int n=Math.max(0,(qty+7)/8-existing.getCount());
        var fuel=!existing.isEmpty()?existing.getItem():count(bag,Items.COAL)>=n?Items.COAL:Items.CHARCOAL;
        if(count(bag,fuel)<n)return fail(p,k,"燃料不够，需要 "+n+" 个"+(existing.isEmpty()?"煤炭或同量木炭":fuel==Items.COAL?"煤炭":"木炭"));
        if(!bag.canStore(a,List.of(new ItemStack(r.output,qty))))return fail(p,k,"请先给成品腾出背包空间");
        if(make&&Blueprint.pending(a))return fail(p,k,"木屋需要一座熔炉");
        if(make)return CraftOrders.furnace(p,k,a,bag,item,qty,support);
        String tag=PREFIX+item+"/"+qty+"/"+b.asLong()+"/"+w.dimension().identifier();
        if(!a.addTag(tag))return fail(p,k,"无法保存订单，材料未动");
        if(place){
            if(!w.setBlockAndUpdate(b,Blocks.FURNACE.defaultBlockState())||!(w.getBlockEntity(b) instanceof FurnaceBlockEntity placed)){
                a.removeTag(tag);return fail(p,k,"放炉失败");
            }
            var named=new ItemStack(Items.FURNACE);
            named.set(DataComponents.CUSTOM_NAME,Component.literal(Companions.name(k)+"的熔炉").withStyle(s->s.withInsertion(marker(a))));
            placed.applyComponentsFromItemStack(named);
            if(!own(a,placed)){w.destroyBlock(b,false,a,512);a.removeTag(tag);return fail(p,k,"熔炉标记失败");}
            take(bag,Items.FURNACE,1);
        }
        var furnace=(FurnaceBlockEntity)w.getBlockEntity(b);
        if(!support)ResourceWork.standDown(a);
        Trail.stop(a);
        take(bag,r.raw,qty);
        if(n>0){
            take(bag,fuel,n);
            furnace.setItem(1,new ItemStack(fuel,existing.getCount()+n));
        }
        furnace.setItem(0,new ItemStack(r.raw,qty));furnace.setChanged();
        CompanionSave.of(w.getServer()).update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        if(!support)Voices.say(a,Voices.Cue.ORDER);
        WorkFeedback.ordered(a);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · 烧炼"+r.label+" ×"+qty+"，炉位 "+b.toShortString()+"。停工后物品留在炉内"));
        return 1;
    }
    static boolean tick(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var tag=receipt(a);
        if(tag==null)return false;
        var parts=tag.substring(PREFIX.length()).split("/",4);
        int amount;BlockPos b;Recipe r;
        try{
            r=Objects.requireNonNull(recipes.get(parts[0]));
            amount=Integer.parseInt(parts[1]);b=BlockPos.of(Long.parseLong(parts[2]));
            if(parts.length!=4||amount<1||amount>64)throw new IllegalArgumentException();
        }catch(RuntimeException invalid){stop(a);return false;}
        var w=p.level();
        WorkFeedback.begin(a,"烧炼 · "+r.label);
        if(!parts[3].equals(w.dimension().identifier().toString())||b.distToCenterSqr(p.position())>100||!w.hasChunkAt(b)){
            WorkFeedback.notice(p,a,"kiln_far","回到熔炉附近再取货 "+b.toShortString());return false;
        }
        if(!(w.getBlockEntity(b) instanceof FurnaceBlockEntity f)||!own(a,f)){
            stop(a);return fail(p,k,"原熔炉已被移走，停止取货，不再扣料")!=0;
        }
        var in=f.getItem(0);var out=f.getItem(2);
        if((!in.isEmpty()&&!in.is(r.raw))||(!out.isEmpty()&&!out.is(r.output))||in.getCount()+out.getCount()!=amount){
            stop(a);fail(p,k,"炉内物品有变，停止取货，请检查熔炉");return false;
        }
        if(!in.isEmpty()){
            WorkFeedback.work(a,"已烧好 "+out.getCount()+" / "+amount+" · "+b.toShortString());
            if(f.getItem(1).isEmpty()&&!w.getBlockState(b).getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT))
                WorkFeedback.notice(p,a,"kiln_fuel","请给熔炉补燃料");
            return true;
        }
        if(bag.busy()||p.isShiftKeyDown()||!allowed(p,b)||!bag.canStore(a,List.of(out))){
            WorkFeedback.notice(p,a,"kiln_full","成品在炉内，检查背包空位、潜行和权限");return true;
        }
        if(!ResourceWork.reaches(w,a,a.position(),b)||Trail.approaching(a)){
            if(!Trail.approach(p,a,k,b))WorkFeedback.notice(p,a,"kiln_path","无法靠近熔炉 "+b.toShortString());
            return true;
        }
        bag.deposit(a,List.of(f.removeItem(2,amount)));f.setChanged();
        stop(a);a.swing(InteractionHand.MAIN_HAND,SwingAnimation.DEFAULT,true);
        if(!Blueprint.pending(a)&&ResourceWork.idle(a))Voices.say(a,Voices.Cue.WORK_DONE);
        WorkFeedback.idle(a,"跟随","烧炼完成，已收好"+r.label+" ×"+amount);
        p.sendSystemMessage(Component.literal(Companions.name(k)+" · 已收好"+r.label+" ×"+amount));return false;
    }
}


