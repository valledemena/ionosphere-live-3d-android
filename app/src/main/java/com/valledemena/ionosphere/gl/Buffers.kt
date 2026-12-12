package com.valledemena.ionosphere.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/**
 * Copias directas a FloatBuffer/ShortBuffer en el orden nativo del dispositivo.
 * B2 de la revision: la misma extension estaba duplicada en 13 ficheros.
 */
internal fun FloatArray.toFloatBuffer(): FloatBuffer =
    ByteBuffer.allocateDirect(size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(this)
        .also { it.position(0) }

internal fun ShortArray.toShortBuffer(): ShortBuffer =
    ByteBuffer.allocateDirect(size * 2)
        .order(ByteOrder.nativeOrder())
        .asShortBuffer()
        .put(this)
        .also { it.position(0) }
