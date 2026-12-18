package companions.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.animal.allay.Allay;

/** V → 合成…: a small explicit order pad. All actual planning/consumption happens on the server. */
final class CraftOrderScreen extends Screen {
    private final Allay actor;
    private final KeyMapping key;
    private final String target;
    private EditBox countBox;
    private final Button[] toolButtons = new Button[5];
    private Button materialButton;
    private int material;
    private static final String[] MATERIALS = {"wooden", "stone", "copper", "iron", "golden", "diamond"};
    private static final String[] MATERIAL_LABELS = {"木质", "石质", "铜质", "铁质", "金质", "钻石"};
    private static final String[] MATERIAL_PREFIX = {"木", "石", "铜", "铁", "金", "钻石"};
    private static final String[] SHAPES = {"axe", "pickaxe", "shovel", "hoe", "sword"};
    private static final String[] SHAPE_LABELS = {"斧", "镐", "锹", "锄", "剑"};

    CraftOrderScreen(Allay a, String target, KeyMapping key) {
        super(Component.literal("给 " + a.getCustomName().getString() + " 下合成单"));
        this.actor = a; this.target = target; this.key = key;
    }

    private void submit(String item) {
        var player = minecraft.player;
        if (player == null) return;
        int count;
        try { count = Integer.parseInt(countBox.getValue().trim()); }
        catch (RuntimeException bad) { player.sendOverlayMessage(Component.literal("先填数量：1 到 256 的整数")); return; }
        if (count < 1 || count > 256) { player.sendOverlayMessage(Component.literal("一次最多合成 256 个，数量至少为 1")); return; }
        onClose();
        if (actor.isAlive() && actor.level() == player.level())
            player.connection.sendCommand("companions craft " + target + " " + item + " " + count);
    }

    @Override protected void init() {
        int top = height / 2 - 117;
        countBox = new EditBox(font, width / 2 - 30, top + 51, 60, 20, Component.literal("数量"));
        countBox.setValue("1");
        countBox.setMaxLength(3);
        countBox.setCentered(true);
        addRenderableWidget(countBox);

        String[] labels = {"木板", "木棍", "工作台", "火把", "面包"};
        String[] items = {"planks", "stick", "crafting_table", "torch", "bread"};
        for (int i = 0; i < labels.length; i++) {
            String item = items[i];
            addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> submit(item))
                .bounds(width / 2 - 100 + i % 2 * 102, top + 75 + i / 2 * 23, 98, 20).build());
        }
        for (int j = 0; j < SHAPES.length; j++) {
            int col = 5 + j;
            int shape = j;
            toolButtons[j] = addRenderableWidget(Button.builder(Component.literal(MATERIAL_PREFIX[material] + SHAPE_LABELS[j]), b -> submit(MATERIALS[material] + "_" + SHAPES[shape]))
                .bounds(width / 2 - 100 + col % 2 * 102, top + 75 + col / 2 * 23, 98, 20).build());
        }
        materialButton = addRenderableWidget(Button.builder(Component.literal("材质：" + MATERIAL_LABELS[material]), b -> cycleMaterial())
            .bounds(width / 2 - 170, top + 51, 120, 20).build());
        String[] metals={"copper","iron","gold"};
        String[] titles={"烧铜锭","烧铁锭","烧金锭"};
        for(int i=0;i<3;i++){
            String ingot=metals[i]+"_ingot";
            addRenderableWidget(Button.builder(Component.literal(titles[i]),b->submit(ingot))
                .bounds(width/2-100+i*68,top+190,64,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("取消"), b -> onClose())
            .bounds(width / 2 - 100, top + 214, 200, 20).build());
    }
    private void cycleMaterial() {
        material = (material + 1) % MATERIALS.length;
        materialButton.setMessage(Component.literal("材质：" + MATERIAL_LABELS[material]));
        for (int j = 0; j < toolButtons.length; j++) toolButtons[j].setMessage(Component.literal(MATERIAL_PREFIX[material] + SHAPE_LABELS[j]));
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        int top = height / 2 - 117;
        g.centeredText(font, title, width / 2, top, 0xfff5edff);
        g.centeredText(font, Component.literal("烧炼 1–64 锭 · 粗矿 + 煤炭或木炭 + 熔炉或 8 圆石"), width / 2, top + 23, 0xffb8dcff);
        g.centeredText(font, Component.literal("工具、面包、制炉需工作台 · 没有时用 4 木板制台"), width / 2, top + 37, 0xffc9c2dc);
    }

    @Override public boolean keyPressed(KeyEvent e) {
        if (!key.matches(e)) return super.keyPressed(e);
        if (!e.repeat()) onClose();
        return true;
    }
    @Override public boolean isPauseScreen() { return false; }
}


