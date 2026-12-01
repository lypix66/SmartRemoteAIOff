package com.lypix66.smartremoteai.protocol

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Minimal protobuf (proto3 wire format) encoder/decoder.
 * The Android TV Remote v2 protocol only needs varints and length-delimited fields.
 */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(tag: Int, value: Long): ProtoWriter = apply {
        writeVarint(out, tag.toLong() shl 3)
        writeVarint(out, value)
    }

    fun int(tag: Int, value: Int): ProtoWriter = int(tag, value.toLong())

    fun bool(tag: Int, value: Boolean): ProtoWriter = int(tag, if (value) 1L else 0L)

    fun bytes(tag: Int, value: ByteArray): ProtoWriter = apply {
        writeVarint(out, (tag.toLong() shl 3) or 2L)
        writeVarint(out, value.size.toLong())
        out.write(value)
    }

    fun string(tag: Int, value: String): ProtoWriter = bytes(tag, value.toByteArray(Charsets.UTF_8))

    fun message(tag: Int, build: ProtoWriter.() -> Unit): ProtoWriter = bytes(tag, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

class ProtoMessage private constructor(private val varints: Map<Int, List<Long>>, private val blobs: Map<Int, List<ByteArray>>) {
    fun has(tag: Int): Boolean = varints.containsKey(tag) || blobs.containsKey(tag)
    fun long(tag: Int): Long = varints[tag]?.firstOrNull() ?: 0L
    fun int(tag: Int): Int = long(tag).toInt()
    fun bool(tag: Int): Boolean = long(tag) != 0L
    fun bytes(tag: Int): ByteArray? = blobs[tag]?.firstOrNull()
    fun string(tag: Int): String? = bytes(tag)?.toString(Charsets.UTF_8)
    fun message(tag: Int): ProtoMessage? = bytes(tag)?.let { parse(it) }
    fun messages(tag: Int): List<ProtoMessage> = blobs[tag].orEmpty().map { parse(it) }

    companion object {
        fun parse(data: ByteArray): ProtoMessage {
            val varints = LinkedHashMap<Int, MutableList<Long>>()
            val blobs = LinkedHashMap<Int, MutableList<ByteArray>>()
            var offset = 0
            while (offset < data.size) {
                val (key, afterKey) = readVarint(data, offset)
                offset = afterKey
                val tag = (key ushr 3).toInt()
                require(tag > 0) { "Champ protobuf invalide" }
                when ((key and 7).toInt()) {
                    0 -> {
                        val (value, next) = readVarint(data, offset)
                        offset = next
                        varints.getOrPut(tag) { ArrayList() }.add(value)
                    }
                    1 -> { require(offset + 8 <= data.size) { "Protobuf tronqué" }; offset += 8 }
                    2 -> {
                        val (len, next) = readVarint(data, offset)
                        offset = next
                        val size = len.toInt()
                        require(size >= 0 && offset + size <= data.size) { "Protobuf tronqué" }
                        blobs.getOrPut(tag) { ArrayList() }.add(data.copyOfRange(offset, offset + size))
                        offset += size
                    }
                    5 -> { require(offset + 4 <= data.size) { "Protobuf tronqué" }; offset += 4 }
                    else -> throw IllegalArgumentException("Type protobuf non pris en charge")
                }
            }
            return ProtoMessage(varints, blobs)
        }
    }
}

fun writeVarint(out: OutputStream, raw: Long) {
    var value = raw
    while ((value and -128L) != 0L) {
        out.write(((value and 127L) or 128L).toInt())
        value = value ushr 7
    }
    out.write(value.toInt())
}

fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
    var offset = start
    var shift = 0
    var result = 0L
    while (shift < 64) {
        require(offset < data.size) { "Protobuf tronqué" }
        val byte = data[offset++].toInt() and 255
        result = result or ((byte and 127).toLong() shl shift)
        if (byte and 128 == 0) return result to offset
        shift += 7
    }
    throw IllegalArgumentException("Varint invalide")
}

private fun readVarint(input: InputStream): Long {
    var shift = 0
    var result = 0L
    while (shift < 64) {
        val byte = input.read()
        if (byte < 0) throw EOFException("Connexion fermée par la TV")
        result = result or ((byte and 127).toLong() shl shift)
        if (byte and 128 == 0) return result
        shift += 7
    }
    throw IllegalStateException("Préfixe de message invalide")
}

/** Reads one varint-length-prefixed message. */
fun readDelimited(input: InputStream): ByteArray {
    val size = readVarint(input)
    require(size in 0L..1_048_576L) { "Taille de message invalide" }
    val result = ByteArray(size.toInt())
    var offset = 0
    while (offset < result.size) {
        val count = input.read(result, offset, result.size - offset)
        if (count < 0) throw EOFException("Message tronqué")
        offset += count
    }
    return result
}

fun writeDelimited(output: OutputStream, message: ByteArray) {
    val buffer = ByteArrayOutputStream(message.size + 5)
    writeVarint(buffer, message.size.toLong())
    buffer.write(message)
    output.write(buffer.toByteArray())
    output.flush()
}
