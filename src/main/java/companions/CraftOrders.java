package companions;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.InteractionHand;
import static companions.CompanionRoster.*;

/**
 * Explicit, small-batch crafting from a companion's own saved bag.
 * Uses a fixed vanilla recipe whitelist and a reachable workbench for 3x3 recipes,
 * no player inventory is touched, and a whole order is checked before anything is consumed.
 */
final class CraftOrders {
    static final int MAX_COUNT = 256;
    static final int INTERVAL = 6;
    static final String DONE_TAG = "companions.job.crafted";
    private static final WeakHashMap<Allay, Job> jobs = new WeakHashMap<>();

    private static final Map<String, String> TARGETS = Map.ofEntries(
        Map.entry("planks", "planks"), Map.entry("木板", "planks"),
        Map.entry("stick", "stick"), Map.entry("sticks", "stick"), Map.entry("木棍", "stick"),
        Map.entry("crafting_table", "crafting_table"), Map.entry("工作台", "crafting_table"),
        Map.entry("torch", "torch"), Map.entry("火把", "torch"),
        Map.entry("bread", "bread"), Map.entry("面包", "bread"),
        Map.entry("wooden_axe", "wooden_axe"), Map.entry("木斧", "wooden_axe"),
        Map.entry("wooden_pickaxe", "wooden_pickaxe"), Map.entry("木镐", "wooden_pickaxe"),
        Map.entry("wooden_shovel", "wooden_shovel"), Map.entry("木锹", "wooden_shovel"),
        Map.entry("wooden_hoe", "wooden_hoe"), Map.entry("木锄", "wooden_hoe"),
        Map.entry("wooden_sword", "wooden_sword"), Map.entry("木剑", "wooden_sword")
    );
    private record Wood(String key, String label, Item planks, List<Item> logs, int yield) {}
    private static final List<Wood> WOODS;
    private static final Map<Item, String> PLANK_NAMES = new IdentityHashMap<>();
    /** Vanilla tool materials handled by this whitelist, cheapest first. Storage blocks unpack only when a recipe needs the material. */
    private record Material(String style, String prefix, String materialLabel, Item primary, List<Item> sources, Item storageBlock, int storageYield) {}
    private record ToolSpec(Material material, String shape, int materialCost, int stickCost) {}
    private static final List<Material> MATERIALS;
    private static final Map<Item, String> TOOL_NAMES = new IdentityHashMap<>();
    private static final Map<Item, ToolSpec> TOOL_SPECS = new IdentityHashMap<>();
    private static final Map<String, Item> TOOL_BY_PATH = new HashMap<>(), TOOL_BY_LABEL = new HashMap<>();
    static {
        var list = new ArrayList<Wood>();
        for (var w : new String[][]{{"oak","橡木"},{"spruce","云杉"},{"birch","白桦"},{"jungle","丛林"},{"acacia","金合欢"},{"dark_oak","深色橡木"},{"mangrove","红树"},{"cherry","樱花"},{"pale_oak","苍白橡木"}}) {
            var planks = item(w[0] + "_planks");
            if (planks == null) continue;
            var logs = new ArrayList<Item>();
            add(logs, w[0] + "_log"); add(logs, w[0] + "_wood"); add(logs, "stripped_" + w[0] + "_log"); add(logs, "stripped_" + w[0] + "_wood");
            list.add(new Wood(w[0], w[1], planks, List.copyOf(logs), 4));
        }
        for (var w : new String[][]{{"crimson","绯红"},{"warped","诡异"}}) {
            var planks = item(w[0] + "_planks");
            if (planks == null) continue;
            var logs = new ArrayList<Item>();
            add(logs, w[0] + "_stem"); add(logs, w[0] + "_hyphae"); add(logs, "stripped_" + w[0] + "_stem"); add(logs, "stripped_" + w[0] + "_hyphae");
            list.add(new Wood(w[0], w[1], planks, List.copyOf(logs), 4));
        }
        var bamboo = item("bamboo_planks");
        if (bamboo != null) {
            var logs = new ArrayList<Item>(); add(logs, "bamboo_block"); add(logs, "stripped_bamboo_block");
            list.add(new Wood("bamboo", "竹", bamboo, List.copyOf(logs), 2));
        }
        WOODS = List.copyOf(list);
        for (var w : WOODS) PLANK_NAMES.put(w.planks, w.label + "木板");
        MATERIALS = List.of(
            new Material("wooden", "木", "原木/木板", null, List.of(), null, 0),
            new Material("stone", "石", "圆石", Items.COBBLESTONE, List.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.BLACKSTONE), null, 0),
            new Material("copper", "铜", "铜锭", Items.COPPER_INGOT, List.of(Items.COPPER_INGOT), item("copper_block"), 9),
            new Material("iron", "铁", "铁锭", Items.IRON_INGOT, List.of(Items.IRON_INGOT), Items.IRON_BLOCK, 9),
            new Material("golden", "金", "金锭", Items.GOLD_INGOT, List.of(Items.GOLD_INGOT), Items.GOLD_BLOCK, 9),
            new Material("diamond", "钻石", "钻石", Items.DIAMOND, List.of(Items.DIAMOND), Items.DIAMOND_BLOCK, 9)
        );
        var shapeLabels = Map.of("axe", "斧", "pickaxe", "镐", "shovel", "锹", "hoe", "锄", "sword", "剑");
        var shapeCosts = Map.of("axe", 3, "pickaxe", 3, "shovel", 1, "hoe", 2, "sword", 2);
        for (var m : MATERIALS) for (var shape : shapeLabels.entrySet()) {
            var tool = item(m.style + "_" + shape.getKey());
            if (tool == null) continue;
            var path = BuiltInRegistries.ITEM.getKey(tool).getPath();
            var label = m.prefix + shape.getValue();
            var spec = new ToolSpec(m, shape.getKey(), shapeCosts.get(shape.getKey()), shape.getKey().equals("sword") ? 1 : 2);
            TOOL_NAMES.put(tool, label); TOOL_SPECS.put(tool, spec); TOOL_BY_PATH.put(path, tool); TOOL_BY_LABEL.put(label, tool);
        }
    }
    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("minecraft", path)).orElse(null);
    }
    private static void add(List<Item> out, String path) { var i = item(path); if (i != null) out.add(i); }

    private record Operation(String recipe, Map<Item, Integer> consume, Item output, int produced, boolean finalOutput) {}
    private static final class Missing extends Exception {
        Missing(String detail) { super(detail); }
    }
    private static final class Plan {
        final List<Operation> operations;
        final int produced;
        Plan(List<Operation> operations, int produced) { this.operations = List.copyOf(operations); this.produced = produced; }
    }
    private static final class Job {
        final Item target;
        final int requested;
        final boolean support;
        int produced;
        List<Operation> operations;
        int index, nextAt, retryAt;
        Job(Item target, int requested, int produced) { this(target, requested, produced, false); }
        Job(Item target, int requested, int produced, boolean support) { this.target = target; this.requested = requested; this.produced = produced; this.support = support; }
    }

    static String displayName(Item item) {
        if (item == null) return "未知物品";
        if (PLANK_NAMES.containsKey(item)) return PLANK_NAMES.get(item);
        if (TOOL_NAMES.containsKey(item)) return TOOL_NAMES.get(item);
        var id = BuiltInRegistries.ITEM.getKey(item);
        return switch (id.getPath()) {
            case "furnace" -> "熔炉"; case "stick" -> "木棍"; case "crafting_table" -> "工作台"; case "torch" -> "火把"; case "bread" -> "面包";
            default -> new ItemStack(item).getHoverName().getString();
        };
    }
    private static String normalize(String raw) {
        var s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring("minecraft:".length());
        return s;
    }
    private static Item concretePlanks(String raw, Packs.Bag bag) {
        var path = normalize(raw);
        if (!path.equals("planks")) return null;
        Wood fallback = null;
        for (var w : WOODS) {
            if (fallback == null) fallback = w;
            for (var stack : bag.getItems()) if (!stack.isEmpty() && w.logs.contains(stack.getItem())) return w.planks;
        }
        return fallback == null ? null : fallback.planks;
    }
    static Item resolveTarget(String raw, Packs.Bag bag) {
        var path = normalize(raw);
        var alias = TARGETS.get(path);
        if (alias != null) path = alias;
        if (TOOL_BY_LABEL.containsKey(path)) return TOOL_BY_LABEL.get(path);
        if (TOOL_BY_PATH.containsKey(path)) return TOOL_BY_PATH.get(path);
        if (path.equals("planks")) return concretePlanks("planks", bag);
        for (var w : WOODS) if (BuiltInRegistries.ITEM.getKey(w.planks).getPath().equals(path)) return w.planks;
        if (path.equals("stick") || path.equals("crafting_table") || path.equals("torch") || path.equals("bread")) return item(path);
        return null;
    }

    /**
     * Demand-driven recipe expansion against a private copy of the bag's counts.
     * A shortage anywhere throws before the real bag is touched.
     */
    private static final class Planner {
        final Map<Item, Integer> inv = new IdentityHashMap<>();
        final List<Operation> ops = new ArrayList<>();
        final Item target;
        final int originalWanted;
        int produced;
        Planner(Packs.Bag bag, Item target, int wanted) {
            this.target = target; this.originalWanted = wanted;
            for (var s : bag.getItems()) if (!s.isEmpty()) inv.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        int count(Item i) { return inv.getOrDefault(i, 0); }
        void add(Item i, int n) { inv.merge(i, n, Integer::sum); }
        void remove(Item i, int n) { int have = count(i); if (have < n) throw new IllegalStateException("planner inventory desync"); if (have == n) inv.remove(i); else inv.put(i, have - n); }
        Wood woodOfPlanks(Item planks) { for (var w : WOODS) if (w.planks == planks) return w; return null; }
        void addOp(String recipe, Map<Item, Integer> used, Item out, int n, boolean fin) {
            ops.add(new Operation(recipe, Map.copyOf(used), out, n, fin));
            add(out, n);
            if (fin) produced += n;
        }
        /** Convert just enough logs (in whole vanilla batches) to cover a plank demand, then hand back which planks are consumed. */
        Map<Item, Integer> takePlanks(int needed) throws Missing {
            int available = 0; for (var w : WOODS) available += count(w.planks);
            while (available < needed) {
                Wood chosen = null;
                for (var w : WOODS) { int n = 0; for (var log : w.logs) n += count(log); if (n > 0 && (chosen == null || w.yield > chosen.yield)) chosen = w; }
                if (chosen == null) {
                    int missingPlanks = needed - available;
                    int missingLogs = Math.max(1, (missingPlanks + 3) / 4);
                    throw new Missing("原木还差 " + missingLogs + " 根（任意木头，1根至少能做4块木板）");
                }
                Item log = null; for (var l : chosen.logs) if (count(l) > 0) { log = l; break; }
                if (log == null) throw new Missing("原木还差 1 根");
                remove(log, 1);
                Map<Item, Integer> one = Map.of(log, 1);
                addOp("木板", one, chosen.planks, chosen.yield, false);
                available += chosen.yield;
            }
            Map<Item, Integer> used = new LinkedHashMap<>();
            int left = needed;
            for (var w : WOODS) {
                int take = Math.min(left, count(w.planks));
                if (take <= 0) continue;
                remove(w.planks, take); used.merge(w.planks, take, Integer::sum); left -= take;
                if (left == 0) break;
            }
            if (left != 0) throw new IllegalStateException("planks allocation");
            return used;
        }
        Map<Item, Integer> takeSticks(int needed) throws Missing {
            while (count(Items.STICK) < needed) {
                var usedPlanks = takePlanks(2);
                addOp("木棍", usedPlanks, Items.STICK, 4, false);
            }
            remove(Items.STICK, needed);
            return Map.of(Items.STICK, needed);
        }
        void finalSticks(int wanted) throws Missing {
            int batches = (wanted + 3) / 4;
            for (int i = 0; i < batches; i++) {
                var used = takePlanks(2);
                addOp("木棍", used, Items.STICK, 4, true);
            }
        }
        void finalPlanks(Item concrete, int wanted) throws Missing {
            Wood w = woodOfPlanks(concrete);
            if (w == null) throw new Missing("不支持这种木板");
            int batches = (wanted + w.yield - 1) / w.yield;
            int have = 0; for (var l : w.logs) have += count(l);
            if (have < batches) throw new Missing(w.label + "原木还差 " + (batches - have) + " 根");
            for (int i = 0; i < batches; i++) {
                Item log = null; for (var l : w.logs) if (count(l) > 0) { log = l; break; }
                if (log == null) throw new Missing(w.label + "原木还差 1 根");
                remove(log, 1);
                addOp("木板", Map.of(log, 1), concrete, w.yield, true);
            }
        }
        /** Take a tool-head material; only when short, unpack the matching storage block into its nine ingots/gems. */
        Map<Item, Integer> takeToolMaterial(Material material, int needed) throws Missing {
            if (material.style.equals("wooden")) return takePlanks(needed);
            int available = 0;
            for (var source : material.sources) available += count(source);
            while (available < needed && material.storageBlock != null && count(material.storageBlock) > 0) {
                remove(material.storageBlock, 1);
                addOp("分解" + material.materialLabel + "块", Map.of(material.storageBlock, 1), material.primary, material.storageYield, false);
                available += material.storageYield;
            }
            if (available < needed) {
                String detail = material.materialLabel + "还差 " + (needed - available) + " 个";
                if (material.storageBlock != null) detail += "（也可给对应矿物块，1块能拆" + material.storageYield + "个）";
                throw new Missing(detail);
            }
            var used = new LinkedHashMap<Item, Integer>();
            int left = needed;
            for (var source : material.sources) {
                int take = Math.min(left, count(source));
                if (take <= 0) continue;
                remove(source, take); used.merge(source, take, Integer::sum); left -= take;
                if (left == 0) break;
            }
            if (left != 0) throw new IllegalStateException("tool material allocation");
            return used;
        }
        void finalTools(Item item, int count) throws Missing {
            var spec = TOOL_SPECS.get(item);
            if (spec == null) throw new Missing("不支持这种工具");
            for (int i = 0; i < count; i++) {
                var usedMaterial = takeToolMaterial(spec.material, spec.materialCost);
                var usedSticks = takeSticks(spec.stickCost);
                var used = new LinkedHashMap<Item, Integer>(usedMaterial);
                used.merge(Items.STICK, usedSticks.get(Items.STICK), Integer::sum);
                addOp(displayName(item), used, item, 1, true);
            }
        }
        void finalTorches(int wanted) throws Missing {
            int batches = (wanted + 3) / 4;
            int fuelHave = count(item("coal")) + count(item("charcoal"));
            String coalShortage = fuelHave < batches ? "煤炭或木炭还差 " + (batches - fuelHave) + " 个" : null;
            for (int i = 0; i < batches; i++) {
                Map<Item, Integer> sticks;
                try { sticks = new LinkedHashMap<>(takeSticks(1)); }
                catch (Missing wood) {
                    if (coalShortage != null) throw new Missing(wood.getMessage() + "；" + coalShortage);
                    throw wood;
                }
                Item fuel = null;
                for (var candidate : new Item[]{item("coal"), item("charcoal")}) if (candidate != null && count(candidate) > 0) { fuel = candidate; break; }
                if (fuel == null) throw new Missing(coalShortage != null ? coalShortage : "煤炭或木炭还差 1 个");
                remove(fuel, 1); sticks.merge(fuel, 1, Integer::sum);
                addOp("火把", sticks, Items.TORCH, 4, true);
            }
        }
        void finalCraftingTables(int wanted) throws Missing {
            for (int i = 0; i < wanted; i++) {
                var used = takePlanks(4);
                addOp("工作台", used, Items.CRAFTING_TABLE, 1, true);
            }
        }
        void finalBread(int wanted) throws Missing {
            int need = wanted * 3;
            if (count(Items.WHEAT) < need) throw new Missing("小麦还差 " + (need - count(Items.WHEAT)) + " 个");
            for (int i = 0; i < wanted; i++) {
                remove(Items.WHEAT, 3);
                addOp("面包", Map.of(Items.WHEAT, 3), Items.BREAD, 1, true);
            }
        }
        Plan build() throws Missing {
            if (PLANK_NAMES.containsKey(target)) finalPlanks(target, originalWanted);
            else if (target == Items.STICK) finalSticks(originalWanted);
            else if (target == Items.CRAFTING_TABLE) finalCraftingTables(originalWanted);
            else if (target == Items.TORCH) finalTorches(originalWanted);
            else if (target == Items.BREAD) finalBread(originalWanted);
            else if(target==Items.FURNACE){
                if(count(Items.COBBLESTONE)<8*originalWanted)throw new Missing("每个熔炉需要 8 块圆石");
                for(int i=0;i<originalWanted;i++){
                    remove(Items.COBBLESTONE,8);addOp("熔炉",Map.of(Items.COBBLESTONE,8),Items.FURNACE,1,true);
                }
            }
            else if (TOOL_SPECS.containsKey(target)) finalTools(target, originalWanted);
            else throw new Missing("不在首批可合成清单里");
            return new Plan(ops, produced);
        }
    }

    private static boolean needsTable(Item item){
        return item==Items.FURNACE||item==Items.BREAD||TOOL_SPECS.containsKey(item);
    }
    private static Plan plan(ServerPlayer p,Allay a,Packs.Bag bag,Item target,int wanted) throws Missing {
        var planner=new Planner(bag,target,wanted);
        if(needsTable(target)&&Bench.near(p,a)==null){
            if(Bench.pending(a))throw new Missing("请靠近原工作台或在旁边摆一张工作台");
            if(Bench.space(p,a)==null)throw new Missing("请在附近留出一格空地放工作台");
            if(Bench.portable(bag).isEmpty()){
                try{planner.addOp("制备工作台",planner.takePlanks(4),Items.CRAFTING_TABLE,1,false);}
                catch(Missing missing){throw new Missing("需要工作台或 4 块木板，"+missing.getMessage());}
            }
        }
        return planner.build();
    }

    private static boolean removeFrom(SimpleContainer box, Item item, int count) {
        int left = count;
        for (int i = 0; i < box.getContainerSize(); i++) {
            var s = box.getItem(i);
            if (s.isEmpty() || !s.is(item)) continue;
            int take = Math.min(left, s.getCount()); s.shrink(take); left -= take;
            if (s.isEmpty()) box.setItem(i, ItemStack.EMPTY);
            if (left == 0) return true;
        }
        return left == 0;
    }
    private static boolean canApply(Packs.Bag bag, Operation op) {
        var test = new SimpleContainer(27);
        for (int i = 0; i < 27; i++) test.setItem(i, bag.getItem(i).copy());
        for (var e : op.consume.entrySet()) if (!removeFrom(test, e.getKey(), e.getValue())) return false;
        return test.addItem(new ItemStack(op.output, op.produced)).isEmpty();
    }
    private static boolean finalFits(Packs.Bag bag, Allay a, List<Operation> ops) {
        var test = new SimpleContainer(27);
        for (int i = 0; i < 27; i++) test.setItem(i, bag.getItem(i).copy());
        for (var op : ops) {
            for (var e : op.consume.entrySet()) if (!removeFrom(test, e.getKey(), e.getValue())) return false;
            if (!test.addItem(new ItemStack(op.output, op.produced)).isEmpty()) return false;
        }
        for (var slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            var worn = a.getItemBySlot(slot);
            if (!worn.isEmpty() && !test.addItem(worn.copy()).isEmpty()) return false;
        }
        return true;
    }

    private static void storeJournal(Allay a, Job job) {
        var tokens = job.support
            ? List.of("v1", BuiltInRegistries.ITEM.getKey(job.target).toString(), Integer.toString(job.requested), Integer.toString(job.produced), "work")
            : List.of("v1", BuiltInRegistries.ITEM.getKey(job.target).toString(), Integer.toString(job.requested), Integer.toString(job.produced));
        WorkSites.of(a.level().getServer()).store(a.getUUID(), "craft", tokens);
    }
    private static void clearJournal(Allay a) {
        if (a.level() != null && a.level().getServer() != null) WorkSites.of(a.level().getServer()).clear(a.getUUID(), "craft");
    }
    private static Job loadJournal(Allay a) {
        if (a.level() == null || a.level().getServer() == null) return null;
        var sites = WorkSites.of(a.level().getServer());
        var tokens = sites.load(a.getUUID(), "craft");
        if (tokens.isEmpty()) return null;
        try {
            if ((tokens.size() != 4 && tokens.size() != 5) || !"v1".equals(tokens.getFirst())) throw new IllegalArgumentException("header");
            boolean support = tokens.size() == 5 && "work".equals(tokens.get(4));
            if (tokens.size() == 5 && !support) throw new IllegalArgumentException("kind");
            var id = Identifier.parse(tokens.get(1));
            var target = BuiltInRegistries.ITEM.getOptional(id).orElseThrow();
            int requested = Integer.parseInt(tokens.get(2)), produced = Integer.parseInt(tokens.get(3));
            if (requested < 1 || requested > MAX_COUNT || produced < 0 || produced >= requested) throw new IllegalArgumentException("range");
            // Only the whitelisted concrete products can be loaded from disk.
            boolean allowed = PLANK_NAMES.containsKey(target) || target == Items.STICK || target == Items.CRAFTING_TABLE || target == Items.TORCH || target == Items.BREAD;
            allowed |= TOOL_SPECS.containsKey(target)||target==Items.FURNACE;
            if (!allowed) throw new IllegalArgumentException("target");
            var supportSpec = TOOL_SPECS.get(target);
            if (support && target!=Items.FURNACE && (supportSpec == null || !(supportSpec.shape.equals("axe") || supportSpec.shape.equals("pickaxe") || supportSpec.shape.equals("hoe")))) throw new IllegalArgumentException("support target");
            return new Job(target, requested, produced, support);
        } catch (RuntimeException bad) {
            sites.clear(a.getUUID(), "craft");
            return null;
        }
    }
    static boolean pending(Allay a) {
        if (jobs.containsKey(a)) return true;
        return a.level() != null && a.level().getServer() != null && !WorkSites.of(a.level().getServer()).load(a.getUUID(), "craft").isEmpty();
    }
    /** Stop an active order; already crafted items/intermediates stay in the bag, and no future steps are queued. */
    static void interrupt(Allay a) {
        if(a.level().getServer()!=null)WorkSites.of(a.level().getServer()).clear(a.getUUID(),"afterBench");
        jobs.remove(a);
        clearJournal(a);
        a.removeTag(DONE_TAG);
    }
    /**
     * Work mode helper: make a simple replacement from the companion's own saved bag, without cancelling
     * the player's work order. Returns null once the order is accepted, or a shortage reason if no material plan fits.
     */
    private static final String DURABLE="companions.material.durable";
    static boolean durable(Allay a){return a.entityTags().contains(DURABLE);}
    static int preference(ServerPlayer p,Kind k,boolean enabled){
        var e=CompanionSave.of(p.level().getServer()).find(k);
        if(e==null||!e.owner().equals(p.getUUID())||!(p.level().getEntity(e.entity()) instanceof Allay a))return 0;
        if(enabled)a.addTag(DURABLE);else a.removeTag(DURABLE);
        p.sendSystemMessage(Component.literal(Companions.name(k)+(enabled?" · 自动制工具优先耐用，可消耗钻石和金":" · 自动制工具保留钻石和金")));
        return 1;
    }
    static int lumber(Packs.Bag bag){
        int n=0;
        for(var w:WOODS){
            n+=bag.countItem(w.planks);
            for(var log:w.logs)n+=bag.countItem(log)*w.yield;
        }
        return n;
    }
    static boolean handles(Packs.Bag bag){return bag.countItem(Items.STICK)>=2||lumber(bag)>=2;}
    static String startTool(ServerPlayer p, Allay a, Kind k, Packs.Bag bag, ResourceWork.Mode type, net.minecraft.world.level.block.state.BlockState state) {
        if (type != ResourceWork.Mode.WOOD && type != ResourceWork.Mode.MINE && type != ResourceWork.Mode.GATHER) return "这种工作不需要额外工具";
        if (pending(a)) return null;
        record Candidate(Material material, Item tool, int durability) {}
        var candidates = new ArrayList<Candidate>();
        for (var m : MATERIALS) {
            var tool = TOOL_BY_PATH.get(m.style + "_" + switch (type) { case WOOD -> "axe"; case MINE -> "pickaxe"; default -> "hoe"; });
            if(!durable(a)&&(m.style.equals("diamond")||m.style.equals("golden")))continue;
            if (tool != null && ResourceWork.usable(new ItemStack(tool), type, state)) candidates.add(new Candidate(m, tool, new ItemStack(tool).getMaxDamage()));
        }
        // Prefer the most durable material actually craftable from this bag. Shortage reports use the cheapest capable material.
        candidates.sort(Comparator.comparingInt(Candidate::durability).reversed());
        String fallback = null; int fallbackRank = Integer.MAX_VALUE;
        for (var c : candidates) {
            if(c.material.style.equals("iron") && handles(bag) && bag.countItem(Items.IRON_BLOCK)==0){
                int need=(type==ResourceWork.Mode.GATHER?2:3)-bag.countItem(Items.IRON_INGOT);
                if(need>0 && Smelting.supply(p,k,a,bag,need))return null;
            }
            try {
                var plan = plan(p,a,bag, c.tool, 1);
                if (!finalFits(bag, a, plan.operations)) return "背包空位不够存放做好的工具";
                var job = new Job(c.tool, 1, 0, true);
                job.operations = plan.operations; job.index = 0; job.nextAt = a.tickCount + 8;
                jobs.put(a, job);
                storeJournal(a, job);
                WorkFeedback.work(a, "没有趁手的" + toolLabel(type) + "，正在用背包里的材料做" + displayName(c.tool));
                p.sendSystemMessage(Component.literal(Companions.name(k) + " · 没有趁手的" + toolLabel(type) + "，我自己用背包材料做一把" + displayName(c.tool) + "。"));
                return null;
            } catch (Missing missing) {
                int rank = MATERIALS.indexOf(c.material);
                if (rank < fallbackRank) { fallbackRank = rank; fallback = missing.getMessage(); }
            }
        }
        return fallback != null ? fallback : "背包里没有能胜任这种目标的工具材料";
    }
    private static String toolLabel(ResourceWork.Mode type) {
        return type == ResourceWork.Mode.WOOD ? "斧头" : type == ResourceWork.Mode.MINE ? "镐" : "锄头";
    }
    private static void equipFreshTool(Allay a, Packs.Bag bag, Item tool) {
        for (int i = 0; i < bag.getContainerSize(); i++) {
            var s = bag.getItem(i);
            if (s.isEmpty() || !s.is(tool)) continue;
            var fresh = s.copy();
            var old = a.getMainHandItem();
            bag.setItem(i, old);
            a.setItemSlot(EquipmentSlot.MAINHAND, fresh);
            bag.setChanged();
            return;
        }
    }
    static int furnace(ServerPlayer p,Kind k,Allay a,Packs.Bag bag,String item,int qty,boolean support){
        Plan plan;
        try{plan=plan(p,a,bag,Items.FURNACE,1);}
        catch(Missing ex){
            if(!support)p.sendSystemMessage(Component.literal(Companions.name(k)+" · "+ex.getMessage()));
            return 0;
        }
        if(!finalFits(bag,a,plan.operations)){
            if(!support)p.sendSystemMessage(Component.literal("制炉需要更多背包空间"));
            return 0;
        }
        if(!support)ResourceWork.standDown(a);
        var job=new Job(Items.FURNACE,1,0,true);
        job.operations=plan.operations;job.nextAt=a.tickCount+6;
        jobs.put(a,job);storeJournal(a,job);
        WorkSites.of(p.level().getServer()).store(a.getUUID(),"afterBench",List.of(item,Integer.toString(qty),Boolean.toString(support)));
        CompanionSave.of(p.level().getServer()).update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        WorkFeedback.begin(a,"先制熔炉，再烧炼");
        return 1;
    }
    static boolean afterBench(ServerPlayer p,Allay a,Kind k,Packs.Bag bag){
        var sites=WorkSites.of(p.level().getServer());
        var row=sites.load(a.getUUID(),"afterBench");
        if(row.isEmpty()||pending(a))return false;
        if(bag.busy()||p.isShiftKeyDown()||!a.onGround())return true;
        sites.clear(a.getUUID(),"afterBench");
        if(row.size()==3&&Smelting.accepts(row.getFirst())&&bag.countItem(Items.FURNACE)>0){
            try{Smelting.order(p,k,a,bag,row.getFirst(),Integer.parseInt(row.get(1)),Boolean.parseBoolean(row.get(2)));}
            catch(NumberFormatException ignored){}
        }
        return true;
    }
    static int order(ServerPlayer p, Kind k, String rawItem, int count) {
        var save = CompanionSave.of(p.level().getServer());
        var e = save.find(k);
        if (e == null || !p.getUUID().equals(e.owner()) || !(p.level().getEntity(e.entity()) instanceof Allay a) || !a.isAlive()) {
            p.sendSystemMessage(Component.literal("伙伴不可用，请靠近并确认是自己的伙伴")); return 0;
        }
        if (count < 1 || count > MAX_COUNT) { p.sendSystemMessage(Component.literal(Companions.name(k) + " · 一次最多合成 " + MAX_COUNT + " 个，数量至少为1")); return 0; }
        var bag = Packs.of(p.level().getServer()).bag(e.owner(), k);
        if(Smelting.accepts(rawItem))return Smelting.order(p,k,a,bag,rawItem,count);
        if(Smelting.pending(a)){p.sendSystemMessage(Component.literal("请先等烧炼完成或停工"));return 0;}
        var target = resolveTarget(rawItem, bag);
        if (target == null) {
            p.sendSystemMessage(Component.literal(Companions.name(k) + " · 这批还没学会这个配方，目前会：木板、木棍、工作台、火把、面包，以及木/石/铜/铁/金/钻石工具（直接用自己的背包材料；可另下铜铁金烧炼单，不做下界合金）")); return 0;
        }
        if (Pillar.pending(a)) { p.sendSystemMessage(Component.literal(Companions.name(k) + " · 正在收尾垫脚柱/土坑，落地后才能合成")); return 0; }
        if (bag.busy()) { p.sendSystemMessage(Component.literal(Companions.name(k) + " · 背包开着，先关上再下合成单")); return 0; }
        interrupt(a);
        ResourceWork.standDown(a);
        Plan plan;
        try { plan = plan(p,a,bag, target, count); }
        catch (Missing missing) {
            WorkFeedback.begin(a, "合成 · " + displayName(target) + " ×" + count);
            String detail = "材料不够，没开工；还缺：" + missing.getMessage();
            p.sendSystemMessage(Component.literal(Companions.name(k) + " · " + detail));
            return 0;
        }
        if (!finalFits(bag, a, plan.operations)) {
            p.sendSystemMessage(Component.literal(Companions.name(k) + " · 背包空位不够放下成品，先腾出位置，材料一点没动")); return 0;
        }
        CompanionSave.of(p.level().getServer()).update(k,Companions.snapshot(a,p.getUUID(),Mode.FOLLOW));
        var job = new Job(target, count, 0);
        job.operations = plan.operations; job.index = 0; job.nextAt = a.tickCount + 12;
        jobs.put(a, job);
        storeJournal(a, job);
        Voices.say(a,Voices.Cue.ORDER);
        WorkFeedback.begin(a, "合成 · " + displayName(target) + " ×" + count);
        WorkFeedback.work(a, "正在准备合成 " + displayName(target));
        p.sendSystemMessage(Component.literal(Companions.name(k) + " · 开始合成：" + displayName(target) + "×" + count + "（只用自己的背包）"));
        return 1;
    }
    private static void complete(ServerPlayer p, Allay a, Kind k, Job job, Packs.Bag bag) {
        jobs.remove(a);
        clearJournal(a);
        if(job.target==Items.FURNACE){bag.sort();return;}
        if (job.support) {
            bag.sort();
            if (ResourceWork.mode(a) == ResourceWork.Mode.HAND) equipFreshTool(a, bag, job.target);
            p.sendSystemMessage(Component.literal(Companions.name(k) + " · " + displayName(job.target) + "做好了，继续干活。"));
            WorkFeedback.work(a, displayName(job.target) + "做好了，继续干活");
            return;
        }
        a.removeTag(DONE_TAG); a.addTag(DONE_TAG);
        bag.sort();
        Voices.say(a,Voices.Cue.WORK_DONE);
        WorkFeedback.idle(a, "跟随", "合成完成，东西都放进背包了");
        String made = displayName(job.target) + "×" + job.produced + (job.produced > job.requested ? "（按整组配方做够）" : "");
        p.sendSystemMessage(Component.literal(Companions.name(k) + " · 合成完成：" + made));
    }

    /** Returns true while an order owns the companion's current action. */
    static boolean tick(ServerPlayer p, Allay a, Kind k, Packs.Bag bag) {
        Job job = jobs.get(a);
        if (job == null) { job = loadJournal(a); if (job == null) return false; jobs.put(a, job); }
        if (a.tickCount < job.nextAt || a.tickCount < job.retryAt) return true;
        if (bag.busy()) { WorkFeedback.work(a, "背包开着，先暂停合成"); return true; }
        if (job.operations == null || job.index >= job.operations.size()) {
            int remaining = job.requested - job.produced;
            if (remaining <= 0) { complete(p, a, k, job, bag); return false; }
            try {
                var plan = plan(p,a,bag, job.target, remaining);
                if (plan.operations.isEmpty() || !finalFits(bag, a, plan.operations)) {
                    job.operations = null; job.retryAt = a.tickCount + 20;
                    WorkFeedback.notice(p, a, "CRAFT_SPACE", "做下一件的时候背包空位不够了，先腾出位置，我不会把成品丢地上。");
                    return true;
                }
                job.operations = plan.operations; job.index = 0;
            } catch (Missing missing) {
                job.operations = null; job.retryAt = a.tickCount + 20;
                WorkFeedback.notice(p, a, "CRAFT_MISSING", "合成材料不够了，还缺：" + missing.getMessage() + "。补给我就继续。");
                return true;
            }
        }
        var op = job.operations.get(job.index);
        if (!canApply(bag, op)) {
            // The bag was changed while we waited. Re-plan from what is actually there; never consume a partial recipe.
            job.operations = null; job.retryAt = a.tickCount + 5; return true;
        }
        if(needsTable(op.output)&&!Bench.ready(p,a,bag)){
            job.retryAt=a.tickCount+10;
            if(!Bench.pending(a)&&Bench.portable(bag).isEmpty())job.operations=null;
            return true;
        }
        var backup = new ArrayList<ItemStack>(); for (var s : bag.getItems()) backup.add(s.copy());
        boolean applied = false;
        try {
            for (var e : op.consume.entrySet()) if (!removeFrom(bag, e.getKey(), e.getValue())) throw new IllegalStateException("ingredients disappeared");
            var left = bag.addItem(new ItemStack(op.output, op.produced));
            if (!left.isEmpty()) throw new IllegalStateException("bag space disappeared");
            applied = true;
        } finally {
            if (!applied) for (int i = 0; i < backup.size(); i++) bag.setItem(i, backup.get(i));
            bag.setChanged();
        }
        a.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        job.index++;
        job.nextAt = a.tickCount + INTERVAL;
        if (op.finalOutput) { job.produced += op.produced; storeJournal(a, job); }
        if (job.produced >= job.requested) {
            complete(p, a, k, job, bag);
        } else {
            WorkFeedback.work(a, "正在合成：" + displayName(job.target) + " · 已做好 " + job.produced);
        }
        return true;
    }
}



