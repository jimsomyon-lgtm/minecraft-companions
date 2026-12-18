package companions;

import com.mojang.serialization.Codec;
import companions.mixin.PickupAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.*;
import static companions.CompanionRoster.*;

final class Packs extends SavedData {
    private static final int SIZE = 27;
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Codec<Packs> CODEC = Codec.unboundedMap(Codec.STRING, ItemStack.CODEC.listOf())
        .xmap(Packs::new, Packs::snapshot);
    private static final SavedDataType<Packs> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("companions","packs"), Packs::new, CODEC, null);
    private final Map<String, Bag> bags = new HashMap<>();

    private Packs() {}
    private Packs(Map<String,List<ItemStack>> saved) {
        saved.forEach((key, stacks) -> {
            var bag = new Bag();
            for (int i=0; i<stacks.size(); i++) bag.getItems().set(i, stacks.get(i));
            bags.put(key, bag);
        });
    }
    private Map<String,List<ItemStack>> snapshot() {
        var out = new HashMap<String,List<ItemStack>>();
        bags.forEach((key, bag) -> out.put(key, bag.getItems().stream()
            .filter(s -> !s.isEmpty()).map(ItemStack::copy).toList()));
        return out;
    }
    static Packs of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }
    Bag bag(UUID owner, Kind k) {
        return bags.computeIfAbsent(owner+"/"+k.name(), key -> new Bag());
    }

    private static int group(ItemStack s) {
        if (s.has(DataComponents.EQUIPPABLE)) return 0;
        if (s.has(DataComponents.TOOL) || s.has(DataComponents.WEAPON)) return 1;
        if (s.has(DataComponents.FOOD)) return 2;
        if (s.getItem() instanceof BlockItem) return 3;
        return 4;
    }
    private static final Comparator<ItemStack> ORDER = Comparator.comparingInt(Packs::group)
        .thenComparing(s -> BuiltInRegistries.ITEM.getKey(s.getItem()).toString())
        .thenComparingInt(ItemStack::getDamageValue)
        .thenComparing(Comparator.comparingInt(ItemStack::getCount).reversed());

    private static double defense(ItemStack s, EquipmentSlot slot) {
        if (s.isEmpty()) return 0;
        double[] rating = {0};
        s.forEachModifier(slot, (attribute, modifier) -> {
            if (attribute.equals(Attributes.ARMOR)) rating[0] += modifier.amount();
            if (attribute.equals(Attributes.ARMOR_TOUGHNESS)) rating[0] += .1 * modifier.amount();
        });
        return rating[0];
    }

    final class Bag extends SimpleContainer {
        private Allay opened;
        private UUID viewer;
        Bag() { super(SIZE); }
        @Override public void setChanged() { super.setChanged(); Packs.this.setDirty(); }
        @Override public boolean stillValid(Player p) {
            return opened!=null && opened.isAlive() && opened.level()==p.level()
                && p.getUUID().equals(viewer) && opened.distanceTo(p)<=8;
        }
        @Override public void stopOpen(ContainerUser user) {
            super.stopOpen(user);
            var actor = opened;
            opened=null;
            viewer=null;
            sort();
            if (actor!=null && actor.isAlive()){equip(actor);Depot.reconcile(actor,this);}
        }
        void sort() {
            var merged = new ArrayList<ItemStack>();
            for (var original : getItems()) {
                if (original.isEmpty()) continue;
                var rest=original.copy();
                for (var stack : merged) {
                    if (!ItemStack.isSameItemSameComponents(stack,rest)) continue;
                    int amount=Math.min(rest.getCount(),stack.getMaxStackSize()-stack.getCount());
                    if (amount<=0) continue;
                    stack.grow(amount);
                    rest.shrink(amount);
                    if (rest.isEmpty()) break;
                }
                if (!rest.isEmpty()) merged.add(rest);
            }
            merged.sort(ORDER);
            for (int i=0;i<SIZE;i++) getItems().set(i,i<merged.size()?merged.get(i):ItemStack.EMPTY);
            setChanged();
        }
        // Worn pieces are real equipment, not copies. Reserve a slot for each.
        boolean unpack(Allay a) {
            if(!Guard.unpack(a,this))return false;
            for (var slot: ARMOR) {
                var worn=a.getItemBySlot(slot);
                if (worn.isEmpty()) continue;
                int free=getItems().indexOf(ItemStack.EMPTY);
                if (free<0) return false;
                a.setItemSlot(slot,ItemStack.EMPTY);
                setItem(free,worn);
            }
            return true;
        }
        void equip(Allay a) {
            if (opened!=null) return;
            for (int i=0;i<SIZE;i++) {
                var s=getItem(i);
                var eq=s.get(DataComponents.EQUIPPABLE);
                if (eq==null || s.getCount()!=1 || !Arrays.asList(ARMOR).contains(eq.slot())) continue;
                var worn=a.getItemBySlot(eq.slot());
                if (defense(s,eq.slot())<=defense(worn,eq.slot())) continue;
                a.setItemSlot(eq.slot(),s);
                setItem(i,worn);
            }
            sort();
        }
        boolean store(Allay a) {
            if (opened!=null || !unpack(a)) return false;
            sort();
            return true;
        }
        int open(ServerPlayer p, Allay a, Kind kind) {
            if (!store(a)) return 0;
            viewer=p.getUUID();
            opened=a;
            var result=p.openMenu(new SimpleMenuProvider((id,inv,user)->ChestMenu.threeRows(id,inv,this),
                    Component.literal(Companions.name(kind)+"的背包 · 关闭自动整理").withStyle(style -> style.withInsertion("companions.bag"))));
            if (result.isEmpty()) { opened=null; viewer=null; equip(a); return 0; }
            Voices.say(a,Voices.Cue.BAG);
            return 1;
        }
        private boolean hasRoom(Allay a, ItemStack source) {
            int free=-Guard.reserved(a);
            for (var stack:getItems()) {
                if (stack.isEmpty()) free++;
                else if (stack.getCount()<stack.getMaxStackSize() && ItemStack.isSameItemSameComponents(stack,source)) return true;
            }
            for (var slot:ARMOR) if (!a.getItemBySlot(slot).isEmpty()) free--;
            return free>0;
        }
        boolean busy() { return opened!=null; }
        boolean canStore(Allay a,List<ItemStack> drops) {
            if (busy()) return false;
            var test=new SimpleContainer(SIZE-Guard.reserved(a));
            for (var s:getItems()) if (!s.isEmpty() && !test.addItem(s.copy()).isEmpty()) return false;
            for (var slot:ARMOR) {
                var worn=a.getItemBySlot(slot);
                if (!worn.isEmpty() && !test.addItem(worn.copy()).isEmpty()) return false;
            }
            for (var s:drops) if (!s.isEmpty() && !test.addItem(s.copy()).isEmpty()) return false;
            return true;
        }
        void deposit(Allay a,List<ItemStack> drops) {
            for(var stack:drops) {
                if (stack.isEmpty()) continue;
                var left=addItem(stack);
                if (!left.isEmpty()) net.minecraft.world.level.block.Block.popResource(a.level(),a.blockPosition(),left);
            }
            equip(a);
        }
        void collect(Allay a,ServerPlayer p) {
            if (opened!=null || (a.tickCount+a.getId())%8!=0) return;
            var level=p.level();
            int taken=0;
            boolean full=false;
            for (var drop:level.getEntitiesOfClass(ItemEntity.class,a.getBoundingBox().inflate(1.65,.8,1.65))) {
                if (!drop.isAlive() || drop.hasPickUpDelay() || drop.getAge()<15 || !a.hasLineOfSight(drop)) continue;
                UUID target=((PickupAccess)(Object)drop).companions$target();
                if (target!=null && !target.equals(p.getUUID())) continue;
                if (drop.getOwner() instanceof Player other && !other.getUUID().equals(p.getUUID())) continue;
                var source=drop.getItem();
                if (!hasRoom(a,source)) { full=true; continue; }
                if (!unpack(a)) { full=true; break; }
                var remainder=addItem(source.copy());
                int count=source.getCount()-remainder.getCount();
                equip(a);
                if (count<=0) { full=true; break; }
                a.take(drop,count);
                if (remainder.isEmpty()) drop.discard(); else drop.setItem(remainder);
                if (++taken>=6) break;
            }
            if (full && !WorkFeedback.hasActiveNotice(a)) WorkFeedback.notice(p,a,"BAG_FULL","背包满了，脚边的东西捡不起来了。");
        }
    }

    static int open(ServerPlayer p, Kind requested) {
        var server=p.level().getServer();
        var save=CompanionSave.of(server);
        double best=Double.MAX_VALUE;
        Kind choice=null;
        Allay actor=null;
        for (var k:Kind.values()) {
            if (requested!=null && requested!=k) continue;
            var e=save.find(k);
            if (e==null || !p.getUUID().equals(e.owner()) || !(p.level().getEntity(e.entity()) instanceof Allay a)
                    || !a.isAlive() || a.distanceTo(p)>6 || !p.hasLineOfSight(a)) continue;
            var delta=a.position().add(0,.78,0).subtract(p.getEyePosition());
            double aim=p.getViewVector(1).dot(delta.normalize());
            double score=delta.length()*(1-aim);
            if (requested==null && aim<.75) continue;
            if (score<best) { best=score; choice=k; actor=a; }
        }
        if (actor==null || p.isSpectator()) {
            p.sendSystemMessage(Component.literal("请靠近并看向自己的伙伴，再打开背包"));
            return 0;
        }
        return of(server).bag(p.getUUID(),choice).open(p,actor,choice);
    }
}
