package io.github.nandomango702.stpuzzlerelay

import android.content.Context
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** The state of one Loopy edge, as the player sets it. */
enum class LoopyEdgeState { LINE, UNSET, NO_LINE }

/**
 * A tile-by-tile model of a Loopy board, built from the engine's
 * own state export (loopy.c's android_state_export, reached
 * through GameEngine.androidStateExport) — the data layer of
 * Loopy's TalkBack virtual grid.
 *
 * Loopy is the first grid whose topology is not a rectangular
 * lattice: 18 grid types (squares, triangles, honeycombs,
 * Penrose kite/dart, hats, …), tiles of 3–14 edges, no rows or
 * columns. So unlike the cell models, everything here is derived
 * from the exported topology:
 *
 * - GEOMETRY is the export's game-coordinate geometry: each
 *   face's incentre and each edge's endpoints and midpoint,
 *   converted by the engine itself, so the model can never drift
 *   from the drawn board.
 * - SWIPE ORDER is a spatial reading order derived from the
 *   incentres (rough rows, top to bottom, left to right).
 * - EDGE NAMES are clock positions (Fernando's call, 2026-12-01):
 *   the direction from a tile's centre through an edge's
 *   midpoint, on the nearest clock hour.
 * - SHAPE NAMES come from edge count, convexity and grid type:
 *   a Penrose (kite/dart) 4-gon is a "kite" when convex and a
 *   "dart" when it has a reflex corner.
 * - CLUE STATUS is counted from the face's own LINE edges
 *   against its clue — the same arithmetic the engine's clue
 *   colouring does, derived here so the label can say how many
 *   lines are still needed.
 *
 * A malformed or incomplete export parses to null: the grid
 * stays silent rather than label a board it cannot prove (the
 * house no-guess principle).
 */
