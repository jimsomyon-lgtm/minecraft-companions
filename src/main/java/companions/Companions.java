package companions;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.commands.Commands;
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
    static String name(Kind k) { return k==Kind.FISH ? "小鱼" : "小龙"; }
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
        double side=k==Kind.FISH ? 1 : -1;
        for (int dy : new int[]{1,0,2,-1}) for (int dx : new int[]{2,1,-1,-2})
            for (int dz : new int[]{0,1,-1}) {
                var b=p.blockPosition().offset((int)(side*dx),dy,dz);
                if(!world.getWorldBorder().isWithinBounds(b) || world.isOutsideBuildHeight(b)
                    || !world.hasChunkAt(b) || !world.isEmptyBlock(b) || !world.isEmptyBlock(b.above())) continue;
                var v=Vec3.atBottomCenterOf(b);
                var box=a.getBoundingBox().move(v.subtract(a.position()));
                if(world.noCollision(a,box) && world.getEntities(a,box).isEmpty()) return v;
            }
        return null;
    }
    static String change(ServerPlayer p, Kind k, boolean summon) {
        var world=p.level();
        var save=CompanionSave.of(world.getServer());
        Entry e=save.find(k);
        if(p.isSpectator()) return "旁观模式不可操作";
        if(e!=null && !p.getUUID().equals(e.owner())) return "只有伙伴的主人可以操作";
        if(!summon) {
            if(e==null) return name(k)+"尚未召唤";
            var live=world.getEntityInAnyDimension(e.entity());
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
                net.minecraft.ChatFormatting.AQUA : net.minecraft.ChatFormatting.LIGHT_PURPLE)
                .withStyle(style -> style.withInsertion(tag(k))));
            a.setCustomNameVisible(true);
        }
        Vec3 v=landing(world,p,a,k);
        if(v==null) return "附近没有安全落点";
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
        return name(k)+"已来到身边";
    }
    static void follow(ServerPlayer p, Allay a, Kind k) {
        double yaw=Math.toRadians(p.getYRot()),side=k==Kind.FISH?1.25:-1.25;
        var target=p.position().add(Math.sin(yaw)*1.6+side*Math.cos(yaw),1.15,
            -Math.cos(yaw)*1.6+side*Math.sin(yaw));
        var delta=target.subtract(a.position());
        if(delta.lengthSqr()>144) {
            Vec3 v=landing(p.level(),p,a,k);
            if(v!=null) a.snapTo(v);
            a.setDeltaMovement(Vec3.ZERO);
        } else {
            a.setDeltaMovement(Vec3.ZERO);
            a.move(net.minecraft.world.entity.MoverType.SELF,delta.scale(Math.min(.18,.42/Math.max(.1,delta.length()))));
            float angle=(float)Math.toDegrees(Math.atan2(a.getX()-p.getX(),p.getZ()-a.getZ()));
            a.setYRot(angle); a.setYHeadRot(angle); a.setYBodyRot(angle);
        }
    }
    @Override public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher,registry,environment)->{
            var root=Commands.literal("companions").then(Commands.literal("status").executes(c->{
                var save=CompanionSave.of(c.getSource().getServer());
                c.getSource().sendSuccess(()->Component.literal(status(save,Kind.FISH)+" | "+status(save,Kind.DRAGON)),false);
                return 1;
            }));
            for(boolean summon:new boolean[]{true,false}) {
                var branch=Commands.literal(summon?"summon":"dismiss");
                for(Kind k:Kind.values()) branch.then(Commands.literal(k==Kind.FISH?"fish":"dragon").executes(c->{
                    String msg=change(c.getSource().getPlayerOrException(),k,summon);
                    c.getSource().sendSuccess(()->Component.literal(msg),false);
                    return 1;
                }));
                root.then(branch);
            }
            dispatcher.register(root);
        });
        UseEntityCallback.EVENT.register((player,level,hand,entity,hit)->{
            if(!(entity instanceof Allay a)) return InteractionResult.PASS;
            for(Kind k:Kind.values()) if(a.entityTags().contains(tag(k))) {
                if(level instanceof ServerLevel world && !player.isSpectator()) {
                    var save=CompanionSave.of(world.getServer());
                    var e=save.find(k);
                    if(e!=null && a.getUUID().equals(e.entity()) && player.getUUID().equals(e.owner())) {
                        save.update(k,snapshot(a,e.owner(),e.mode()==Mode.STAY?Mode.FOLLOW:Mode.STAY));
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
        ServerTickEvents.END_SERVER_TICK.register(server->{
            var save=CompanionSave.of(server);
            for(Kind k:Kind.values()) {
                var e=save.find(k);
                if(e==null) continue;
                var live=server.overworld().getEntityInAnyDimension(e.entity());
                if(!(live instanceof Allay a) || !a.entityTags().contains(tag(k))) continue;
                var p=server.getPlayerList().getPlayer(e.owner());
                if(e.mode()==Mode.FOLLOW && p!=null && p.level()==a.level() && !p.isSpectator()) follow(p,a,k);
                else a.setDeltaMovement(Vec3.ZERO);
                if(server.getTickCount()%40==0) {
                    var now=snapshot(a,e.owner(),e.mode());
                    if(!now.equals(e)) save.update(k,now);
                }
            }
        });
    }
}
