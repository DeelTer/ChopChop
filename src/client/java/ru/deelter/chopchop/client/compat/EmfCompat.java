package ru.deelter.chopchop.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.Entity;
import ru.deelter.chopchop.ChopChop;
import ru.deelter.chopchop.client.Corpses;

import java.util.function.Function;

/**
 * Entity Model Features plays the animations of a resource pack (Fresh Animations) on every model it draws, a dead
 * body too: it would breathe and look about as it lies. Its animations are paused for the bodies {@link Corpses}
 * keeps, through its own API ({@code EMFAnimationApi.registerPauseCondition}), by reflection: no compile time
 * dependency.
 */
public final class EmfCompat {
	private EmfCompat() {
	}

	public static void init() {
		if (!FabricLoader.getInstance().isModLoaded("entity_model_features")) return;
		try {
			Class<?> api = Class.forName("traben.entity_model_features.EMFAnimationApi");
			Function<Object, Boolean> paused = entity -> entity instanceof Entity e && Corpses.get(e.getId()) != null;
			api.getMethod("registerPauseCondition", Function.class).invoke(null, paused);
		} catch (Throwable e) {
			ChopChop.LOG.warn("Can't pause Entity Model Features animations of dead bodies: {}", e.toString());
		}
	}
}
