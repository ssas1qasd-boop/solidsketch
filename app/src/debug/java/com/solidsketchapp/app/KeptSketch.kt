package com.solidsketchapp.app

/**
 * A sketch left behind on its plane (web: S.kept {plane, lines}), step 6.5: its own record, so it can be tapped, lit,
 * brought back as the active sketch (web: activateKept) and moved with its plane. [sketch] is an SsSketch copy that
 * never changes (undo steps share it); [world] its lines as drawn, x, y, z per end (0.02 mm off the plane).
 */
class KeptSketch(val plane: SketchPlane, val sketch: Long, val world: FloatArray)
