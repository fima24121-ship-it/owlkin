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
import net.minecraft.client.gui.DrawableHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.Vec3d;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.text.LiteralText;
import org.lwjgl.glfw.GLFW;

public class OwlKingClient implements ClientModInitializer {
    private int held;
    private boolean gridDown, worldDown, useDown;

    @Override
    public void onInitializeClient() {
        KeyBinding grid = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.owlking.grid",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.owlking"));
        KeyBinding worldCut = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.owlking.world",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "category.owlking"));
        ArmorRenderer.register(new SkullRenderer(), OwlKing.SKULL);
        ArmorRenderer.register(new HeartRenderer(), OwlKing.HEART);
        WorldRenderEvents.AFTER_ENTITIES.register(Effects::render);

        ClientPlayNetworking.registerGlobalReceiver(OwlKing.FX, (client, handler, buf, sender) -> {
            PacketByteBuf copy = PacketByteBufs.copy(buf);
            client.execute(() -> Effects.receive(copy));
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Effects.tick(client);
            // Keys are read directly, so another binding on the same key cannot swallow them.
            boolean g = pressed(client, grid), h = pressed(client, worldCut);
            boolean gNow = g && !gridDown, hNow = h && !worldDown;
            gridDown = g;
            worldDown = h;
            if (client.player == null || client.currentScreen != null) {
                held = 0;
                return;
            }
            if (!OwlKing.hasPower(client.player)) {
                if ((gNow || hNow) && client.player.getEquippedStack(EquipmentSlot.HEAD).isOf(OwlKing.SKULL)) {
                    client.player.sendMessage(new LiteralText("Убери предмет из правой руки"), true);
                }
                held = 0;
                return;
            }
            boolean use = client.options.useKey.isPressed();
            if (use && !useDown && client.player.isSneaking() && OwlKing.hasHeart(client.player)) cast(Powers.HOLE);
            useDown = use;
            if (gNow) cast(Powers.GRID);
            if (hNow) cast(Powers.WORLD);
            if (client.options.attackKey.isPressed()) {
                // Click for one slash, hold to keep throwing. Shift + click opens the domain.
                if (held == 0 && client.player.isSneaking()) cast(Powers.DOMAIN);
                else if (held % 4 == 0 && !client.player.isSneaking()) cast(Powers.SLASH);
                held++;
            } else held = 0;
        });

        HudRenderCallback.EVENT.register((matrices, tickDelta) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.player == null) return;
            int w = client.getWindow().getScaledWidth(), h = client.getWindow().getScaledHeight();
            Vec3d pos = client.player.getPos();
            if (Effects.domainTicks > 0 && pos.squaredDistanceTo(Effects.domain) < 1600) {
                DrawableHelper.fill(matrices, 0, 0, w, h, 0x66000000); // slight blinding
            }
            HeartFx.hud(client, matrices, w, h);
            if (Effects.sceneTicks > 0) {
                Cutscene.draw(client, matrices, w, h);
                return;
            }
            if (!OwlKing.hasPower(client.player)) return;
            for (int i = 0; i < 10; i++) {
                int x = w / 2 - 50 + i * 10;
                DrawableHelper.fill(matrices, x, h - 62, x + 8, h - 58, i < Effects.charges ? 0xFFD11A2A : 0x66000000);
            }
            String text = "Shift+ЛКМ: " + (Effects.domainCd > 0 ? Effects.domainCd + "с" : "✔")
                + "   G: " + (Effects.gridCd > 0 ? Effects.gridCd + "с" : "✔")
                + "   H: " + (Effects.worldCd > 0 ? Effects.worldCd + "с" : Effects.charges == 10 ? "✔" : "10/10");
            client.textRenderer.drawWithShadow(matrices, text, w / 2f - client.textRenderer.getWidth(text) / 2f, h - 74, 0xFFFFFF);
        });
    }

    private static boolean pressed(MinecraftClient client, KeyBinding binding) {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(binding);
        return key.getCategory() == InputUtil.Type.KEYSYM && key.getCode() > 0
            && InputUtil.isKeyPressed(client.getWindow().getHandle(), key.getCode());
    }

    private static void cast(int skill) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeInt(skill);
        ClientPlayNetworking.send(OwlKing.CAST, buf);
    }
}
