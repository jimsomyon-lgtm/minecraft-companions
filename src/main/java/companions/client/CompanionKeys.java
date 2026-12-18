package companions.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;

public final class CompanionKeys implements ClientModInitializer {
    private static boolean hidden;
    public static boolean hidden() { return hidden; }

    @Override public void onInitializeClient() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            companions.Reaction.TYPE, (packet, context) -> {
                var world = context.client().level;
                if (world != null && world.getEntity(packet.actor()) instanceof net.minecraft.world.entity.animal.allay.Allay a)
                    CompanionRenderData.react(a, packet.worried());
            });
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            companions.WorkReport.TYPE, (packet, context) -> ClientWorkReports.accept(packet));
        var orders = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.companions.orders", InputConstants.KEY_V, KeyMapping.Category.MISC));
        var bag = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.companions.bag", InputConstants.KEY_B, KeyMapping.Category.MISC));
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen)
                    || !"companions.bag".equals(screen.getTitle().getStyle().getInsertion())) return;
            net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((current, key) -> {
                if (!bag.matches(key)) return true;
                if (!key.repeat()) current.onClose();
                return false;
            });
        });
        var names = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.companions.names", InputConstants.KEY_J, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (orders.consumeClick()) {
                if(client.player!=null && client.gui.screen()==null) OrderScreen.open(client,orders);
            }
            while (bag.consumeClick()) {
                if (client.player!=null && client.gui.screen()==null)
                    client.player.connection.sendCommand("companions bag");
            }
            while (names.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) hidden = !hidden;
            }
        });
    }
}


