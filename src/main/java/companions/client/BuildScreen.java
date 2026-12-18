package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.animal.allay.Allay;

final class BuildScreen extends Screen {
    private static final String[] TASKS={"bridge","road","tunnel"};
    private static final String[] NAMES={"搭桥","铺路","挖通道"};
    private static final String[] INFO={"只补空隙 · 圆石、深板岩圆石或木板","用圆石或木板替换表层草方块和泥土","宽 1 高 2 · 土石山体 · 石头需合适的镐"};
    private static final Direction[] DIR={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final String[] LABEL={"北 −Z","东 +X","南 +Z","西 −X"};
    private final Allay actor;
    private final net.minecraft.core.BlockPos start;
    private final String target;
    private final KeyMapping key;
    private int type,dir,length=4;
    private final Button[] tasks=new Button[3], directions=new Button[4];
    BuildScreen(Allay actor,String target,KeyMapping key,float yaw){
        super(Component.literal("给 "+actor.getName().getString()+" 下施工单"));
        this.actor=actor;this.start=actor.blockPosition().immutable();this.target=target;this.key=key;
        for(int i=0;i<4;i++)if(DIR[i]==Direction.fromYRot(yaw))dir=i;
    }
    private void refresh(){
        for(int i=0;i<3;i++)tasks[i].active=i!=type;
        for(int i=0;i<4;i++)directions[i].active=i!=dir;
    }
    @Override protected void init(){
        int x=width/2-110,y=height/2-98;
        for(int i=0;i<3;i++){
            int j=i;
            tasks[i]=addRenderableWidget(Button.builder(Component.literal(NAMES[i]),b->{type=j;refresh();})
                .bounds(x+i*74,y+20,72,20).build());
        }
        for(int i=0;i<4;i++){
            int j=i;
            directions[i]=addRenderableWidget(Button.builder(Component.literal(LABEL[i]),b->{dir=j;refresh();})
                .bounds(x+i*56,y+65,52,20).build());
        }
        refresh();
        addRenderableWidget(Button.builder(Component.literal("−"),b->length=Math.max(1,length-1)).bounds(x,y+93,52,20).build());
        addRenderableWidget(Button.builder(Component.literal("+"),b->length=Math.min(12,length+1)).bounds(x+168,y+93,52,20).build());
        addRenderableWidget(Button.builder(Component.literal("团队蓝图…"),b->minecraft.gui.setScreen(new BlueprintScreen(minecraft.player.blockPosition(),dir,key))).bounds(x,y+169,106,20).build());
        addRenderableWidget(Button.builder(Component.literal("开始施工"),b->{
            var p=minecraft.player;
            onClose();
            if(p!=null&&actor.isAlive()&&actor.level()==p.level())
                p.connection.sendCommand("companions build "+target+" "+TASKS[type]+" "+DIR[dir].getSerializedName()+" "+length+" "+start.asLong());
        }).bounds(x+114,y+169,106,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        int x=width/2,y=height/2-98;
        g.centeredText(font,title,x,y,0xfffaf6ff);
        g.centeredText(font,INFO[type],x,y+47,0xffbadaff);
        g.centeredText(font,NAMES[type]+" · "+LABEL[dir]+" · "+length+" 格",x,y+99,0xffffdf92);

        g.centeredText(font,"起点 "+start.toShortString()+"  →  "+start.relative(DIR[dir],length).toShortString(),x,y+125,0xffd7f6ff);
        g.centeredText(font,"从伙伴前一格开始 · 跟随停工 · 已建部分保留",x,y+146,0xffcbc4dd);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}