class LoopyGridModel private constructor(
    /** The engine's grid-type index (loopy.c's GRIDLIST order). */
    val gridType: Int,
    /** The board's tile size in game coordinates. */
    val tilesize: Int,
    val faces: List<Face>,
    val edges: List<Edge>,
    /** Face indices in swipe (reading) order. */
    val readingOrder: List<Int>,
) {

    class Edge(
        val index: Int,
        val state: LoopyEdgeState,
        /** The engine flags this edge as part of a mistake. */
        val error: Boolean,
        /** Adjacent face indices; -1 is the outside of the board. */
        val face1: Int,
        val face2: Int,
        val midX: Float,
        val midY: Float,
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
    )

    class Face(
        val index: Int,
        /** The printed clue, or -1 for no clue. */
        val clue: Int,
        val centerX: Float,
        val centerY: Float,
        /** This face's edges, in the engine's polygon order. */
        val edgeIndices: List<Int>,
        /** The face's corners, chained in polygon order (game coordinates). */
        val polygon: List<Pair<Float, Float>>,
        /** Polygon bounding box: left, top, right, bottom. */
        val bounds: FloatArray,
    )

    val faceCount: Int get() = faces.size

    private val positionByFace: IntArray =
        IntArray(faces.size).also { pos ->
            readingOrder.forEachIndexed { position, faceIndex -> pos[faceIndex] = position }
        }

    /** The face at a swipe position (virtual-view id). */
    fun faceAt(position: Int): Face = faces[readingOrder[position]]

    /** The swipe position of a face index. */
    fun positionOf(faceIndex: Int): Int = positionByFace[faceIndex]

    /**
     * True when every face speaks the same shape word. The
     * summary then drops shape names as redundant (Fernando,
     * 2026-12-05) and speaks them only on mixed tilings such
     * as Snub-Square or Penrose kite/dart.
     */
    private val uniformShape: Boolean by lazy {
        faces.map { shapeKey(it) }.distinct().size <= 1
    }

    /** The face across [edge] from [face], or null at the board's edge. */
    fun neighbour(face: Face, edge: Edge): Face? {
        val other = when (face.index) {
            edge.face1 -> edge.face2
            edge.face2 -> edge.face1
            else -> return null
        }
        return if (other >= 0) faces[other] else null
    }

    /**
     * The face's edges in spoken order: clockwise around the tile
     * starting from the topmost edge. The engine lists a face's
     * edges in polygon order; whether that order runs clockwise
     * on screen is read off the polygon's signed area (screen
     * coordinates are y-down, so a positive area winds clockwise).
     */
    fun edgesClockwise(face: Face): List<Edge> {
        val inOrder = face.edgeIndices.map { edges[it] }
        if (inOrder.size < 2) return inOrder
        var area2 = 0f
        val p = face.polygon
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % p.size]
            area2 += a.first * b.second - b.first * a.second
        }
        val clockwise = if (area2 >= 0) inOrder
            else listOf(inOrder.first()) + inOrder.drop(1).reversed()
        val start = clockwise.indices.minWithOrNull(
            compareBy({ clockwise[it].midY }, { clockwise[it].midX })
        ) ?: 0
        return clockwise.drop(start) + clockwise.take(start)
    }

    /** The clock hour (1–12) of a centre-out vector: 12 at the top. */
    private fun hourFor(dx: Float, dy: Float): Int {
        val turns = atan2(dx, -dy) / (2f * Math.PI.toFloat())
        val hour = ((turns * 12f).roundToInt() % 12 + 12) % 12
        return if (hour == 0) 12 else hour
    }

    /**
     * The clock hour (1–12) naming the direction from the face's
     * centre through [edge]'s midpoint: 12 at the top, 3 at the
     * right, each hour a 30° step.
     */
    fun clockHour(face: Face, edge: Edge): Int =
        hourFor(edge.midX - face.centerX, edge.midY - face.centerY)

    data class CornerName(val cornerIndex: Int, val hour: Int, val ordinal: Int)

    /**
     * Clock names for the face's corners, mirroring [clockNames]:
     * hours from the centre through each polygon point, with
     * ordinals disambiguating corners that share an hour,
     * assigned in clockwise order (the polygon's winding is read
     * off its signed area, as in [edgesClockwise]).
     */
    fun cornerNames(face: Face): List<CornerName> {
        val n = face.polygon.size
        if (n == 0) return emptyList()
        val p = face.polygon
        var area2 = 0f
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % n]
            area2 += a.first * b.second - b.first * a.second
        }
        val order = if (area2 >= 0) (0 until n).toList()
            else listOf(0) + (n - 1 downTo 1).toList()
        val hours = (0 until n).map { k ->
            hourFor(p[k].first - face.centerX, p[k].second - face.centerY)
        }
        val counts = hours.groupingBy { it }.eachCount()
        val seen = mutableMapOf<Int, Int>()
        val ordinals = IntArray(n)
        for (k in order) {
            val h = hours[k]
            ordinals[k] = if (counts[h]!! > 1) {
                val next = (seen[h] ?: 0) + 1
                seen[h] = next
                next
            } else 0
        }
        return (0 until n).map { k -> CornerName(k, hours[k], ordinals[k]) }
    }

    /**
     * Clock hours for the face's clockwise edge list, with
     * disambiguation: when two edges of one tile land on the same
     * hour, each entry's ordinal (1-based among that hour's edges,
     * in clockwise order) is set; a sole edge at its hour gets 0.
     */
    fun clockNames(face: Face): List<ClockName> {
        val ordered = edgesClockwise(face)
        val hours = ordered.map { clockHour(face, it) }
        val counts = hours.groupingBy { it }.eachCount()
        val seen = mutableMapOf<Int, Int>()
        return ordered.indices.map { i ->
            val h = hours[i]
            val ordinal = if (counts[h]!! > 1) {
                val n = (seen[h] ?: 0) + 1
                seen[h] = n
                n
            } else 0
            ClockName(ordered[i], h, ordinal)
        }
    }

    data class ClockName(val edge: Edge, val hour: Int, val ordinal: Int)

    /** A pure key for the tile's shape: "square", "kite", "n:13", … */
    fun shapeKey(face: Face): String = when {
        gridType == GRID_PENROSE_P2 -> if (isConvex(face)) "kite" else "dart"
        gridType == GRID_PENROSE_P3 -> "rhombus"
        gridType == GRID_KITE -> "kite"
        else -> when (face.edgeIndices.size) {
            3 -> "triangle"
            4 -> if (gridType == GRID_SQUARE) "square" else "quad"
            5 -> "pentagon"
            6 -> "hexagon"
            8 -> "octagon"
            else -> "n:${face.edgeIndices.size}"
        }
    }

    private fun isConvex(face: Face): Boolean {
        val p = face.polygon
        if (p.size < 4) return true
        var sign = 0
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % p.size]
            val c = p[(i + 2) % p.size]
            val cross = (b.first - a.first) * (c.second - b.second) -
                (b.second - a.second) * (c.first - b.first)
            val s = when {
                cross > 0f -> 1
                cross < 0f -> -1
                else -> 0
            }
            if (s != 0) {
                if (sign == 0) sign = s
                else if (s != sign) return false
            }
        }
        return true
    }

    enum class ClueStatus { NONE, SATISFIED, NEEDS, TOO_MANY }

    /** The face's clue status and, for NEEDS, how many lines are missing. */
    fun clueStatus(face: Face): Pair<ClueStatus, Int> {
        if (face.clue < 0) return ClueStatus.NONE to 0
        val yes = face.edgeIndices.count { edges[it].state == LoopyEdgeState.LINE }
        return when {
            yes == face.clue -> ClueStatus.SATISFIED to 0
            yes > face.clue -> ClueStatus.TOO_MANY to 0
            else -> ClueStatus.NEEDS to (face.clue - yes)
        }
    }

    /** How many of the face's edges are still unset (open). */
    fun openEdgeCount(face: Face): Int =
        face.edgeIndices.count { edges[it].state == LoopyEdgeState.UNSET }

    /**
     * How a NEEDS clue stands against its open edges — the
     * situations Fernando narrated in his 2026-12-01 solve:
     * FORCED ("this two only has two lines left, so these two
     * have to be it"), PLAIN (the either/or: needs fewer than
     * are open), SINGLE_OPEN (only one edge left but more than
     * one line needed — something is wrong elsewhere), DEAD
     * (lines still needed and no open edge left).
     */
    enum class NeedsKind { PLAIN, FORCED, SINGLE_OPEN, DEAD }

    /** The face's [NeedsKind], or null when its clue is not NEEDS. */
    fun needsKind(face: Face): NeedsKind? {
        val (status, missing) = clueStatus(face)
        if (status != ClueStatus.NEEDS) return null
        val open = openEdgeCount(face)
        return when {
            open == 0 -> NeedsKind.DEAD
            open == missing -> NeedsKind.FORCED
            open == 1 -> NeedsKind.SINGLE_OPEN
            else -> NeedsKind.PLAIN
        }
    }

    /** Per-dot (junction) tallies across the whole board. */
    private class DotStat(val lineCount: Int, val openEdges: List<Edge>)

    private val dots: Map<Pair<Float, Float>, DotStat> = run {
        val lines = mutableMapOf<Pair<Float, Float>, Int>()
        val opens = mutableMapOf<Pair<Float, Float>, MutableList<Edge>>()
        for (e in edges) {
            for (p in listOf(e.x1 to e.y1, e.x2 to e.y2)) {
                when (e.state) {
                    LoopyEdgeState.LINE -> lines[p] = (lines[p] ?: 0) + 1
                    LoopyEdgeState.UNSET -> opens.getOrPut(p) { mutableListOf() }.add(e)
                    LoopyEdgeState.NO_LINE -> Unit
                }
            }
        }
        (lines.keys + opens.keys).associateWith { p ->
            DotStat(lines[p] ?: 0, opens[p] ?: emptyList())
        }
    }

    /**
     * The state of one corner (junction) of a tile — Fernando's
     * solving runs on junctions: COMPLETE when two lines already
     * meet there ("a completed junction, so all the rest of the
     * lines in that junction can go"), LINE_END when one line
     * arrives and must continue, LINE_END_FORCED when only one
     * open edge remains for it to continue along, LINE_END_DEAD
     * when it has no way on. QUIET when no line touches it.
     */
    enum class CornerKind { QUIET, COMPLETE, LINE_END, LINE_END_FORCED, LINE_END_DEAD }

    class CornerState(
        val kind: CornerKind,
        /** The two edges of this face meeting at the corner. */
        val prevEdge: Edge,
        val edge: Edge,
        /** For LINE_END_FORCED: the one open edge at the junction. */
        val wayOn: Edge?,
    )

    /**
     * The face's corners in polygon order: corner k sits between
     * edges k-1 and k, at polygon point k.
     */
    fun cornerStates(face: Face): List<CornerState> {
        val n = face.edgeIndices.size
        return (0 until n).map { k ->
            val prev = edges[face.edgeIndices[(k + n - 1) % n]]
            val cur = edges[face.edgeIndices[k]]
            val stat = dots[face.polygon[k]]
            val kind = when {
                stat == null || stat.lineCount == 0 -> CornerKind.QUIET
                stat.lineCount >= 2 -> CornerKind.COMPLETE
                stat.openEdges.size == 1 -> CornerKind.LINE_END_FORCED
                stat.openEdges.isEmpty() -> CornerKind.LINE_END_DEAD
                else -> CornerKind.LINE_END
            }
            CornerState(
                kind, prev, cur,
                if (kind == CornerKind.LINE_END_FORCED) stat!!.openEdges.single()
                else null,
            )
        }
    }

    /** The virtual-view id (swipe position) at a game point, or null off-board. */
    fun virtualIdAt(gameX: Float, gameY: Float): Int? {
        for (face in faces) {
            if (pointInPolygon(gameX, gameY, face.polygon)) return positionOf(face.index)
        }
        val nearest = faces.minByOrNull {
            val dx = it.centerX - gameX
            val dy = it.centerY - gameY
            dx * dx + dy * dy
        } ?: return null
        val dx = nearest.centerX - gameX
        val dy = nearest.centerY - gameY
        val limit = tilesize * 0.75f
        return if (dx * dx + dy * dy <= limit * limit) positionOf(nearest.index) else null
    }

    private fun pointInPolygon(x: Float, y: Float, poly: List<Pair<Float, Float>>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val xi = poly[i].first
            val yi = poly[i].second
            val xj = poly[j].first
            val yj = poly[j].second
            if ((yi > y) != (yj > y) &&
                x < (xj - xi) * (y - yi) / (yj - yi) + xi
            ) inside = !inside
            j = i
        }
        return inside
    }

    // ---------------------------------------------------------------
    // Spoken text
    // ---------------------------------------------------------------

    private fun shapeWord(context: Context, face: Face): String {
        val key = shapeKey(face)
        return when {
            key.startsWith("n:") -> context.getString(
                R.string.tb_loopy_shape_nsided, key.drop(2).toInt(),
            )
            else -> context.getString(
                when (key) {
                    "square" -> R.string.tb_loopy_shape_square
                    "triangle" -> R.string.tb_loopy_shape_triangle
                    "hexagon" -> R.string.tb_loopy_shape_hexagon
                    "pentagon" -> R.string.tb_loopy_shape_pentagon
                    "octagon" -> R.string.tb_loopy_shape_octagon
                    "kite" -> R.string.tb_loopy_shape_kite
                    "dart" -> R.string.tb_loopy_shape_dart
                    "rhombus" -> R.string.tb_loopy_shape_rhombus
                    else -> R.string.tb_loopy_shape_quad
                }
            )
        }
    }

    private fun stateWord(context: Context, state: LoopyEdgeState): String =
        context.getString(
            when (state) {
                LoopyEdgeState.LINE -> R.string.tb_loopy_state_line
                LoopyEdgeState.NO_LINE -> R.string.tb_loopy_state_no_line
                LoopyEdgeState.UNSET -> R.string.tb_loopy_state_unset
            }
        )

    private fun ordinalWord(context: Context, ordinal: Int): String =
        context.getString(
            when (ordinal) {
                1 -> R.string.tb_loopy_ordinal_first
                2 -> R.string.tb_loopy_ordinal_second
                3 -> R.string.tb_loopy_ordinal_third
                else -> R.string.tb_loopy_ordinal_fourth
            }
        )

    /** "3 o'clock" / "first 3 o'clock" — the spoken name of one edge's direction. */
    private fun directionPhrase(context: Context, name: ClockName): String =
        directionPhrase(context, name.hour, name.ordinal)

    /** "3 o'clock" / "first 3 o'clock" from a raw hour and ordinal. */
    private fun directionPhrase(context: Context, hour: Int, ordinal: Int): String =
        if (ordinal > 0) {
            context.getString(
                R.string.tb_loopy_direction_ordinal,
                ordinalWord(context, ordinal), hour,
            )
        } else {
            context.getString(R.string.tb_loopy_direction, hour)
        }

    /** "3 o'clock line" / "first 3 o'clock line (mistake)" for one named edge. */
    private fun edgeEntry(context: Context, name: ClockName): String {
        val base = context.getString(
            R.string.tb_loopy_edge_entry,
            directionPhrase(context, name), stateWord(context, name.edge.state),
        )
        return if (name.edge.error) {
            context.getString(R.string.tb_loopy_edge_mistake, base)
        } else base
    }

    private fun statusText(context: Context, face: Face, short: Boolean): String? {
        val (status, missing) = clueStatus(face)
        return when (status) {
            ClueStatus.NONE -> null
            ClueStatus.SATISFIED -> context.getString(
                if (short) R.string.tb_loopy_status_short_satisfied
                else R.string.tb_loopy_status_satisfied
            )
            ClueStatus.TOO_MANY -> context.getString(
                if (short) R.string.tb_loopy_status_short_too_many
                else R.string.tb_loopy_status_too_many
            )
            ClueStatus.NEEDS -> if (short) {
                if (missing == 1) {
                    context.getString(R.string.tb_loopy_status_short_needs_one)
                } else {
                    context.getString(R.string.tb_loopy_status_short_needs, missing)
                }
            } else {
                // The long form carries the open-edge count — the
                // either/or and forced situations from Fernando's
                // narrated solve (2026-12-01).
                val open = openEdgeCount(face)
                when (needsKind(face)) {
                    NeedsKind.DEAD -> context.getString(
                        if (missing == 1) R.string.tb_loopy_status_needs_one_dead
                        else R.string.tb_loopy_status_needs_many_dead, missing,
                    )
                    NeedsKind.FORCED -> context.getString(
                        if (missing == 1) R.string.tb_loopy_status_needs_one_forced
                        else R.string.tb_loopy_status_needs_many_forced, missing,
                    )
                    NeedsKind.SINGLE_OPEN -> context.getString(
                        R.string.tb_loopy_status_needs_many_open_single, missing,
                    )
                    else -> if (missing == 1) {
                        context.getString(R.string.tb_loopy_status_needs_one_open, open)
                    } else {
                        context.getString(
                            R.string.tb_loopy_status_needs_many_open, missing, open,
                        )
                    }
                }
            }
        }
    }

    /** The TalkBack label for the tile at [position]. */
    fun label(context: Context, position: Int): String {
        val face = faceAt(position)
        val shape = shapeWord(context, face)
        // Every tile carries its stable reading-order number
        // first (Fernando, 2026-12-04): tiles are sorted
        // top-to-bottom, left-to-right, so the number is a
        // spatial anchor a player can build a mental map on,
        // on irregular tilings (Penrose, Cairo) as much as on
        // squares.
        val sb = StringBuilder(
            context.getString(R.string.tb_loopy_tile_ref, position + 1)
        ).append(", ").append(
            if (face.clue >= 0) {
                context.getString(R.string.tb_loopy_label_clue, shape, face.clue)
            } else {
                context.getString(R.string.tb_loopy_label_no_clue, shape)
            }
        )
        statusText(context, face, short = false)?.let {
            sb.append(' ').append(it).append('.')
        }
        val names = clockNames(face)
        // Only set edges are named (Fernando, 2026-12-04): an
        // unset edge is the default the player can infer, so
        // listing every edge buries the ones that carry
        // information. The full per-edge picture stays in the
        // cycle actions and the summary.
        val setNames = names.filter {
            it.edge.state != LoopyEdgeState.UNSET || it.edge.error
        }
        if (setNames.isEmpty()) {
            sb.append(' ').append(context.getString(R.string.tb_loopy_edges_all_unset)).append('.')
        } else {
            sb.append(' ').append(context.getString(R.string.tb_loopy_edges_prefix))
                .append(": ")
                .append(setNames.joinToString(", ") { edgeEntry(context, it) })
                .append('.')
        }
        return sb.toString()
    }

    /** The custom-action label for cycling one of the face's edges. */
    fun cycleActionLabel(context: Context, name: ClockName): String =
        context.getString(
            R.string.tb_loopy_cycle_action,
            directionPhrase(context, name), stateWord(context, name.edge.state),
        )

    /**
     * The double-tap summary for the tile at [position]
     * (Fernando's call, 2026-12-01): what lies across each edge —
     * the neighbouring tile's shape, clue and clue status, or the
     * outside of the board.
     */
    /**
     * The vertex status at both endpoints of one edge of the
     * tile at [position], spoken after that edge is cycled
     * (Fernando, 2026-12-05): each endpoint named by its corner
     * direction, with its junction state in the corner
     * vocabulary — complete, line end (with its way on when
     * forced), or no lines yet. The endpoints of polygon-order
     * edge p are corners p and p+1: corner k sits between edges
     * k−1 and k.
     */
    fun edgeEndpointReport(
        context: Context,
        position: Int,
        edgeIndex: Int,
    ): String? {
        val face = faceAt(position)
        val n = face.edgeIndices.size
        val p = face.edgeIndices.indexOf(edgeIndex)
        if (p < 0 || n == 0) return null
        val states = cornerStates(face)
        val byCorner = cornerNames(face).associateBy { it.cornerIndex }
        val edgeNames = clockNames(face).associateBy { it.edge.index }
        val parts = listOf(p, (p + 1) % n).map { k ->
            val st = states[k]
            val nm = byCorner[k] ?: return null
            val status = when (st.kind) {
                CornerKind.QUIET ->
                    context.getString(R.string.tb_loopy_vertex_quiet)
                CornerKind.COMPLETE ->
                    context.getString(R.string.tb_loopy_vertex_complete)
                CornerKind.LINE_END ->
                    context.getString(R.string.tb_loopy_vertex_line_end)
                CornerKind.LINE_END_DEAD ->
                    context.getString(R.string.tb_loopy_vertex_line_end_dead)
                CornerKind.LINE_END_FORCED -> {
                    val wayName = st.wayOn?.let { edgeNames[it.index] }
                    if (wayName != null) {
                        context.getString(
                            R.string.tb_loopy_vertex_line_end_forced,
                            directionPhrase(context, wayName),
                        )
                    } else {
                        context.getString(R.string.tb_loopy_vertex_line_end)
                    }
                }
            }
            context.getString(
                R.string.tb_loopy_endpoint,
                directionPhrase(context, nm.hour, nm.ordinal), status,
            )
        }
        return context.getString(R.string.tb_loopy_endpoints_prefix) +
            ": " + parts.joinToString(". ") + "."
    }

    fun summary(context: Context, position: Int): String {
        val face = faceAt(position)
        val sb = StringBuilder(context.getString(R.string.tb_loopy_summary_header))
        // Neighbour compression (Fernando, 2026-12-05): real
        // neighbours walk clockwise as before; directions that
        // leave the board are collected and spoken once, grouped
        // at the end, instead of interleaving the walk. Shape
        // words are spoken only on mixed tilings — on a uniform
        // grid every neighbour has the tile's own shape.
        val outside = mutableListOf<ClockName>()
        for (name in clockNames(face)) {
            val other = neighbour(face, name.edge)
            if (other == null) {
                outside.add(name)
                continue
            }
            sb.append(' ')
            val direction = directionPhrase(context, name)
            val desc = StringBuilder(
                context.getString(
                    R.string.tb_loopy_tile_ref, positionOf(other.index) + 1)
            ).append(", ").append(
                when {
                    other.clue >= 0 && uniformShape -> context.getString(
                        R.string.tb_loopy_clue_only, other.clue)
                    other.clue >= 0 -> context.getString(
                        R.string.tb_loopy_label_clue,
                        shapeWord(context, other).lowercase(), other.clue,
                    )
                    uniformShape -> context.getString(
                        R.string.tb_loopy_no_clue_only)
                    else -> context.getString(
                        R.string.tb_loopy_label_no_clue,
                        shapeWord(context, other).lowercase(),
                    )
                }
            ).toString()
            val status = statusText(context, other, short = true)
            sb.append(
                context.getString(R.string.tb_loopy_summary_neighbour, direction, desc)
            )
            if (status != null) sb.append(", ").append(status)
            sb.append('.')
        }
        if (outside.isNotEmpty()) {
            sb.append(' ').append(
                context.getString(
                    R.string.tb_loopy_summary_outside_group,
                    outside.joinToString(", ") { directionPhrase(context, it) },
                )
            ).append('.')
        }
        // Corner (junction) states — Fernando's ruling, 2026-12-01:
        // they live here in the summary, not in the swipe label.
        // Only corners a line actually touches are spoken.
        val names = clockNames(face)
        val byEdge = names.associateBy { it.edge.index }
        val clockwisePos = names.withIndex().associate { (i, n) -> n.edge.index to i }
        for (corner in cornerStates(face)) {
            if (corner.kind == CornerKind.QUIET) continue
            val a = byEdge[corner.prevEdge.index] ?: continue
            val b = byEdge[corner.edge.index] ?: continue
            val (first, second) =
                if (clockwisePos[a.edge.index]!! <= clockwisePos[b.edge.index]!!) {
                    directionPhrase(context, a) to directionPhrase(context, b)
                } else {
                    directionPhrase(context, b) to directionPhrase(context, a)
                }
            sb.append(' ')
            sb.append(
                when (corner.kind) {
                    CornerKind.COMPLETE -> context.getString(
                        R.string.tb_loopy_summary_corner_complete, first, second,
                    )
                    CornerKind.LINE_END -> context.getString(
                        R.string.tb_loopy_summary_corner_line_end, first, second,
                    )
                    CornerKind.LINE_END_DEAD -> context.getString(
                        R.string.tb_loopy_summary_corner_line_end_dead, first, second,
                    )
                    CornerKind.LINE_END_FORCED -> context.getString(
                        R.string.tb_loopy_summary_corner_line_end_forced,
                        first, second,
                        context.getString(
                            R.string.tb_loopy_direction,
                            clockHour(face, corner.wayOn!!),
                        ),
                    )
                    CornerKind.QUIET -> ""
                }
            )
            sb.append('.')
        }
        return sb.toString()
    }

    companion object {
        // loopy.c's GRIDLIST order (the export's grid-type index).
        const val GRID_SQUARE = 0
        const val GRID_KITE = 7
        const val GRID_PENROSE_P2 = 11
        const val GRID_PENROSE_P3 = 12

        /**
         * Parses one engine export. Returns null on any
         * malformation — counts that disagree, a face whose edges
         * cannot be chained into a polygon, a reference out of
         * range — so the grid never labels a board it cannot
         * prove.
         */
        /**
         * Parses the engine export. The export's coordinates are
         * in the engine's own grid space; [originX]/[originY] are
         * the frontend's centring origin (android.c centres the
         * game in the view), added to every coordinate so the
         * model lives in the same dip space as the drawing, the
         * touch path and the other TalkBack grids' models. Without
         * it every bounds, hit test and injected tap lands one
         * centring offset away from the tile it names (the Loopy
         * focus-box offset of 2026-12-01).
         */
        fun parse(export: String, originX: Float = 0f, originY: Float = 0f): LoopyGridModel? {
            val lines = export.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0] != "loopytb 1") return null
            var gridType = -1
            var tilesize = 0
            var numFaces = -1
            var numEdges = -1
            val faceRows = mutableListOf<List<Int>>()
            val edgeRows = mutableListOf<List<Int>>()
            for (line in lines.drop(1)) {
                val parts = line.split(' ')
                val nums = parts.drop(1).map { it.toIntOrNull() ?: return null }
                when (parts[0]) {
                    "grid" -> {
                        if (nums.size != 4) return null
                        gridType = nums[0]; numFaces = nums[1]
                        numEdges = nums[2]; tilesize = nums[3]
                    }
                    "face" -> faceRows.add(nums)
                    "edge" -> edgeRows.add(nums)
                    else -> return null
                }
            }
            if (gridType < 0 || tilesize <= 0) return null
            if (faceRows.size != numFaces || edgeRows.size != numEdges) return null
            if (numFaces <= 0 || numEdges <= 0) return null

            val edges = ArrayList<Edge>(numEdges)
            for (row in edgeRows) {
                // edge <i> <state> <error> <f1> <f2> <mx> <my> <x1> <y1> <x2> <y2>
                if (row.size != 11) return null
                val state = when (row[1]) {
                    0 -> LoopyEdgeState.LINE
                    1 -> LoopyEdgeState.UNSET
                    2 -> LoopyEdgeState.NO_LINE
                    else -> return null
                }
                if (row[0] != edges.size) return null
                if (row[3] !in -1 until numFaces || row[4] !in -1 until numFaces) return null
                edges.add(
                    Edge(
                        row[0], state, row[2] != 0, row[3], row[4],
                        row[5].toFloat() + originX, row[6].toFloat() + originY,
                        row[7].toFloat() + originX, row[8].toFloat() + originY,
                        row[9].toFloat() + originX, row[10].toFloat() + originY,
                    )
                )
            }

            val faces = ArrayList<Face>(numFaces)
            for (row in faceRows) {
                // face <i> <clue> <order> <ix> <iy> <edge> [<edge> ...]
                if (row.size < 5) return null
                val order = row[2]
                if (order < 3 || row.size != 5 + order) return null
                if (row[0] != faces.size) return null
                val edgeIndices = row.drop(5)
                if (edgeIndices.any { it !in 0 until numEdges }) return null
                val polygon = chainPolygon(edgeIndices.map { edges[it] }) ?: return null
                var l = Float.MAX_VALUE
                var t = Float.MAX_VALUE
                var r = -Float.MAX_VALUE
                var b = -Float.MAX_VALUE
                for ((x, y) in polygon) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    if (y > b) b = y
                }
                faces.add(
                    Face(
                        row[0], row[1],
                        row[3].toFloat() + originX, row[4].toFloat() + originY,
                        edgeIndices, polygon, floatArrayOf(l, t, r, b),
                    )
                )
            }

            return LoopyGridModel(
                gridType, tilesize, faces, edges, readingOrder(faces, tilesize),
            )
        }

        /**
         * Builds a face's corner points from its edges. The edges
         * come in cyclic polygon order (each joins two consecutive
         * corners of the face), but each edge's own stored direction
         * is independent of that order, so the corners are the
         * endpoints shared by consecutive edges: corner k is where
         * edge k-1 meets edge k. Coordinates match exactly (both
         * come from the same engine dot); a missing shared endpoint
         * or a repeated corner means the export is not trusted.
         */
        private fun chainPolygon(faceEdges: List<Edge>): List<Pair<Float, Float>>? {
            val n = faceEdges.size
            if (n < 3) return null
            val points = ArrayList<Pair<Float, Float>>(n)
            for (k in 0 until n) {
                val shared = sharedEndpoint(faceEdges[(k + n - 1) % n], faceEdges[k])
                    ?: return null
                points.add(shared)
            }
            return if (points.distinct().size == n) points else null
        }

        /** The endpoint two edges have in common, or null. */
        private fun sharedEndpoint(a: Edge, b: Edge): Pair<Float, Float>? {
            val a1 = a.x1 to a.y1
            val a2 = a.x2 to a.y2
            val b1 = b.x1 to b.y1
            val b2 = b.x2 to b.y2
            return when {
                a1 == b1 || a1 == b2 -> a1
                a2 == b1 || a2 == b2 -> a2
                else -> null
            }
        }

        /**
         * Swipe order: rough rows by centre height (a new row
         * starts when a centre sits more than half a tile below
         * the row's first centre), left to right within a row.
         */
        private fun readingOrder(faces: List<Face>, tilesize: Int): List<Int> {
            val byY = faces.sortedWith(compareBy({ it.centerY }, { it.centerX }))
            val order = mutableListOf<Int>()
            var rowStart = 0
            while (rowStart < byY.size) {
                val anchorY = byY[rowStart].centerY
                var rowEnd = rowStart + 1
                while (rowEnd < byY.size &&
                    abs(byY[rowEnd].centerY - anchorY) <= tilesize * 0.5f
                ) rowEnd++
                order.addAll(
                    byY.subList(rowStart, rowEnd)
                        .sortedBy { it.centerX }
                        .map { it.index },
                )
                rowStart = rowEnd
            }
            return order
        }
    }
}
