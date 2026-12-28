package dev.tilemap.roads

private const val PAGE = 128

/**
 * Immutable, ordered road snapshots for a stream of single replacements.
 * Pass these directly to [rememberRoads]. Ordinary lists remain supported.
 * Keep items immutable and selectors stable. An update shares all unchanged pages.
 *
 * @param T The application's road model.
 */
class RoadItems<T : Any> private constructor(
    private val pages: List<List<T>>, override val size: Int,
    internal val parent: Any?, internal val change: Int
) : AbstractList<T>(), RandomAccess {
    // Tokens identify one direct predecessor without keeping an edit history alive.
    internal val version = Any()

    /**
     * Copies the input references. Create the first snapshot once per dataset.
     * @param items Road models in declaration order.
     */
    constructor(items: List<T>) : this(items.chunked(PAGE), items.size, null, -1)

    /** Return the road at zero-based [index] in this snapshot. */
    override fun get(index: Int): T {
        if (index !in indices) throw IndexOutOfBoundsException("Road index $index, size $size")
        return pages[index / PAGE][index % PAGE]
    }

    /**
     * Returns a new snapshot. Unchanged IDs let [rememberRoads] reuse its key lookup.
     * @param index Position of the road in this list.
     * @param item Replacement model, including its new path if it moved.
     */
    fun updated(index: Int, item: T): RoadItems<T> {
        if (get(index) === item) return this
        val page = index / PAGE
        val next = ArrayList(pages)
        next[page] = ArrayList(pages[page]).apply { set(index % PAGE, item) }
        return RoadItems(next, size, version, index)
    }

    /** Compare the ordered road models with [other] using list equality. */
    override fun equals(other: Any?): Boolean = when {
        other === this -> true
        other !is RoadItems<*> -> super.equals(other)
        size != other.size -> false
        parent === other.version -> this[change] == other[change]
        version === other.parent -> this[other.change] == other[other.change]
        else -> pages == other.pages
    }

    /** Return the standard ordered list hash for this snapshot. */
    override fun hashCode(): Int = super.hashCode()
}
