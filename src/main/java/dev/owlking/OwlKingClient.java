package dev.owlking;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.ArmorRenderer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.Vec3d;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.text.LiteralText;
import org.lwjgl.glfw.GLFW;

public class OwlKingClient implements ClientModInitializer {
    private int held;
    private boolean useDown;
    private final boolean[] keyDown = new boolean[4];
    // Fixed keys, read directly: a key binding on T would break the chat binding.
    private static final int[] KEYS = {GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_H, GLFW.GLFW_KEY_T, GLFW.GLFW_KEY_R};

    @Override
    public void onInitializeClient() {
        ArmorRenderer.register(new SkullRenderer(), OwlKing.SKULL);
        ArmorRenderer.register(new HeartRenderer(), OwlKing.HEART);
        WorldRenderEvents.AFTER_ENTITIES.register(Effects::render);
        OwlSettings.init();

        ClientPlayNetworking.registerGlobalReceiver(OwlKing.FX, (client, handler, buf, sender) -> {
            PacketByteBuf copy = PacketByteBufs.copy(buf);
            client.execute(() -> Effects.receive(copy));
        });

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            // With the skull on and an empty hand, T is a skill and does not open the chat ("/" still works).
            if (client.player != null && client.currentScreen == null && OwlKing.hasPower(client.player)) {
                while (client.options.chatKey.wasPressed()) { }
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Effects.tick(client);
            HeartFx.tick(client);
            boolean[] now = new boolean[4];
            for (int i = 0; i < 4; i++) {
                boolean down = InputUtil.isKeyPressed(client.getWindow().getHandle(), KEYS[i]);
                now[i] = down && !keyDown[i];
                keyDown[i] = down;
            }
            if (client.player == null || client.currentScreen != null || !OwlKing.hasPower(client.player)) {
                held = 0;
                return;
            }
            if (now[0]) { // G: territory. Shift + S + G: black hole.
                cast(client.player.isSneaking() && client.options.backKey.isPressed() ? Powers.HOLE : Powers.DOMAIN);
            }
            if (now[1]) cast(Powers.WORLD);
            if (now[2]) cast(Powers.GRID);
            if (now[3]) cast(Powers.BURST);
            boolean use = client.options.useKey.isPressed();
            if (use && !useDown && !client.player.isSneaking()) cast(Powers.INSTANT);
            useDown = use;
            if (client.options.attackKey.isPressed()) {
                if (held++ % 4 == 0) cast(Powers.SLASH);
            } else held = 0;
        });

        HudRenderCallback.EVENT.register((matrices, tickDelta) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player == null) return;
            int w = client.getWindow().getScaledWidth(), h = client.getWindow().getScaledHeight();
            HeartFx.delta = tickDelta;
            if (HeartFx.nova > 0) {
                HeartFx.flash(matrices, w, h);
                return;
            }
            HeartFx.hearts(client, matrices, w, h);
            HeartFx.hud(client, matrices, w, h);
            if (Effects.sceneTicks > 0) {
                Cutscene.draw(client, matrices, w, h);
                return;
            }
            if (OwlKing.hasPower(client.player)) HeartFx.panel(client, matrices, w, h);
        });
    }

    private static void cast(int skill) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(skill);
        ClientPlayNetworking.send(OwlKing.CAST, buf);
    }
}
