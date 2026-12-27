package dev.owlking;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import net.minecraft.util.registry.Registry;

public class OwlKing implements ModInitializer {
    public static final Identifier CAST = new Identifier("owlking", "cast");
    public static final Identifier CONFIG = new Identifier("owlking", "config");
    public static final Identifier FX = new Identifier("owlking", "fx");
    public static final Item SKULL = new ArmorItem(ArmorMaterials.NETHERITE, EquipmentSlot.HEAD,
        new Item.Settings().group(ItemGroup.COMBAT).rarity(Rarity.EPIC).fireproof());

    public static final Item HEART = new ArmorItem(ArmorMaterials.NETHERITE, EquipmentSlot.CHEST,
        new Item.Settings().group(ItemGroup.COMBAT).rarity(Rarity.EPIC).fireproof());

    /** The heart only works together with the skull. */
    public static boolean hasHeart(PlayerEntity player) {
        return player.getEquippedStack(EquipmentSlot.HEAD).isOf(SKULL)
            && player.getEquippedStack(EquipmentSlot.CHEST).isOf(HEART);
    }

    /** Powers work while the skull is worn and the main hand is empty. */
    public static boolean hasPower(PlayerEntity player) {
        return player.getEquippedStack(EquipmentSlot.HEAD).isOf(SKULL) && player.getMainHandStack().isEmpty();
    }

    @Override
    public void onInitialize() {
        Registry.register(Registry.ITEM, new Identifier("owlking", "skull"), SKULL);
        Registry.register(Registry.ITEM, new Identifier("owlking", "heart"), HEART);
        AttackBlockCallback.EVENT.register((player, world, hand, pos, side) ->
            hasPower(player) ? ActionResult.FAIL : ActionResult.PASS);
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) ->
            hasPower(player) ? ActionResult.FAIL : ActionResult.PASS);
        ServerPlayNetworking.registerGlobalReceiver(CAST, (server, player, handler, buf, sender) -> {
            int skill = buf.readInt();
            server.execute(() -> Powers.cast(player, skill));
        });
        ServerPlayerEvents.ALLOW_DEATH.register((player, source, amount) -> Powers.allowDeath(player, source));
        ServerPlayNetworking.registerGlobalReceiver(CONFIG, (server, player, handler, buf, sender) -> {
            float damage = buf.readFloat(), cooldown = buf.readFloat();
            server.execute(() -> {
                if (!player.hasPermissionLevel(2) && server.isDedicated()) return;
                if (damage >= 0.1f && damage <= 100) Powers.damageScale = damage;
                if (cooldown >= 0.1f && cooldown <= 10) Powers.cooldownScale = cooldown;
            });
        });
        ServerTickEvents.END_SERVER_TICK.register(Powers::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Powers.stop());
    }
}
