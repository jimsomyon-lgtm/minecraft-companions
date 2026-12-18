package companions;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import static companions.CompanionRoster.*;

public final class Companions implements ModInitializer {
    static String name(Kind k) { return k==Kind.FISH ? "小鱼" : k==Kind.MIMI ? "小咪" : "小龙"; }
    static String tag(Kind k) { return "companions."+k.name(); }
    static Entry snapshot(Allay a, java.util.UUID owner, Mode mode) {
        return new Entry(a.getUUID(), owner, mode, a.level().dimension().identifier().toString(),
            a.getX(),a.getY(),a.getZ());
    }
    static String status(CompanionSave save, Kind k) {
        Entry e=save.find(k);
        return name(k)+" · "+(e==null ? "未召唤" :
            (e.mode()==Mode.STAY?"等待":"跟随")+" "+e.dimension()+" "+BlockPos.containing(e.x(),e.y(),e.z()).toShortString());
    }
    static Vec3 landing(ServerLevel world, ServerPlayer p, Allay a, Kind k) {
        int side = k == Kind.FISH ? 1 : -1;
        for (int dx : new int[]{3, 2, -3, -2, 1, -1}) {
            for (int dz : new int[]{0, 1, -1, 2, -2}) {
                for (int dy : new int[]{0, 1, -1, 2, -2}) {
                    var b = p.blockPosition().offset(k == Kind.MIMI ? dz : side * dx, dy, k == Kind.MIMI ? dx : dz);
                    if (!world.getWorldBorder().isWithinBounds(b) || world.isOutsideBuildHeight(b)
                            || !world.hasChunkAt(b) || !Trail.safe(world,b) || !world.isEmptyBlock(b)
                            || !world.isEmptyBlock(b.above()) || !world.getFluidState(b.below()).isEmpty()) continue;
                    var v = Vec3.atBottomCenterOf(b);
                    var box = a.getBoundingBox().move(v.subtract(a.position()));
                    if (world.noCollision(a, box) && world.getEntities(a, box).isEmpty()
                            && !world.noCollision(a, box.move(0, -.55, 0))) return v;
                }
            }
        }
        return null;
    }
    private static String exchange(net.minecraft.world.entity.player.Player player, Allay a, Kind k) {
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var held = a.getMainHandItem();
        if (!held.isEmpty()) {
            if (player.getMainHandItem().isEmpty()) player.setItemInHand(hand, held.copy());
            else {
                var inventory = player.getInventory();
                int slot = inventory.getFreeSlot();
                if (slot < 0) return "请先腾出一个背包空位，或空手潜行右键取回";
                inventory.setItem(slot, held.copy());
            }
            a.setItemInHand(hand, net.minecraft.world.item.ItemStack.EMPTY);
            return name(k)+"已归还 "+held.getHoverName().getString();
        }
        var offered = player.getMainHandItem();
        if (offered.isEmpty()) return "主手拿着物品，潜行右键交给"+name(k);
        var item = offered.split(1);
        a.setItemInHand(hand,item);
        player.getInventory().setChanged();
        return name(k)+"接过了 "+item.getHoverName().getString();
    }

