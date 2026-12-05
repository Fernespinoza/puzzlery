package io.github.nandomango702.stpuzzlerelay

import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.customview.widget.ExploreByTouchHelper

/**
 * The TalkBack virtual grid for Loopy: one accessibility stop
 * per TILE (face), in the spatial reading order
 * [LoopyGridModel.readingOrder] defines, so a blind player can
 * swipe tile to tile and hear each tile's shape, clue, clue
 * status and edge states — on any of Loopy's 18 grid types,
 * Penrose included. The model comes from the engine's own state
 * export, never from the drawing, so the spoken board is the
 * played board by construction.
 *
 * Editing is per-edge custom actions on the focused tile: one
 * "Cycle <clock> edge, currently <state>" action per edge, in
 * clockwise order, each injecting the same tap at the edge's
 * midpoint a finger would make (the engine hit-tests it to that
 * edge). Activating the tile itself (double-tap) speaks the
 * neighbour summary — what lies across each edge — Fernando's
 * call, 2026-12-01.
 *
 * The model is captured lazily and marked dirty after every
 * move, the house pattern from the Solo/Pattern/Mines grids.
 */
class LoopyTalkBackGrid(private val host: GameView) : ExploreByTouchHelper(host) {

    private var model: LoopyGridModel? = null
    private var dirty = true
    private var captureRetries = 0

    /** The board may have changed; drop the model and make TalkBack re-query. */
    fun markDirty() {
        dirty = true
        captureRetries = 0
        invalidateRoot()
    }

    private fun ensureModel(): LoopyGridModel? {
        if (dirty) {
            val captured = host.captureLoopyGridModel()
            if (captured != null) {
                model = captured
                dirty = false
                captureRetries = 0
            } else if (captureRetries < MAX_CAPTURE_RETRIES) {
                // The capture can fail transiently — most notably
                // just after a rotation, when GamePlay re-inflates
                // the game view and TalkBack re-queries before the
                // engine's first draw in the new orientation. Stay
                // dirty so the next query retries (the old code
                // cleared dirty on a failed capture, and the grid
                // stayed empty until the next move), and ask
                // TalkBack to re-query shortly.
                captureRetries++
                host.postDelayed({
                    if (dirty) invalidateRoot()
                }, CAPTURE_RETRY_DELAY_MS)
            }
        }
        return model
    }

    /** The current model (freshly captured when dirty), for GamePlay's announcements. */
    internal fun currentModel(): LoopyGridModel? = ensureModel()

    override fun getVirtualViewAt(x: Float, y: Float): Int {
        val m = ensureModel() ?: return INVALID_ID
        val g = host.viewToGame(PointF(x, y))
        return m.virtualIdAt(g.x, g.y) ?: INVALID_ID
    }

    override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
        val m = ensureModel() ?: return
        for (i in 0 until m.faceCount) virtualViewIds.add(i)
    }

    override fun onPopulateNodeForVirtualView(
        virtualViewId: Int,
        node: AccessibilityNodeInfoCompat,
    ) {
        val m = ensureModel()
        if (m == null || virtualViewId !in 0 until m.faceCount) {
            node.contentDescription = ""
            node.setBoundsInParent(Rect())
            return
        }
        val face = m.faceAt(virtualViewId)
        node.contentDescription = m.label(host.context, virtualViewId)
        val b = face.bounds
        node.setBoundsInParent(
            host.gameRectToViewRect(RectF(b[0], b[1], b[2], b[3]))
        )
        node.isFocusable = true
        node.isClickable = true
        node.addAction(AccessibilityNodeInfoCompat.ACTION_FOCUS)
        node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        val names = m.clockNames(face)
        for (i in names.indices) {
            if (i >= CYCLE_ACTION_IDS.size) break
            node.addAction(
                AccessibilityActionCompat(
                    CYCLE_ACTION_IDS[i],
                    m.cycleActionLabel(host.context, names[i]),
                )
            )
        }
    }

    override fun onPerformActionForVirtualView(
        virtualViewId: Int,
        action: Int,
        args: Bundle?,
    ): Boolean {
        if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
            host.onLoopyTalkBackSummary(virtualViewId)
            return true
        }
        val ordinal = CYCLE_ACTION_IDS.indexOf(action)
        if (ordinal >= 0) {
            host.onLoopyTalkBackCycleEdge(virtualViewId, ordinal)
            return true
        }
        return false
    }

    companion object {
        const val MAX_CAPTURE_RETRIES = 10
        const val CAPTURE_RETRY_DELAY_MS = 250L

        /** Custom-action ids for the per-edge cycle actions, in clockwise order. */
        val CYCLE_ACTION_IDS = intArrayOf(
            R.id.tb_action_cycle_edge_1,
            R.id.tb_action_cycle_edge_2,
            R.id.tb_action_cycle_edge_3,
            R.id.tb_action_cycle_edge_4,
            R.id.tb_action_cycle_edge_5,
            R.id.tb_action_cycle_edge_6,
            R.id.tb_action_cycle_edge_7,
            R.id.tb_action_cycle_edge_8,
            R.id.tb_action_cycle_edge_9,
            R.id.tb_action_cycle_edge_10,
            R.id.tb_action_cycle_edge_11,
            R.id.tb_action_cycle_edge_12,
            R.id.tb_action_cycle_edge_13,
            R.id.tb_action_cycle_edge_14,
        )
    }
}
