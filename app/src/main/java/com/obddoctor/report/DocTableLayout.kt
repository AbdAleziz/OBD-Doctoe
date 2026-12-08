package com.obddoctor.report

/**
 * حساب أعمدة جدول المستند وارتفاعات صفوفه (منطق خالص بلا أندرويد).
 *
 * الغرض: يُحسب ارتفاع الصف **قبل** رسمه فلا يُقسَّم صف بين صفحتين، ويُعاد
 * رسم رأس الجدول في الصفحة الجديدة، ولا يخرج نص عن الهوامش مهما طال.
 */
object DocTableLayout {

    /** عرض عمود الوصف (نقاط): الأوسع لأنه النص الطويل. */
    const val DESC_W = 220f

    /** عرض عمود نوع البند. */
    const val KIND_W = 52f

    /** عرض عمود الكمية. */
    const val QTY_W = 42f

    /** عرض عمود سعر الوحدة. */
    const val PRICE_W = 72f

    /** عرض عمود الإجمالي. */
    const val TOTAL_W = 78f

    /** المسافة بين الأعمدة. */
    const val GAP = 8f

    /** حشوة فوق وتحت الصف. */
    const val ROW_PAD = 6f

    /** عرض منطقة المحتوى (بعد الهوامش). */
    val contentWidth: Float get() = PAGE_W - 2 * PAGE_MARGIN

    /** عرض الأعمدة بالترتيب المنطقي: الوصف، النوع، الكمية، السعر، الإجمالي. */
    val widths: List<Float> = listOf(DESC_W, KIND_W, QTY_W, PRICE_W, TOTAL_W)

    /**
     * الحدود اليمنى للأعمدة بالترتيب المنطقي.
     *
     * في العربية (RTL) يبدأ العمود الأول (الوصف) من جهة البداية (اليمين)،
     * وفي الإنجليزية من اليسار. كل الأعمدة داخل الهوامش.
     */
    fun columnBounds(rtl: Boolean): List<Float> {
        val out = ArrayList<Float>(widths.size)
        if (rtl) {
            var x = PAGE_W - PAGE_MARGIN
            widths.forEach { wd ->
                x -= wd
                out += x + wd
                x -= GAP
            }
        } else {
            var x = PAGE_MARGIN
            widths.forEach { wd ->
                x += wd
                out += x
                x += GAP
            }
        }
        return out
    }

    /** عدد أسطر النص في عرض محدد (سطر واحد على الأقل). */
    fun lineCount(text: String, width: Float, measure: (String) -> Float): Int =
        breakIntoLines(text, width, measure).size.coerceAtLeast(1)

    /**
     * ارتفاع صف واحد: أطول عمود فيه (عدد الأسطر × ارتفاع السطر) + الحشوة.
     */
    fun rowHeight(
        cells: List<Pair<String, Float>>,
        textSize: Float,
        measure: (String) -> Float,
    ): Float {
        val line = textSize + 3f
        var lines = 1
        cells.forEach { (text, width) ->
            val n = lineCount(text, width, measure)
            if (n > lines) lines = n
        }
        return lines * line + ROW_PAD
    }

    /** ارتفاع رأس الجدول. */
    fun headerHeight(textSize: Float): Float = textSize + 3f + ROW_PAD
}
