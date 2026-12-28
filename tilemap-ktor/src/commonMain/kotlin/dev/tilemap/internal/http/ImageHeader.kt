package dev.tilemap.internal.http

private fun ByteArray.u8(i: Int) = this[i].toInt() and 255
private fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
private fun ByteArray.i32(i: Int) = (u16(i) shl 16) or u16(i + 2)
private val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

/** Check dimensions before the bitmap decoder can allocate a surface. This is not a full decode. */
internal fun ByteArray.isTileImage(side: Int): Boolean {
    if (size < 4) return false
    if (u16(0) != 0xffd8) {
        return size >= 33 && png.indices.all { this[it] == png[it] } &&
            i32(8) == 13 && i32(12) == 0x49484452 && i32(16) == side && i32(20) == side
    }
    // JPEG APP/EXIF segments can contain marker-like bytes. Walk segment boundaries.
    var i = 2
    while (i < size) {
        if (u8(i++) != 0xff) return false
        while (i < size && u8(i) == 0xff) i++
        if (i >= size) return false
        val marker = u8(i++)
        if (marker == 0xda || marker == 0xd9 || marker == 0 || marker == 0xd8) return false
        if (marker in 0xd0..0xd7 || marker == 1) continue
        if (size - i < 2) return false
        val length = u16(i)
        if (length < 2 || length > size - i) return false
        if (marker in 0xc0..0xcf && marker != 0xc4 && marker != 0xc8 && marker != 0xcc) {
            return length >= 11 && length == 8 + 3 * u8(i + 7) &&
                u16(i + 3) == side && u16(i + 5) == side
        }
        i += length
    }
    return false
}
