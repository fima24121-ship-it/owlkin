package dev.owlking.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRenderer.class)
public interface ShaderInvoker {
    @Invoker("loadShader")
    void owlking$loadShader(Identifier id);
}
