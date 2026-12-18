package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.allay.Allay;

final class TeamScreen extends Screen {
    private final Allay actor;
    private final KeyMapping key;
    TeamScreen(Allay actor,KeyMapping key){
        super(Component.literal("三姐妹 · 协作"));
        this.actor=actor;this.key=key;
    }
    @Override protected void init(){
        int x=width/2-106,y=height/2-95;
        String[] labels={"自动分工","一起砍树","一起挖矿","一起收获","查看分工","全队停工"};
        String[] actions={"auto","wood","mine","gather","status","stop"};
        for(int i=0;i<actions.length;i++){
            var action=actions[i];
            addRenderableWidget(Button.builder(Component.literal(labels[i]),b->{
                var p=minecraft.player;onClose();
                if(p!=null)p.connection.sendCommand("companions team "+action);
            }).bounds(x+108*(i%2),y+37+24*(i/2),104,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("返回"),b->minecraft.gui.setScreen(new OrderScreen(actor,key)))
            .bounds(x,y+165,212,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        super.extractRenderState(g);
        int x=width/2,y=height/2-95;
        g.centeredText(font,title,x,y,0xfff5edff);
        g.centeredText(font,"10 格内至少两位空闲跟随的伙伴",x,y+18,0xffb8dcff);
        g.centeredText(font,"按距离和工具分工，完成后自动跟随",x,y+113,0xffeeeeee);
        g.centeredText(font,"队内可转交备用工具和多余原木",x,y+127,0xffeeeeee);
        g.centeredText(font,"单独叫停请对准她选择跟随我",x,y+141,0xffcbc4dd);
    }
    @Override public boolean keyPressed(KeyEvent e){
        if(!key.matches(e))return super.keyPressed(e);
        if(!e.repeat())onClose();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
}
