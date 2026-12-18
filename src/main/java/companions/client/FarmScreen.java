package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.animal.allay.Allay;

final class FarmScreen extends Screen {
    private static final String[] CROPS={"wheat","carrots","potatoes","beets"};
    private static final String[] NAMES={"小麦","胡萝卜","马铃薯","甜菜"};
    private static final String[] MEALS={"bread","baked_potato","cooked_beef","cooked_porkchop","cooked_chicken","cooked_mutton","cooked_cod","cooked_salmon"};
    private static final String[] LABEL={"面包","烤马铃薯","牛排","熟猪排","熟鸡肉","熟羊肉","熟鳕鱼","熟鲑鱼"};
    private static final Direction[] DIR={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private static final String[] BEARING={"北 −Z","东 +X","南 +Z","西 −X"};
    private final Allay actor;
    private final BlockPos start;
    private final String target;
    private final KeyMapping key;
    private int type,dir,qty=1;
    private final Button[] crops=new Button[4],directions=new Button[4];
    FarmScreen(Allay a,String name,KeyMapping mapping,float yaw){
        super(Component.literal(a.getName().getString()+" · 农田与厨房"));
        actor=a;target=name;key=mapping;start=a.blockPosition().immutable();
        for(int i=0;i<4;i++)if(DIR[i]==Direction.fromYRot(yaw))dir=i;
    }
    private void refresh(){
        for(int i=0;i<4;i++){crops[i].active=i!=type;directions[i].active=i!=dir;}
    }
    private void send(String command){
        var p=minecraft.player;onClose();
        if(p!=null&&actor.isAlive()&&actor.level()==p.level())p.connection.sendCommand("companions "+command);
    }
    private Button button(String label,int x,int y,int w,Runnable action){
        return addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(x,y,w,19).build());
    }
    @Override protected void init(){
        int x=width/2-112,y=height/2-108;
        for(int i=0;i<4;i++){
            int n=i;
            crops[i]=button(NAMES[i],x+56*i,y+15,54,()->{type=n;refresh();});
            directions[i]=button(BEARING[i],x+56*i,y+36,54,()->{dir=n;refresh();});
        }
        refresh();
        button("持续照料 3×3",x,y+83,132,()->send("farm "+target+" "+CROPS[type]+" "+DIR[dir].getSerializedName()+" "+start.asLong()));
        button("返回",x+134,y+83,88,()->minecraft.gui.setScreen(new OrderScreen(actor,key)));
        button("−",x,y+119,40,()->qty=Math.max(1,qty-1));
        button("+",x+182,y+119,40,()->qty=Math.min(64,qty+1));
        for(int i=0;i<8;i++){
            int n=i;
            button(LABEL[i],x+56*(i%4),y+141+21*(i/4),54,()->send("craft "+target+" "+MEALS[n]+" "+qty));
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        int x=width/2,y=height/2-108;
        g.centeredText(font,title,x,y,0xfff5edff);
        g.centeredText(font,"田地中心 "+start.relative(DIR[dir],2).below().toShortString(),x,y+58,0xffb8dcff);
        g.centeredText(font,"备好锄头和种子，水距每格不超过 4 格",x,y+70,0xffeeeeee);
        g.centeredText(font,"厨房 · 点击食物下单，将结束种田",x,y+106,0xfff5edff);
        g.centeredText(font,"制作 "+qty+" 份",x,y+124,0xffb8dcff);
        g.centeredText(font,"面包用工作台 · 烹饪用煤和熔炉",x,y+186,0xffeeeeee);
        g.centeredText(font,"跟随可停止 · 已下炉的物品留在炉内",x,y+200,0xffcbc4dd);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
