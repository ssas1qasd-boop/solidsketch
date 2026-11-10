package com.solidsketchapp.app

/**
 * A sketch left behind on its plane (web: S.kept {plane, lines}), step 6.5: its own record, so it can be tapped, lit,
 * brought back as the active sketch (web: activateKept) and moved with its plane. [sketch] is an SsSketch copy that
 * never changes (undo steps share it); [world] its lines as drawn, x, y, z per end (0.02 mm off the plane); [hidden]: hidden
 * in the Items list (not drawn, not tappable).
 */
class KeptSketch(val plane: SketchPlane, val sketch: Long, val world: FloatArray, val hidden: Boolean = false,
                 /** Step 7.2 (owner's M7 answer 5): keys of a kept sketch read from a .ss file that this app does not
                  *  use, as JSON text, written back as they were; null for one made here. */
                 val extra: String? = null) {
    /** Step 6.7 (web: { ...k, hidden }): the same sketch hidden or shown in the Items list, a new record. */
    fun withHidden(h: Boolean) = KeptSketch(plane, sketch, world, h, extra)
}
