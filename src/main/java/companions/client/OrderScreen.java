package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.phys.EntityHitResult;

final class OrderScreen extends Screen {
    private boolean fetch;
    private final Allay actor;
    private final KeyMapping key;
    private final String target;
    static void open(Minecraft mc,KeyMapping key){
        if(mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Allay a && a.getCustomName()!=null){
            var tag=a.getCustomName().getStyle().getInsertion();
            if("companions.FISH".equals(tag)||"companions.MIMI".equals(tag)||"companions.DRAGON".equals(tag)){
                mc.gui.setScreen(new OrderScreen(a,key));
                return;
            }
        }
        if(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult block&&mc.level!=null
            &&mc.level.getBlockState(block.getBlockPos()).is(net.minecraft.world.level.block.Blocks.CHEST)){
            mc.gui.setScreen(new DepotScreen(block.getBlockPos(),key));return;
        }
        mc.player.sendOverlayMessage(Component.literal("请将准星对准伙伴或普通单箱"));
    }
    OrderScreen(Allay a,KeyMapping key){
        super(Component.literal("给 "+a.getCustomName().getString()+" 下令"));
        actor=a;
        target=a.getCustomName().getStyle().getInsertion().substring("companions.".length());
        this.key=key;
    }
    @Override protected void init(){
        for(int i=0;i<2;i++){
            boolean strong=i==1;
            addRenderableWidget(Button.builder(Component.literal(strong?"耐用优先":"保留金钻"),b->{
                var p=minecraft.player;
                onClose();
                if(p!=null && actor.isAlive() && actor.level()==p.level())
                    p.connection.sendCommand("companions materials "+target+" "+(strong?"durable":"save"));
            }).bounds(width/2-100+i*68,height/2+68,66,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("农业…"),b->minecraft.gui.setScreen(new FarmScreen(actor,target,key,minecraft.player.getYRot())))
            .bounds(width/2+36,height/2+68,64,20).build());
        String[] explore=fetch?new String[]{"采木送回","采矿送回","采粮送回","查坐标"}:new String[]{"找树","找矿","找作物","查坐标"};
        String[] survey={"trees","ores","crops","spot"};
        for(int i=0;i<4;i++){
            var action=(fetch&&i<3?"fetch":"")+survey[i];
            addRenderableWidget(Button.builder(Component.literal(explore[i]),b->{
                var player=minecraft.player;
                onClose();
                if(player!=null && actor.isAlive() && actor.level()==player.level())
                    player.connection.sendCommand("companions order "+target+" "+action);
            }).bounds(width/2-100+i*51,height/2+91,47,20).build());
        }
        String[] labels={"跟随我","原地等待","自动采集","按手持工具","砍树","挖矿","收获作物","停止工作"};
        String[] actions={"follow","stay","auto","hand","wood","mine","gather","off"};
        for(int i=0;i<labels.length;i++){
            var action=actions[i];
            addRenderableWidget(Button.builder(Component.literal(labels[i]),b->{
                var player=minecraft.player;
                onClose();
                if(player!=null && actor.isAlive() && actor.level()==player.level())
                    player.connection.sendCommand("companions order "+target+" "+action);
            }).bounds(width/2-100+i%2*102,height/2-51+i/2*23,98,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("护卫"),b->{
            var player=minecraft.player;
            onClose();
            if(player!=null && actor.isAlive() && actor.level()==player.level())
                player.connection.sendCommand("companions order "+target+" guard");
        }).bounds(width/2-100,height/2+45,38,20).build());
        addRenderableWidget(Button.builder(Component.literal("施工…"),b->minecraft.gui.setScreen(new BuildScreen(actor,target,key,minecraft.player.getYRot())))
            .bounds(width/2-60,height/2+45,38,20).build());
        addRenderableWidget(Button.builder(Component.literal(fetch?"探索":"采送…"),b->{fetch=!fetch;rebuildWidgets();})
            .bounds(width/2+20,height/2+45,38,20).build());
        addRenderableWidget(Button.builder(Component.literal("协作…"),b->minecraft.gui.setScreen(new TeamScreen(actor,key)))
            .bounds(width/2+60,height/2+45,40,20).build());
        addRenderableWidget(Button.builder(Component.literal("合成…"),b->minecraft.gui.setScreen(new CraftOrderScreen(actor,target,key)))
            .bounds(width/2-20,height/2+45,38,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        var view=ClientWorkReports.get(actor.getId());
        int top=height/2-99;
        g.centeredText(font,title,width/2,top,0xfff5edff);
        g.centeredText(font,Component.literal("当前任务："+view.task()),width/2,top+15,0xffb8dcff);
        int color=view.tone()==2?0xffffc27a:view.tone()==1?0xff9ff0c8:0xffc9c2dc;
        g.centeredText(font,Component.literal("工作反馈："+view.status()),width/2,top+28,color);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();
        return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}


