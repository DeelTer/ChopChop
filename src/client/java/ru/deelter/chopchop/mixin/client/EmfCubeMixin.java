package ru.deelter.chopchop.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.deelter.chopchop.client.render.GoreRender;

/**
 * Entity Model Features (the models of Fresh Animations and other packs) draws the cubes of its own parts with a
 * {@code compile} of its own, past {@link CubeMixin}: wounds go there too. Without the mod this is not applied.
 */
@Pseudo
@Mixin(targets = "traben.entity_model_features.models.parts.EMFModelPartCustom$EMFCube")
public abstract class EmfCubeMixin {
	@Inject(method = "compile", at = @At("HEAD"), cancellable = true, require = 0)
	private void chopchop$compile(PoseStack.Pose pose, VertexConsumer builder, int lightCoords, int overlayCoords, int color, CallbackInfo ci) {
		if (GoreRender.active() && GoreRender.compile((ModelPart.Cube) (Object) this, pose, builder, lightCoords, overlayCoords, color)) {
			ci.cancel();
		}
	}
}
