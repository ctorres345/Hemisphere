package io.github.ctorres345.hemisphere.core.archive

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneOffset

/**
 * A disc image with [items] in it, with Rock Ridge names. A file is written in as many parts as [partSize] asks for,
 * and [extraOf] gives the bytes behind the record of an item in place of its Rock Ridge fields.
 */
internal fun isoOf(
    items: List<Item>,
    partSize: Int = Int.MAX_VALUE,
    extraOf: (Item) -> ByteArray? = { null },
): ByteArray = TestIso(items, partSize, extraOf).written()

private const val SECTOR = 2048
private const val FIRST_FOLDER = 18

private class TestIso(
    items: List<Item>,
    private val partSize: Int,
    private val extraOf: (Item) -> ByteArray?,
) {
    private class Node(
        val item: Item,
        var isFolder: Boolean = false,
    ) {
        val children = LinkedHashMap<String, Node>()
        var sector = 0
        var size = 0
    }

    private val top = Node(Item(""), isFolder = true)
    private val image = mutableMapOf<Int, ByteArray>()
    private var next = FIRST_FOLDER

    init {
        for (item in items) {
            // A path that leads out is a name with slashes in it: a disc's own folders cannot lead out.
            val names = if (".." in item.path) listOf(item.path) else item.path.split('/').filter { it.isNotEmpty() }
            val folder =
                names.dropLast(1).fold(top) { at, name ->
                    at.children.getOrPut(name) { Node(Item(name)) }.also { it.isFolder = true }
                }
            val node = folder.children.getOrPut(names.last()) { Node(item) }
            if (item.path.endsWith('/')) node.isFolder = true
        }
    }

    fun written(): ByteArray {
        place(top)
        write(top, top)
        val main = ByteBuffer.allocate(SECTOR).order(ByteOrder.LITTLE_ENDIAN)
        main.put(0, 1).putShort(128, SECTOR.toShort())
        "CD001".forEachIndexed { at, letter -> main.put(1 + at, letter.code.toByte()) }
        main.position(156)
        main.put(record(byteArrayOf(0), top.sector, top.size, flags = FOLDER))
        image[16] = main.array()
        image[17] =
            main
                .array()
                .copyOf(6)
                .copyOf(SECTOR)
                .also { it[0] = -1 }
        return ByteArray(next * SECTOR).also { all ->
            image.forEach { (sector, bytes) -> bytes.copyInto(all, sector * SECTOR) }
        }
    }

    private fun taken(bytes: Int): Int = next.also { next += (bytes + SECTOR - 1) / SECTOR }

    /** Every folder first, with room for its records. */
    private fun place(folder: Node) {
        folder.size = SECTOR * (1 + folder.children.size / 4)
        folder.sector = taken(folder.size)
        folder.children.values
            .filter { it.isFolder }
            .forEach(::place)
    }

    private fun write(
        folder: Node,
        parent: Node,
    ) {
        val records = mutableListOf<ByteArray>()
        val marked = field("SP", byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0))
        records += record(byteArrayOf(0), folder.sector, folder.size, FOLDER, marked)
        records += record(byteArrayOf(1), parent.sector, parent.size, FOLDER)
        folder.children.entries.forEachIndexed { index, (name, node) ->
            val plain = "F$index".toByteArray()
            val extra = extraOf(node.item) ?: fieldsOf(name, node.item)
            if (node.isFolder) {
                records += record(plain, node.sector, node.size, FOLDER, extra)
                write(node, folder)
            } else {
                records += recordsOf(node.item.bytes, plain, extra)
            }
        }
        inSectors(records).forEachIndexed { at, bytes -> image[folder.sector + at] = bytes }
    }

    private fun recordsOf(
        file: ByteArray,
        plain: ByteArray,
        extra: ByteArray,
    ): List<ByteArray> {
        val parts =
            List((file.size + partSize - 1L).div(partSize).toInt().coerceAtLeast(1)) { at ->
                file.copyOfRange(at * partSize, minOf((at + 1L) * partSize, file.size.toLong()).toInt())
            }
        return parts.mapIndexed { at, part ->
            val sector = taken(part.size)
            image[sector] = part
            record(plain, sector, part.size, if (at < parts.lastIndex) GOES_ON else 0, extra)
        }
    }

    private fun inSectors(records: List<ByteArray>): List<ByteArray> {
        val sectors = mutableListOf(ByteArrayOutputStream())
        for (record in records) {
            if (sectors.last().size() + record.size > SECTOR) sectors += ByteArrayOutputStream()
            sectors.last().write(record)
        }
        return sectors.map { it.toByteArray() }
    }

    /** The name in pieces, elsewhere than in the record: a record has no room for a long one. */
    private fun fieldsOf(
        name: String,
        item: Item,
    ): ByteArray {
        val pieces = name.toByteArray().asList().chunked(200)
        val named =
            pieces
                .mapIndexed { at, piece -> field("NM", byteArrayOf(if (at < pieces.lastIndex) 1 else 0) + piece) }
                .fold(ByteArray(0), ByteArray::plus)
        val fields = if (item.target == null) named else named + field("SL", byteArrayOf(0, 0, 0))
        val sector = taken(fields.size)
        image[sector] = fields
        return field("CE", both(sector) + both(0) + both(fields.size))
    }

    private fun field(
        kind: String,
        bytes: ByteArray,
    ) = kind.toByteArray() + byteArrayOf((bytes.size + 4).toByte(), 1) + bytes

    /** A number written twice, with its lowest and with its highest byte first. */
    private fun both(number: Int): ByteArray =
        ByteBuffer
            .allocate(8)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(number)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(number)
            .array()

    private fun record(
        name: ByteArray,
        sector: Int,
        size: Int,
        flags: Int,
        extra: ByteArray = ByteArray(0),
    ): ByteArray {
        val time = Instant.ofEpochMilli(TIME).atOffset(ZoneOffset.UTC)
        val date = listOf(time.year - 1900, time.monthValue, time.dayOfMonth, time.hour, time.minute, time.second, 0)
        val numbers = date + listOf(flags, 0, 0, 1, 0, 0, 1, name.size)
        val head = byteArrayOf(0, 0) + both(sector) + both(size) + numbers.map { it.toByte() } + name
        return (head.even() + extra).even().also { it[0] = it.size.toByte() }
    }

    private fun ByteArray.even() = if (size % 2 == 0) this else this + 0

    private companion object {
        const val FOLDER = 0x02
        const val GOES_ON = 0x80
    }
}
