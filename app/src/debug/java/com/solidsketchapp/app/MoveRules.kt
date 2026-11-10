package com.solidsketchapp.app

/**
 * Move rules kept free of Android and the native core so the JVM unit tests check them (`app/src/testDebug`).
 */
object MoveRules {
    /**
     * Owner's m6.6g check (2026-11-10): the value a face move's label shows. A face move is worked out on a worker from
     * the body before the session; on a big body (a twist of thousands of degrees) a result takes a while, and the
     * finger goes on meanwhile. The label showed the finger's value while the body and its volume were still the last
     * result, made for an earlier value ("9.2 mm" next to the volume of a shorter push). Now a face move's label shows
     * the value of the result on screen: [good] (value, du, dv, raw of the last valid result) or nothing moved yet. Any
     * other move (drawn as it goes), or a face value refused as invalid (labelled "invalid"), shows [now].
     */
    fun applied(face: Boolean, invalid: Boolean, now: DoubleArray, good: DoubleArray?): DoubleArray =
        if (!face || invalid) now else DoubleArray(now.size) { good?.getOrNull(it) ?: 0.0 }
}
