package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

final class DepotScreen extends Screen {
    private final BlockPos pos;
    private final KeyMapping key;
    private boolean confirm;
    DepotScreen(BlockPos pos,KeyMapping key){
        super(Component.literal("三姐妹共用仓库"));
        this.pos=pos.immutable();this.key=key;
    }
    @Override protected void init(){
        int x=width/2-108,y=height/2-96;
        String[] labels={"木材箱","矿物箱","农产箱","补给箱","查看全部绑定",confirm?"确认全部解绑":"全部解绑…"};
        String[] actions={"wood","mine","gather","supply","list","clear"};
        for(int i=0;i<actions.length;i++){
            String action=actions[i];
            addRenderableWidget(Button.builder(Component.literal(labels[i]),b->{
                if(action.equals("clear")&&!confirm){confirm=true;rebuildWidgets();return;}
                var player=minecraft.player;onClose();
                if(player!=null)player.connection.sendCommand("companions depot "+action+" "+pos.asLong());
            }).bounds(x+110*(i%2),y+40+24*(i/2),106,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("关闭"),b->onClose()).bounds(x,y+173,216,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        int x=width/2,y=height/2-96;
        g.centeredText(font,title,x,y,0xfff5edff);
        g.centeredText(font,"当前单箱 "+pos.toShortString(),x,y+15,0xffb8dcff);
        g.centeredText(font,"选类别绑定，再选同类解除",x,y+28,0xffeeeeee);
        g.centeredText(font,"每类一个箱，换箱后原绑定解除",x,y+116,0xffeeeeee);
        g.centeredText(font,"木材、矿物、农产箱只收新收获",x,y+130,0xffeeeeee);
        g.centeredText(font,"补给箱可放种植材料、工具与路桥材料",x,y+144,0xffeeeeee);
        g.centeredText(font,"请保持箱子在主人 12 格内",x,y+158,0xffcbc4dd);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
