package ru.deelter.chopchop.client.render;

import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import ru.deelter.chopchop.mixin.client.ModelPartAccessor;

import java.util.*;

/**
 * Which model part each cube of a model belongs to, by name, and the chain of parts from the root to it. Built
 * once per model instance; models live as long as their renderer.
 * <p>
 * Names are all a profile knows of a model: the renderer adapter of a profile is the set of names its parts and
 * overlays use. A model without any of them is simply not touched.
 */
public final class Bindings {
	private static final Map<ModelPart.Cube, Binding> CUBES = new WeakHashMap<>();
	private static final Map<Model<?>, Map<String, List<ModelPart>>> PATHS = new WeakHashMap<>();
	private static final Map<Model<?>, Integer> SHAPES = new WeakHashMap<>();

	/**
	 * Which cube and child lists the parts have: changes when a part gets other cubes or children.
	 */
	private static int shape(ModelPart part) {
		ModelPartAccessor a = (ModelPartAccessor) (Object) part;
		int h = System.identityHashCode(a.chopchop$cubes()) * 31 + System.identityHashCode(a.chopchop$children());
		for (ModelPart child : a.chopchop$children().values()) h = h * 31 + shape(child);
		return h;
	}

	/**
	 * @param name   name of the model part the cube is in
	 * @param single the part has just this one cube: voxels map onto the cube itself, not the profile box
	 * @param first  the first cube of its part: gore of the part is drawn with it
	 * @param above  names of the parts above it, nearest first: a part a resource pack added (Fresh Animations
	 *               moves the head into a part of its own under the hat) belongs to the nearest one a profile knows
	 */
	public record Binding(String name, boolean single, boolean first, List<String> above, List<ModelPart> chain, boolean inherited,
						  org.joml.Matrix4f toAncestor) {
		public Binding(String name, boolean single, boolean first) {
			this(name, single, first, List.of(), List.of(), false, null);
		}

		/**
		 * The same cubes as part of an ancestor: they map onto the box of the ancestor's part, never onto themselves.
		 *
		 * @param depth how far up the ancestor is: 1 the parent
		 */
		Binding inherited(String ancestor, int depth) {
			// from the cube's own part up to the ancestor, as the parts sit at rest (pixels): a resource pack moves the
			// cubes of a part it adds and the part itself so they sit where the cubes of the game did
			org.joml.Matrix4f m = new org.joml.Matrix4f();
			for (int i = chain.size() - depth; i < chain.size(); i++) {
				var pose = chain.get(i).getInitialPose();
				m.translate(pose.x(), pose.y(), pose.z()).rotateZYX(pose.zRot(), pose.yRot(), pose.xRot()).scale(pose.xScale(), pose.yScale(), pose.zScale());
			}
			return new Binding(ancestor, false, false, List.of(), List.of(), true, m);
		}
	}

	/**
	 * what the cubes of resource pack parts resolved to, for the profile they were resolved for
	 */
	private static final Map<ModelPart.Cube, Object[]> RESOLVED = new WeakHashMap<>();

	/**
	 * The binding of a cube under the part of a profile it belongs to: its own name, or else the nearest name above
	 * it that the profile knows (as {@link Binding#inherited}). Null when none.
	 */
	public static Binding resolve(ModelPart.Cube cube, ru.deelter.chopchop.core.profile.BodyProfile profile) {
		Binding binding = of(cube);
		if (binding == null) return null;
		if (profile.forModelPart(binding.name()) != null) return binding;
		Object[] known = RESOLVED.get(cube);
		if (known != null && known[0] == profile && known[1] == binding) return (Binding) known[2];
		Binding resolved = null;
		for (int i = 0; i < binding.above().size(); i++) {
			if (profile.forModelPart(binding.above().get(i)) != null) {
				resolved = binding.inherited(binding.above().get(i), i + 1);
				break;
			}
		}
		RESOLVED.put(cube, new Object[]{profile, binding, resolved});
		return resolved;
	}

	/**
	 * Parts under the given one, all the way down, with their own names, that the profile does not know: added by a
	 * resource pack, they go with it when it is cut off. Each with the chain from under the given part down to it.
	 */
	public static List<List<ModelPart>> unknownBelow(ModelPart part, ru.deelter.chopchop.core.profile.BodyProfile profile) {
		List<List<ModelPart>> found = new ArrayList<>();
		below(part, profile, new ArrayList<>(), found);
		return found;
	}

	private static void below(ModelPart part, ru.deelter.chopchop.core.profile.BodyProfile profile, List<ModelPart> chain,
							  List<List<ModelPart>> found) {
		for (Map.Entry<String, ModelPart> child : ((ModelPartAccessor) (Object) part).chopchop$children().entrySet()) {
			if (profile.forModelPart(child.getKey()) != null) continue;
			chain.add(child.getValue());
			found.add(List.copyOf(chain));
			below(child.getValue(), profile, chain, found);
			chain.removeLast();
		}
	}

	private Bindings() {
	}

	public static Binding of(ModelPart.Cube cube) {
		return CUBES.get(cube);
	}

	public static void ensure(Model<?> model) {
		// a resource pack's model (Entity Model Features) may swap its parts for a variant between draws: bound again
		int shape = shape(model.root());
		Integer known = SHAPES.get(model);
		if (known != null && known == shape && PATHS.containsKey(model)) return;
		SHAPES.put(model, shape);
		Map<String, List<ModelPart>> paths = new HashMap<>();
		walk(model.root(), "root", new ArrayList<>(), new ArrayList<>(), paths);
		PATHS.put(model, paths);
	}

	/**
	 * Parts from the root down to the named one, the root included: it has a pose of its own.
	 */
	public static List<ModelPart> path(Model<?> model, String name) {
		Map<String, List<ModelPart>> paths = PATHS.get(model);
		return paths == null ? null : paths.get(name);
	}

	private static void walk(ModelPart part, String name, List<ModelPart> chain, List<String> names, Map<String, List<ModelPart>> paths) {
		chain.add(part);
		paths.putIfAbsent(name, List.copyOf(chain));
		List<ModelPart.Cube> cubes = ((ModelPartAccessor) (Object) part).chopchop$cubes();
		List<String> above = List.copyOf(names.reversed());
		List<ModelPart> own = List.copyOf(chain);
		for (int i = 0; i < cubes.size(); i++) {
			CUBES.put(cubes.get(i), new Binding(name, cubes.size() == 1, i == 0, above, own, false, null));
		}
		names.add(name);
		for (Map.Entry<String, ModelPart> child : ((ModelPartAccessor) (Object) part).chopchop$children().entrySet()) {
			walk(child.getValue(), child.getKey(), chain, names, paths);
		}
		names.removeLast();
		chain.removeLast();
	}
}