    static String change(ServerPlayer p, Kind k, boolean summon) {
        var world=p.level();
        var save=CompanionSave.of(world.getServer());
        Entry e=save.find(k);
        if(p.isSpectator()) return "旁观模式不可操作";
        if(e!=null && !p.getUUID().equals(e.owner())) return "只有伙伴的主人可以操作";
        if(e!=null && world.getEntityInAnyDimension(e.entity()) instanceof Allay climbing && Pillar.pending(climbing)){
            ResourceWork.cancel(climbing);
            return "正在下垫脚柱，落地后请再试";
        }
        if(e!=null && world.getEntityInAnyDimension(e.entity()) instanceof Allay builder && Bench.pending(builder)){
            if(builder.level()!=world)return "请先回到伙伴所在维度收好工作台";
            var bag=Packs.of(world.getServer()).bag(e.owner(),k);
            if(bag.busy())return "请先关上背包，方便收好工作台";
            ResourceWork.followOnly(builder);
            Bench.collect(p,builder,bag);
        }
        if(!summon) {
            if(e==null) return name(k)+"尚未召唤";
            var live=world.getEntityInAnyDimension(e.entity());
            if (!(live instanceof Allay companion)) return "伙伴尚未加载，请靠近后再收回，以免遗失物品";
            Blueprint.stop(companion);Team.leave(companion);
            Depot.stop(companion);
            Guard.stop(companion);
            if (!companion.getMainHandItem().isEmpty()) {
                String message = exchange(p, companion, k);
                if (!companion.getMainHandItem().isEmpty()) return message;
            }
            if (!Packs.of(world.getServer()).bag(e.owner(),k).store(companion)) return "请先关闭伙伴背包或腾出空位";
            Construction.stop(companion);
            ResourceWork.cancel(companion);
            ResourceWork.forget(companion);
            save.remove(k,e.entity());
            if(live instanceof Allay a && a.entityTags().contains(tag(k))) a.discard();
            return name(k)+"已收回";
        }
        Allay a;
        if(e!=null) {
            var live=world.getEntity(e.entity());
            if(!(live instanceof Allay existing) || !existing.entityTags().contains(tag(k)))
                return name(k)+"在其他维度或未加载，先收回再召唤。"+status(save,k);
            a=existing;
        } else {
            a=new Allay(EntityTypes.ALLAY,world);
            a.setNoAi(true);
            a.setNoGravity(true);
            a.setPersistenceRequired();
            a.setPermanentlyInvulnerable(true);
            a.addTag(tag(k));
            a.setCustomName(Component.literal(name(k)).withStyle(k==Kind.FISH ?
                net.minecraft.ChatFormatting.AQUA : k==Kind.MIMI ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.LIGHT_PURPLE)
                .withStyle(style -> style.withInsertion(tag(k))));
            a.setCustomNameVisible(true);
        }
        Vec3 v=landing(world,p,a,k);
        if(v==null) return "附近没有安全落点";
        Blueprint.stop(a);Construction.stop(a);
        ResourceWork.cancel(a);
        Trail.stop(a);
        a.snapTo(v);
        a.setDeltaMovement(Vec3.ZERO);
        var record=snapshot(a,p.getUUID(),Mode.FOLLOW);
        if(e==null) {
            if(!save.register(k,record)) return "已有伙伴";
            if(!world.addFreshEntity(a)) {
                save.remove(k,a.getUUID());
                return "召唤失败";
            }
        } else save.update(k,record);
        Packs.of(world.getServer()).bag(p.getUUID(),k).equip(a);
        return name(k)+"已来到身边";
    }
    // Entity tags are server-only. Recognize the synced name marker on the client
    // so a handled interaction never falls through to the other hand.
    private static final java.util.Map<Allay, Integer> lastUse = new java.util.WeakHashMap<>();

