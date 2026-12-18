package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.animal.allay.Allay;

final class BlueprintScreen extends Screen {
    private static final String[] NAMES={"小屋","围墙","道路","木屋"};
    private static final String[] INFO={"5×5 · 两格门洞 · 平顶","7×1 · 两格高","3×5 · 替换天然草土","5×5 · 自动备料与互助"};
    private static final Direction[] DIR={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final String[] LABEL={"北","东","南","西"};
    private final net.minecraft.core.BlockPos origin;
    private final KeyMapping key;
    private int type,dir;
    BlueprintScreen(net.minecraft.core.BlockPos start,int facing,KeyMapping key){
        super(Component.literal("团队蓝图 · 上北下南"));
        origin=start.immutable();dir=facing;this.key=key;
    }
    private void send(String plan){
        var p=minecraft.player;onClose();
        if(p!=null)p.connection.sendCommand("companions blueprint "+plan);
    }
    @Override protected void init(){
        int x=width/2-110,y=height/2-108;
        addRenderableWidget(Button.builder(Component.literal("资源记忆"),b->send("memory")).bounds(x+155,y+46,65,20).build());
        for(int i=0;i<4;i++){
            int j=i;
            addRenderableWidget(Button.builder(Component.literal(NAMES[i]),b->type=j).bounds(x+i*55,y+15,53,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("转向"),b->dir=(dir+1)%4).bounds(x,y+191,60,20).build());
        addRenderableWidget(Button.builder(Component.literal("全员停建"),b->send("stop")).bounds(x+63,y+191,76,20).build());
        addRenderableWidget(Button.builder(Component.literal("确认施工"),b->send(type+"_"+dir+"_"+origin.asLong())).bounds(x+142,y+191,78,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        int x=width/2,y=height/2-108;
        g.centeredText(font,title,x,y,0xfffaf6ff);
        var cells=companions.Blueprint.plan(origin,DIR[dir],type);
        int cx=x-4-DIR[dir].getStepX()*(type==1?5:25),cy=y+76-DIR[dir].getStepZ()*(type==1?5:25);
        g.fill(cx,cy,cx+9,cy+9,0xffffca70);
        for(var c:cells){
            int u=cx+10*(c.pos().getX()-origin.getX()),v=cy+10*(c.pos().getZ()-origin.getZ());
            if(c.pos().getY()<=origin.getY())g.fill(u,v,u+9,v+9,0xff86d9fa);
            else if((type==0||type==3)&&c.pos().getY()>=origin.getY()+2)g.fill(u+3,v+3,u+6,v+6,0xffceafff);
        }
        g.centeredText(font,NAMES[type]+" · 朝"+LABEL[dir]+" · "+INFO[type],x,y+126,0xffc4efff);
        g.centeredText(font,"金色为起点 "+origin.toShortString(),x,y+142,0xffffda99);
        if(type==3){
            g.centeredText(font,"橡木板 40 · 橡木楼梯 20 · 玻璃 3",x,y+157,0xffffffff);
            g.centeredText(font,"橡木门、工作台、木桶、灯笼各 1",x,y+173,0xffd8cceb);
        }else g.centeredText(font,"圆石 × "+cells.size()+" · 个人背包 / 补给箱",x,y+158,0xffffffff);
        if(type!=3)g.centeredText(font,"附近空闲跟随伙伴参加 · 停建保留已建部分",x,y+174,0xffd8cceb);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
