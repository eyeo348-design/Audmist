package com.audmist.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup

private const val WIDE_DP = 600

/**
 * Rows under each other on a narrow screen, and two by two on a wide one (a
 * phone on its side), so the tools do not fall off the bottom. The first
 * [fullWidth] children always take the whole width. The views are only placed
 * differently: turning the phone keeps them and what they show.
 */
class AdaptiveColumns(context: Context, private val fullWidth: Int = 0) : ViewGroup(context) {
    private var columns = 1

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        columns = if (width >= WIDE_DP * resources.displayMetrics.density) 2 else 1
        var height = 0
        forEachRow { row ->
            val each = if (row.size == 1 && isFull(row[0])) width else width / columns
            for (child in row) {
                child.measure(
                    MeasureSpec.makeMeasureSpec(each, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
            }
            height += row.maxOf { it.measuredHeight }
        }
        setMeasuredDimension(width, resolveSize(height, heightSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        var y = 0
        forEachRow { row ->
            var x = 0
            for (child in row) {
                child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
                x += child.measuredWidth
            }
            y += row.maxOf { it.measuredHeight }
        }
    }

    private fun isFull(child: View) = indexOfChild(child) < fullWidth

    /** Hidden children take no place. */
    private fun forEachRow(action: (List<View>) -> Unit) {
        val row = ArrayList<View>(2)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            if (i < fullWidth) {
                action(listOf(child))
                continue
            }
            row += child
            if (row.size == columns) {
                action(row)
                row.clear()
            }
        }
        if (row.isNotEmpty()) action(row)
    }
}