    private static void lookAtOwner(Allay a, Kind kind, ServerPlayer owner, Mode mode) {
        float target = 0;
        if (owner != null && owner.level() == a.level() && !owner.isSpectator()) {
            var delta = owner.position().subtract(a.position());
            double range = delta.horizontalDistance();
            if (mode == Mode.FOLLOW || delta.lengthSqr() <= 36) {
                if (range > .1) {
                    float angle = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
                    a.setYRot(angle);
                    a.setYHeadRot(angle);
                    a.setYBodyRot(angle);
                }
                // Aim from the model's eyes, not the much lower allay hitbox.
                double eye = kind == Kind.FISH ? 1.5 * (12.46 - .04212) / (22.816249 - .04212)
                                               : 1.5 * 12.51 / 22.816249;
                // The eyes rotate around the neck. Solve for the gaze ray through the owner's eyes.
                double pivot = kind == Kind.FISH ? 1.5 * (10.827129 - .04212) / (22.816249 - .04212)
                                                 : 1.5 * 10.4 / 22.816249;
                double rise = owner.getEyeY() - a.getY() - pivot;
                if (a.getPose() == net.minecraft.world.entity.Pose.SITTING) rise += .235;
                else if (a.isShiftKeyDown()) rise += .15;
                double reach = Math.max(.35, range);
                double pitch = Math.atan2(rise, reach) - Math.asin((eye - pivot) / Math.hypot(reach, rise));
                target = Math.clamp((float)-Math.toDegrees(pitch), -52f, 16f);
            }
        }
        float diff = target - a.getXRot();
        a.setXRot(Math.abs(diff) < .1f ? target : a.getXRot() + Math.clamp(.38f * diff, -5f, 5f));
    }
    @Override public void onInitialize() {
        Voices.register();
        Guard.register();
        Assist.register();
        Reaction.register();
        WorkFeedback.register();
        CommandRegistrationCallback.EVENT.register((dispatcher,registry,environment)->{
            var root=Commands.literal("companions").then(Commands.literal("status").executes(c->{
                var save=CompanionSave.of(c.getSource().getServer());
                c.getSource().sendSuccess(()->Component.literal(status(save,Kind.FISH)+" | "+status(save,Kind.DRAGON)+" | "+status(save,Kind.MIMI)),false);
                return 1;
            }));
            for(boolean summon:new boolean[]{true,false}) {
                var branch=Commands.literal(summon?"summon":"dismiss");
                for(Kind k:Kind.values()) branch.then(Commands.literal(k.name().toLowerCase(java.util.Locale.ROOT)).executes(c->{
                    String msg=change(c.getSource().getPlayerOrException(),k,summon);
                    c.getSource().sendSuccess(()->Component.literal(msg),false);
                    return 1;
                }));
                root.then(branch);
            }
            var bags=Commands.literal("bag").executes(ctx->Packs.open(ctx.getSource().getPlayerOrException(),null));
            for (Kind k:Kind.values()) bags.then(Commands.literal(k.name().toLowerCase(java.util.Locale.ROOT))
                    .executes(ctx->Packs.open(ctx.getSource().getPlayerOrException(),k)));
            root.then(bags);
            var work=Commands.literal("work").executes(ctx->ResourceWork.command(ctx.getSource().getPlayerOrException(),null,null));
            for (var mode:ResourceWork.Mode.values()) {
                var option=Commands.literal(mode.name().toLowerCase(java.util.Locale.ROOT))
                    .executes(ctx->ResourceWork.command(ctx.getSource().getPlayerOrException(),mode,null));
                for(Kind kind:Kind.values())option.then(Commands.literal(kind.name().toLowerCase(java.util.Locale.ROOT))
                    .executes(ctx->ResourceWork.command(ctx.getSource().getPlayerOrException(),mode,kind)));
                work.then(option);
            }
            root.then(work);
            var orders=Commands.literal("order");
            for(Kind chosen:Kind.values()){
            var target=Commands.literal(chosen.name());
            for(String action:java.util.List.of("follow","stay","auto","hand","wood","mine","gather","off","guard","trees","ores","crops","spot","fetchtrees","fetchores","fetchcrops")){
                target.then(Commands.literal(action).executes(ctx->{
                    var p=ctx.getSource().getPlayerOrException();
                    var save=CompanionSave.of(p.level().getServer());
                    var selected=save.find(chosen);
                    if(selected!=null && p.level().getEntity(selected.entity()) instanceof Allay a && a.isAlive() && !p.isSpectator()){
                        var k=chosen;
                        var e=selected;
                        if(e.owner().equals(p.getUUID())){
                            if(action.equals("guard"))return Guard.start(p,a,k);
                            if(java.util.List.of("trees","ores","crops","spot","fetchtrees","fetchores","fetchcrops").contains(action))return Scout.start(p,a,k,action);
                            ResourceWork.cancel(a);
                            if(!action.equals("off")){
                                var mode=action.equals("stay")?Mode.STAY:Mode.FOLLOW;
                                save.update(k,snapshot(a,e.owner(),mode));
                                a.setDeltaMovement(Vec3.ZERO);
                            }
                            if(action.equals("stay")||action.equals("follow")){
                                Voices.say(a,action.equals("follow")?Voices.Cue.FOLLOW:Voices.Cue.STAY);
                                if(action.equals("follow"))ResourceWork.followOnly(a);
                                else ResourceWork.manualStop(a);
                                p.sendSystemMessage(Component.literal(name(k)+(action.equals("stay")?" · 原地等待":" · 已停工，跟随你")));
                                return 1;
                            }
                            return ResourceWork.command(p,ResourceWork.Mode.valueOf(action.toUpperCase(java.util.Locale.ROOT)),k);
                        }
                    }
                    p.sendSystemMessage(Component.literal("伙伴不可用，请重新瞄准自己的伙伴"));
                    return 0;
                }));
            }
            orders.then(target);
            }
            root.then(orders);
            var craft=Commands.literal("craft");
            for(Kind chosen:Kind.values()){
                craft.then(Commands.literal(chosen.name())
                    .then(Commands.argument("item",StringArgument.word())
                        .then(Commands.argument("count",IntegerArgument.integer(1,CraftOrders.MAX_COUNT))
                            .executes(ctx->CraftOrders.order(ctx.getSource().getPlayerOrException(),chosen,
                                StringArgument.getString(ctx,"item"),IntegerArgument.getInteger(ctx,"count"))))));
            }
            root.then(craft);
            var materials=Commands.literal("materials");
            for(Kind chosen:Kind.values()){
                var who=Commands.literal(chosen.name());
                for(String option:java.util.List.of("save","durable"))
                    who.then(Commands.literal(option).executes(ctx->CraftOrders.preference(ctx.getSource().getPlayerOrException(),chosen,option.equals("durable"))));
                materials.then(who);
            }
            root.then(materials);
            var build=Commands.literal("build");
            for(Kind chosen:Kind.values()){
                var length=Commands.argument("length",IntegerArgument.integer(1,12));
                length.executes(ctx->Construction.order(ctx.getSource().getPlayerOrException(),chosen,
                    StringArgument.getString(ctx,"project"),StringArgument.getString(ctx,"heading"),IntegerArgument.getInteger(ctx,"length")));
                length.then(Commands.argument("start",StringArgument.word()).executes(ctx->Construction.checked(
                    ctx.getSource().getPlayerOrException(),chosen,StringArgument.getString(ctx,"project"),
                    StringArgument.getString(ctx,"heading"),IntegerArgument.getInteger(ctx,"length"),StringArgument.getString(ctx,"start"))));
                build.then(Commands.literal(chosen.name()).then(Commands.argument("project",StringArgument.word())
                    .then(Commands.argument("heading",StringArgument.word()).then(length))));
            }
            root.then(build);
            root.then(Commands.literal("blueprint").then(Commands.argument("plan",StringArgument.word())
                .executes(ctx->Blueprint.order(ctx.getSource().getPlayerOrException(),StringArgument.getString(ctx,"plan")))));
            var farm=Commands.literal("farm");
            for(Kind chosen:Kind.values()){
                var start=Commands.argument("start",StringArgument.word()).executes(ctx->Farm.order(
                    ctx.getSource().getPlayerOrException(),chosen,StringArgument.getString(ctx,"crop"),
                    StringArgument.getString(ctx,"heading"),StringArgument.getString(ctx,"start")));
                farm.then(Commands.literal(chosen.name()).then(Commands.argument("crop",StringArgument.word())
                    .then(Commands.argument("heading",StringArgument.word()).then(start))));
            }
            root.then(farm);
            var team=Commands.literal("team");
            for(String action:java.util.List.of("auto","wood","mine","gather","stop","status"))
                team.then(Commands.literal(action).executes(ctx->Team.order(ctx.getSource().getPlayerOrException(),action)));
            root.then(team);
            root.then(Commands.literal("depot").then(Commands.argument("category",StringArgument.word())
                .then(Commands.argument("position",StringArgument.word()).executes(ctx->Depot.bind(
                    ctx.getSource().getPlayerOrException(),StringArgument.getString(ctx,"category"),
                    StringArgument.getString(ctx,"position"))))));
            dispatcher.register(root);
        });
        UseEntityCallback.EVENT.register((player,level,hand,entity,hit)->{
            if(!(entity instanceof Allay a)) return InteractionResult.PASS;
            if (level.isClientSide()) {
                var label = a.getCustomName();
                if (a.isNoAi() && label != null) {
                    var marker = label.getStyle().getInsertion();
                    for (Kind kind : Kind.values()) {
                        if (tag(kind).equals(marker)) return InteractionResult.SUCCESS;
                    }
                }
                return InteractionResult.PASS;
            }
            for(Kind k:Kind.values()) if(a.entityTags().contains(tag(k))) {
                if (hand != net.minecraft.world.InteractionHand.MAIN_HAND) return InteractionResult.SUCCESS;
                if(level instanceof ServerLevel world && !player.isSpectator()) {
                    var save=CompanionSave.of(world.getServer());
                    var e=save.find(k);
                    if(e!=null && a.getUUID().equals(e.entity()) && player.getUUID().equals(e.owner())) {
                        int now = world.getServer().getTickCount();
                        Integer last = lastUse.put(a, now);
                        if (last != null && now - last <= 5) return InteractionResult.SUCCESS;
                        if (player.isShiftKeyDown()) {
                            if(Guard.active(a))Guard.stop(a);
                            player.sendSystemMessage(Component.literal(exchange(player, a, k)));
                            Voices.say(a,Voices.Cue.INTERACT);
                            return InteractionResult.SUCCESS;
                        }
                        var mode = e.mode() == Mode.STAY ? Mode.FOLLOW : Mode.STAY;
                        Voices.say(a,mode==Mode.FOLLOW?Voices.Cue.FOLLOW:Voices.Cue.STAY);
                        if(mode==Mode.FOLLOW)ResourceWork.followOnly(a);
                        else ResourceWork.manualStop(a);
                        save.update(k, snapshot(a, e.owner(), mode));
                        a.setDeltaMovement(Vec3.ZERO);
                        player.sendSystemMessage(Component.literal(status(save,k)));
                    }
                }
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity,world)->{
            if(entity instanceof Allay a) for(Kind k:Kind.values()) if(a.entityTags().contains(tag(k))) {
                var e=CompanionSave.of(world.getServer()).find(k);
                if(e==null || !a.getUUID().equals(e.entity())) {
                    world.getServer().execute(()->{
                        if(!a.isRemoved()) a.discard();
                    });
                }
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity,world)->{
            if(entity instanceof Allay a && a.getRemovalReason()!=null && a.getRemovalReason().shouldDestroy()) for(Kind k:Kind.values())
                if(a.entityTags().contains(tag(k))) CompanionSave.of(world.getServer()).remove(k,a.getUUID());
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(Blueprint::shutdown);
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(server.getTickCount()%20==0)for(var player:server.getPlayerList().getPlayers())Blueprint.resume(player);
            var save=CompanionSave.of(server);
            for(Kind k:Kind.values()) {
                var e=save.find(k);
                if(e==null) continue;
                var live=server.overworld().getEntityInAnyDimension(e.entity());
                if(!(live instanceof Allay a) || !a.entityTags().contains(tag(k))) continue;
                Pillar.recover(a);
                var p=server.getPlayerList().getPlayer(e.owner());
                if(p!=null&&p.level()==a.level()&&!Blueprint.pending(a)&&Expedition.away(a))Blueprint.resume(p);
                boolean working=false;
                if(p!=null&&p.level()==a.level()&&!Blueprint.pending(a)&&!CraftOrders.pending(a)&&Bench.pending(a))
                    Bench.collect(p,a,Packs.of(server).bag(e.owner(),k));
                if(Pillar.descending(a) && p!=null && p.level()==a.level() && !p.isSpectator()){
                    working=true;
                    Pillar.down(p,a,Packs.of(server).bag(e.owner(),k));
                }else if(e.mode()==Mode.FOLLOW && p!=null && p.level()==a.level() && !p.isSpectator()) {
                    var bag=Packs.of(server).bag(e.owner(),k);
                    if(Depot.pending(a))working=Depot.tick(p,a,k,bag);
                    else if(Blueprint.pending(a))working=Blueprint.tick(p,a,k,bag);
                    else if(Team.waiting(a))working=Team.tick(p,a,k,bag);
                    else if(Guard.active(a))working=Guard.tick(p,a,k,bag);
                    else if(Scout.pending(a))working=Scout.tick(p,a,k);
                    else if(Fetch.returning(p,a))working=Fetch.deliver(p,a,k,bag);
                    else if(Construction.pending(a))working=Construction.tick(p,a,k,bag);
                    else if(Smelting.pending(a)) working=Smelting.tick(p,a,k,bag);
                    else if(CraftOrders.pending(a)) working=CraftOrders.tick(p,a,k,bag);
                    else if(CraftOrders.afterBench(p,a,k,bag))working=true;
                    else if(Farm.pending(a))working=Farm.tick(p,a,k,bag);
                    else working=ResourceWork.tick(p,a,k,bag);
                    if(!working && !Pillar.busy(a) && !CraftOrders.pending(a)) Trail.follow(p,a,k);
                }
                else {
                    ResourceWork.cancel(a);
                    Assist.pause(a);
                    if(Guard.active(a))a.setPermanentlyInvulnerable(true);
                    Trail.stop(a);
                    if(e.mode()==Mode.STAY) WorkFeedback.idle(a,"原地等待","坐着休息");
                    else WorkFeedback.idle(a,"跟随","待命中");
                }
                if(!Pillar.jumping(a)) Trail.settle(a);
                boolean crouch = e.mode()==Mode.FOLLOW && p!=null && p.level()==a.level()
                    && !p.isSpectator() && p.isShiftKeyDown() && !a.isInWater();
                a.setShiftKeyDown(crouch||Construction.bridging(a));
                var pose = e.mode() == Mode.STAY && !a.isInWater() && !a.isInLava()
                        && !a.level().noCollision(a, a.getBoundingBox().move(0, -.06, 0))
                        ? net.minecraft.world.entity.Pose.SITTING : net.minecraft.world.entity.Pose.STANDING;
                if (a.getPose() != pose) a.setPose(pose);
                if(!working) lookAtOwner(a, k, p, e.mode());
                Voices.tick(a,!working&&p!=null&&p.level()==a.level()&&!p.isSpectator()&&a.distanceTo(p)<12
                    &&!Guard.active(a)&&!Blueprint.pending(a)&&ResourceWork.idle(a)&&!Packs.of(server).bag(e.owner(),k).busy());
                Reaction.tick(a, p);
                WorkFeedback.tick(a, p);
                if (p!=null && p.level()==a.level() && !p.isSpectator() && e.mode()==Mode.FOLLOW)
                    Packs.of(server).bag(e.owner(),k).collect(a,p);
                if(server.getTickCount()%40==0) {
                    var now=snapshot(a,e.owner(),e.mode());
                    if(!now.equals(e)) save.update(k,now);
                }
            }
        });
    }
}








