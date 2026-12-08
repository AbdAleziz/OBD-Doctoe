package com.obddoctor.obd

/**
 * تحليل تعديل الوقود: تحويل قراءتي التعديل القصير والطويل إلى حكم قابل للعرض.
 *
 * المبدأ: كل المنطق هنا دوال خالصة بلغة Kotlin بلا اعتماد على أندرويد،
 * فتُختبر وحدها، والواجهة تعرض نتيجتها فقط.
 *
 * القواعد مطبَّقة على «المجموع» = التعديل القصير + التعديل الطويل لكل بنك
 * في كل خطوة (تباطؤ تسخين / سرعة ثابتة)، لأن التعديلين يعكسان معاً ما تفعله
 * وحدة التحكم: القصير لحظي والطويل تراكمي.
 *
 * ملاحظة مهمة: كل الأحكام هنا «محتملة» وليست يقينية؛ الحكم النهائي ونصّه
 * في واجهة المستخدم، وهنا فقط معرّفات الأسباب.
 */

/** خطوة القياس: تباطؤ تسخين أو سرعة ثابتة. */
enum class TrimStep(val key: String) {
    IDLE("idle"),
    CRUISE("cruise");

    companion object {
        fun of(k: String?): TrimStep = entries.firstOrNull { it.key == k } ?: IDLE
    }
}

/** حالة الحلقة المغلقة كما فهمناها من PID 03 (حالة نظام الوقود). */
enum class LoopState(val key: String) {
    /** دائرة مغلقة سليمة: التعديل محسوب من حساس الأكسجين. */
    CLOSED("closed"),

    /** مقروءة لكنها ليست دائرة مغلقة سليمة (محرك بارد، خلل تغذية راجعة...). */
    NOT_CLOSED("not_closed"),

    /** غير مقروءة أو غير مدعومة أو غير صالحة: لا نجزم. */
    UNKNOWN("unknown");

    companion object {
        fun of(k: String?): LoopState = entries.firstOrNull { it.key == k } ?: UNKNOWN
    }
}

/** درجة خطورة تعديل الوقود في بنك واحد في خطوة واحدة. */
enum class TrimSeverity(val key: String) {
    NORMAL("normal"),
    ATTENTION("attention"),
    PROBLEM("problem");

    /** ترتيب للاختيار بين درجات: PROBLEM أعلى من ATTENTION أعلى من NORMAL. */
    val rank: Int get() = when (this) {
        NORMAL -> 0
        ATTENTION -> 1
        PROBLEM -> 2
    }

    companion object {
        fun of(k: String?): TrimSeverity = entries.firstOrNull { it.key == k } ?: NORMAL
    }
}

/** الحكم النهائي للتحليل. */
enum class FuelTrimVerdict(val key: String) {
    /** التعديلات ضمن المدى الطبيعي. */
    NORMAL("normal"),

    /** انتبه: التعديلات خارج المدى لكن ليست كبيرة. */
    ATTENTION("attention"),

    /** مشكلة: التعديلات كبيرة. */
    PROBLEM("problem"),

    /** لا يمكن الجزم: القراءة أُخذت لكن شرطاً أساسياً (الحلقة المغلقة) لم يُتحقق. */
    UNCERTAIN("uncertain"),

    /** لم يُنتج حكم: شروط القياس غير متاحة (محرك بارد، حلقة مفتوحة، عينات ناقصة). */
    BLOCKED("blocked"),

    /** لا ينطبق: ديزل أو سيارة لا تدعم تعديل الوقود. */
    NOT_APPLICABLE("na");

    companion object {
        fun of(k: String?): FuelTrimVerdict = entries.firstOrNull { it.key == k } ?: NOT_APPLICABLE
    }
}

/** سبب عدم الحكم أو عدم الانطباق (يُترجم في الواجهة). */
enum class TrimBlockReason(val key: String) {
    COOLANT_COLD("coolant_cold"),
    COOLANT_UNKNOWN("coolant_unknown"),
    LOOP_OPEN_COLD("loop_open_cold"),
    LOOP_NOT_CLOSED("loop_not_closed"),
    LOOP_FAULT("loop_fault"),
    ENGINE_OFF("engine_off"),
    INSUFFICIENT_SAMPLES("insufficient_samples"),
    STEP_MISSING("step_missing"),
    DIESEL("diesel"),
    UNSUPPORTED("unsupported"),
    NO_TRIM_DATA("no_trim_data");

    companion object {
        fun of(k: String?): TrimBlockReason? = entries.firstOrNull { it.key == k }
    }
}

/**
 * سبب محتمل (معرّف فقط؛ النص العربي في الموارد).
 *
 * [rank] ترتيب الاحتمال: الأصغر أولاً (الأكثر شيوعاً أولاً).
 */
enum class TrimCauseId(val key: String, val rank: Int) {
    /** تسريب هواء في خط الشفط: التعديل موجب وأسوأ عند اللاحم يتحسن مع السرعة. */
    VACUUM_LEAK("vacuum_leak", 1),

    /** ضعف في تغذية الوقود (مضخة/فلتر/منظم/بنزولات) أو MAF متسخ. */
    WEAK_FUEL("weak_fuel", 2),

    /** غني (مخلوط غني): حقن تسرّب أو ضغط وقود زائد أو MAP/MAF يقرأ زيادة. */
    RICH("rich", 3),

    /** خلل خاص ببنك واحد. */
    BANK_SPECIFIC("bank_specific", 4),

    /** أكواد مخزنة مع تعديلات طبيعية (ملاحظة لا سبب). */
    STORED_DTC("stored_dtc", 5),

    /** النمط لا يطابق قاعدة معروفة: لا نجزم بسبب محدد. */
    UNCLEAR("unclear", 6);

    companion object {
        fun of(k: String?): TrimCauseId? = entries.firstOrNull { it.key == k }
    }
}

/** عيّنة واحدة أثناء القياس: لحظة واحدة من قراءات المحرك. */
data class TrimSample(
    /** الزمن منذ بداية الخطوة (مللي ثانية). */
    val elapsedMs: Long,
    /** دورات المحرك في لحظة العيّنة. */
    val rpm: Float,
    /** حرارة ماء التبريد (°C) إن قُرئت. */
    val coolantC: Float? = null,
    /** التعديل القصير للبنك الأول (%). */
    val stft: Float? = null,
    /** التعديل الطويل للبنك الأول (%). */
    val ltft: Float? = null,
    /** التعديل القصير للبنك الثاني (%). */
    val stftBank2: Float? = null,
    /** التعديل الطويل للبنك الثاني (%). */
    val ltftBank2: Float? = null,
    /** رمز حالة نظام الوقود (PID 03) للبنك الأول؛ null = لم يُقرأ أو غير صالح. */
    val fuelStatus: Int? = null,
    /** رمز حالة نظام الوقود للبنك الثاني؛ null = لم يُقرأ أو غير موجود. */
    val fuelStatusBank2: Int? = null,
)

/** متوسط تعديل في بنك واحد في خطوة واحدة. */
data class BankTrim(
    /** رقم البنك: 1 أو 2. */
    val bank: Int,
    /** الخطوة التي قِيست فيها. */
    val step: TrimStep,
    /** متوسط التعديل القصير (%). */
    val stft: Float?,
    /** متوسط التعديل الطويل (%). */
    val ltft: Float?,
    /** متوسط المجموع (قصير + طويل) (%). */
    val total: Float?,
    /** عدد العينات التي اشتركت في هذا المتوسط. */
    val samples: Int,
    /** درجة الخطورة حسب [FuelTrimConfig.TRIM_NORMAL_MAX] و[FuelTrimConfig.TRIM_ATTENTION_MAX]. */
    val severity: TrimSeverity,
)

/** ما يدخل التحليل: عينات الخطوتين ومعلومات إضافية عن السيارة. */
data class TrimRun(
    /** عينات خطوة اللاحم. */
    val idle: List<TrimSample> = emptyList(),
    /** عينات خطوة السرعة الثابتة. */
    val cruise: List<TrimSample> = emptyList(),
    /** السيارة ديزل؟ (تعديل الوقود لا معنى له فيها). */
    val diesel: Boolean = false,
    /** هل تدعم السيارة تعديل الوقود أصلاً (PID 06–09: القصير والطويل للبنكين)؟ يكفي البنك الأول (06/07). */
    val trimSupported: Boolean = true,
    /** عدد الأكواد المخزنة؛ null = لم تُقرأ. */
    val dtcCount: Int? = null,
    /** أكواد الأعطال المخزنة. */
    val dtcCodes: List<String> = emptyList(),
)

/** نتيجة التحليل الكاملة: الحكم والأرقام والأسباب. */
data class FuelTrimResult(
    /** الحكم النهائي. */
    val verdict: FuelTrimVerdict,
    /** الدرجة العددية التي بُني عليها الحكم (تبقى مفيدة مع حكم «لا يمكن الجزم»). */
    val severity: TrimSeverity,
    /** حالة الحلقة المغلقة كما فهمناها. */
    val loopState: LoopState,
    /** سبب عدم الحكم (null إن وُجد حكم). */
    val blockReason: TrimBlockReason?,
    /** أرقام كل بنك في كل خطوة. */
    val banks: List<BankTrim>,
    /** الأسباب المحتملة مرتبة. */
    val causes: List<TrimCauseId>,
    /** عدد الأكواد المخزنة؛ null = لم تُقرأ. */
    val dtcCount: Int?,
    /** أكواد الأعطال المخزنة. */
    val dtcCodes: List<String>,
    /** متوسط حرارة الماء أثناء القياس (°C). */
    val coolantC: Float?,
    /** عدد عيّنات خطوة اللاحم. */
    val idleSamples: Int,
    /** عدد عيّنات خطوة السرعة. */
    val cruiseSamples: Int,
)

/**
 * ربط كود خليط فقير مخزّن بتعديل وقود موجب عالٍ في البنك نفسه.
 *
 * P0171 يخص البنك الأول وP0174 البنك الثاني. الربط يعني أن القراءة الحية تؤيد الكود:
 * وحدة التحكم تزيد الوقود فعلاً لتعويض خليط فقير.
 */
data class LeanCodeLink(
    /** الكود: P0171 أو P0174. */
    val code: String,
    /** البنك الذي يخصه الكود (1 أو 2). */
    val bank: Int,
    /** أعلى مجموع تعديل موجب (%) قيس في هذا البنك. */
    val totalPct: Float,
    /** ما يرجّحه نمط التعديل: [TrimCauseId.VACUUM_LEAK] أو [TrimCauseId.WEAK_FUEL]، وإلا null (نمط غير حاسم). */
    val pattern: TrimCauseId?,
)

/**
 * محرك التحليل: دوال خالصة بلا اعتماد على أندرويد.
 */
object FuelTrimAnalysis {

    /** أكواد الخليط الفقير وبنكها. */
    private val LEAN_CODE_BANK: Map<String, Int> = linkedMapOf("P0171" to 1, "P0174" to 2)

    /**
     * يربط أكواد الخليط الفقير المخزنة بالتعديل الموجب العالي.
     *
     * يُربط الكود فقط إذا: كان مخزناً، وفي بنكه تعديل مقيس، وأعلى مجموع موجب فيه
     * لا يقل عن [FuelTrimConfig.LEAN_CODE_TRIM_MIN]. كود بلا تعديل مرتفع لا يُربط (قد يكون
     * عطلاً متقطعاً)، وتعديل مرتفع بلا كود لا يُربط (لا نخترع كوداً).
     * لا يُحكم على بنك لا قياس له (مثل P0174 في سيارة بنك واحد).
     */
    fun leanCodeLinks(banks: List<BankTrim>, dtcCodes: List<String>): List<LeanCodeLink> {
        val stored = dtcCodes.map { it.trim().uppercase() }.toSet()
        val out = ArrayList<LeanCodeLink>(2)
        for ((code, bank) in LEAN_CODE_BANK) {
            if (code !in stored) continue
            val rows = banks.filter { it.bank == bank && it.total != null }
            val peak = rows.mapNotNull { it.total }.maxOrNull() ?: continue
            if (peak < FuelTrimConfig.LEAN_CODE_TRIM_MIN) continue
            val pattern = causesOf(rows, null)
                .firstOrNull { it == TrimCauseId.VACUUM_LEAK || it == TrimCauseId.WEAK_FUEL }
            out += LeanCodeLink(code, bank, peak, pattern)
        }
        return out
    }

    /**
     * الحساسات التي يعتمد عليها هذا التحليل.
     *
     * كل واحد منها موثّق ([Pid.analysisSafe])، فلا يدخل في التحليل حساس تجريبي
     * (مثل ضغط البوست 0x70) لأن صيغته غير مؤكدة.
     */
    val PIDS: List<Pid> = listOf(
        Pid.RPM,
        Pid.COOLANT,
        Pid.SHORT_TRIM,
        Pid.LONG_TRIM,
        Pid.SHORT_TRIM_B2,
        Pid.LONG_TRIM_B2,
        Pid.FUEL_SYSTEM_1,
        Pid.FUEL_SYSTEM_2,
    )

    /** هل في العيّنة قيمة تعديل واحدة على الأقل (قصير أو طويل، أي بنك)؟ */
    fun hasTrim(s: TrimSample): Boolean =
        s.stft != null || s.ltft != null || s.stftBank2 != null || s.ltftBank2 != null

    /** عدد العيّنات التي فيها قيم تعديل فعلاً؛ هذا ما يُقاس به [FuelTrimConfig.MIN_SAMPLES]. */
    fun trimSampleCount(samples: List<TrimSample>): Int = samples.count { hasTrim(it) }

    /** المتوسط الحسابي، أو null إن كانت القائمة فارغة. */
    fun averageOf(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        return values.sum() / values.size
    }

    /**
     * المتوسط المشذّب: يُحذف [FuelTrimConfig.TRIMMED_MEAN_CUT] من الطرفين
     * حتى لا تُفسد عينة شاذة واحدة (رشة واحدة) النتيجة.
     */
    fun trimmedMeanOf(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        if (sorted.size < FuelTrimConfig.TRIMMED_MEAN_MIN) return averageOf(sorted)
        val cut = (sorted.size * FuelTrimConfig.TRIMMED_MEAN_CUT).toInt()
        if (cut <= 0) return averageOf(sorted)
        val kept = sorted.subList(cut, sorted.size - cut)
        return averageOf(kept)
    }

    /** المتوسط المستعمل في الأرقام: مشذّب إن كان ممكناً، وإلا حسابي. */
    fun meanUsed(values: List<Float>): Float? =
        if (FuelTrimConfig.USE_TRIMMED_MEAN) trimmedMeanOf(values) else averageOf(values)

    /** درجة الخطورة لمجموع تعديل معطى. */
    fun severityOf(total: Float): TrimSeverity = when {
        kotlin.math.abs(total) < FuelTrimConfig.TRIM_NORMAL_MAX -> TrimSeverity.NORMAL
        kotlin.math.abs(total) <= FuelTrimConfig.TRIM_ATTENTION_MAX -> TrimSeverity.ATTENTION
        else -> TrimSeverity.PROBLEM
    }

    /**
     * رموز حالة الوقود المعتمدة من عينة واحدة.
     *
     * - البنك الأول: كل رمز معروف.
     * - البنك الثاني: لا يُعتمد إلا إذا كان رمزه معروفاً وليس «متوقف» (0)، وكانت
     *   تعديلات البنك الثاني موجودة في العينة نفسها. السيارات أحادية البنك تردّ 0 في
     *   البايت الثاني من PID 03، فلو اعتُمد لحُجبت كل أحكامها بالغلط.
     */
    private fun loopCodesOf(s: TrimSample): List<Int> {
        val out = ArrayList<Int>(2)
        s.fuelStatus?.takeIf { FuelStatus.isKnown(it) }?.let { out += it }
        val b2 = s.fuelStatusBank2
        val hasBank2Trim = s.stftBank2 != null || s.ltftBank2 != null
        if (b2 != null && hasBank2Trim && FuelStatus.isKnown(b2) && b2 != FuelStatus.OFF) out += b2
        return out
    }

    /**
     * حالة الحلقة المغلقة من عينات القياس (البنكان معاً).
     *
     * - رمز معروف ودائرة مغلقة في كل العينات، مع حالة معروفة للبنك الأول ⇒ مغلقة.
     * - أي رمز معروف آخر في أي بنك (محرك بارد، دائرة مفتوحة، خلل تغذية راجعة) ⇒ ليست مغلقة.
     *   فبنك ثانٍ في حلقة مفتوحة يمنع الحكم، ولا يُظهر تعديله المتجمد قرب الصفر «طبيعي».
     * - لا رمز معروف (غير مدعوم/غير مقروء/غير صالح)، أو بنك ثانٍ مغلق بلا حالة
     *   معروفة للبنك الأول ⇒ غير معروفة (لا نجزم).
     */
    fun loopStateOf(samples: List<TrimSample>): Pair<LoopState, TrimBlockReason?> {
        val codes = samples.flatMap { loopCodesOf(it) }
        if (codes.isEmpty()) return LoopState.UNKNOWN to null
        val notClosed = codes.firstOrNull { !FuelStatus.isClosedLoop(it) }
        if (notClosed == null) {
            // لا نجزم بأن الحلقة مغلقة بحالة البنك الثاني وحدها: البنك الأول هو الأساس،
            // فإن غابت حالته (أو كانت غير صالحة) بقيت الحلقة «غير معروفة».
            val bank1Known = samples.any { s -> s.fuelStatus?.let { FuelStatus.isKnown(it) } == true }
            return (if (bank1Known) LoopState.CLOSED else LoopState.UNKNOWN) to null
        }
        val reason = when (notClosed) {
            FuelStatus.OPEN_COLD -> TrimBlockReason.LOOP_OPEN_COLD
            FuelStatus.OFF -> TrimBlockReason.ENGINE_OFF
            FuelStatus.CLOSED_LOOP_FAULT -> TrimBlockReason.LOOP_FAULT
            else -> TrimBlockReason.LOOP_NOT_CLOSED
        }
        return LoopState.NOT_CLOSED to reason
    }

    /** متوسط حرارة الماء في عينات القراءة (°C)؛ null إن لم تُقرأ أبداً. */
    fun averageCoolant(samples: List<TrimSample>): Float? =
        averageOf(samples.mapNotNull { it.coolantC })

    /** متوسط تعديل بنك واحد في خطوة واحدة. */
    fun bankStats(samples: List<TrimSample>, step: TrimStep, bank: Int): BankTrim {
        val stfts = samples.mapNotNull { if (bank == 1) it.stft else it.stftBank2 }
        val ltfts = samples.mapNotNull { if (bank == 1) it.ltft else it.ltftBank2 }
        // المجموع يُحسب لكل عيّنة (قصير + طويل) ثم يُؤخذ متوسطه، لا جمع المتوسطين:
        // فلا تختلط عينات مختلفة في رقم واحد.
        val totals = samples.mapNotNull { s ->
            val st = if (bank == 1) s.stft else s.stftBank2
            val lt = if (bank == 1) s.ltft else s.ltftBank2
            if (st != null && lt != null) st + lt else null
        }
        val used = samples.count { s ->
            val st = if (bank == 1) s.stft else s.stftBank2
            val lt = if (bank == 1) s.ltft else s.ltftBank2
            st != null || lt != null
        }
        val total = meanUsed(totals)
        return BankTrim(
            bank = bank,
            step = step,
            stft = meanUsed(stfts),
            ltft = meanUsed(ltfts),
            total = total,
            samples = used,
            severity = if (total == null) TrimSeverity.NORMAL else severityOf(total),
        )
    }

    /**
     * التحليل الكامل.
     *
     * ترتيب الفحوص: الديزل/عدم الدعم ← العينات ← برودة المحرك ← الحلقة المغلقة
     * ← الأرقام والأسباب. وكل شرط غير متاح يمنع الحكم بدل تخمينه.
     */
    fun analyze(run: TrimRun): FuelTrimResult {
        val empty = FuelTrimResult(
            verdict = FuelTrimVerdict.BLOCKED,
            severity = TrimSeverity.NORMAL,
            loopState = LoopState.UNKNOWN,
            blockReason = TrimBlockReason.STEP_MISSING,
            banks = emptyList(),
            causes = emptyList(),
            dtcCount = run.dtcCount,
            dtcCodes = run.dtcCodes,
            coolantC = null,
            idleSamples = run.idle.size,
            cruiseSamples = run.cruise.size,
        )

        // ديزل أو سيارة بلا تعديل وقود: التحليل لا ينطبق أصلاً
        if (run.diesel) return empty.copy(verdict = FuelTrimVerdict.NOT_APPLICABLE, blockReason = TrimBlockReason.DIESEL)
        if (!run.trimSupported) return empty.copy(verdict = FuelTrimVerdict.NOT_APPLICABLE, blockReason = TrimBlockReason.UNSUPPORTED)

        // خطوة ناقصة أو عينات أقل من اللازم: لا حكم على قياس غير موثوق
        if (run.idle.isEmpty() || run.cruise.isEmpty()) {
            return empty.copy(blockReason = TrimBlockReason.STEP_MISSING)
        }
        if (run.idle.size < FuelTrimConfig.MIN_SAMPLES || run.cruise.size < FuelTrimConfig.MIN_SAMPLES) {
            return empty.copy(blockReason = TrimBlockReason.INSUFFICIENT_SAMPLES)
        }
        // عيّنات بلا أي قيمة تعديل لا تُحسب: الحد الأدنى على العيّنات التي فيها تعديل فعلاً.
        // وإن خلت الخطوتان من أي تعديل كلياً فالحكم لاحقاً «لا بيانات تعديل» لا «عيّنات قليلة».
        val idleTrim = trimSampleCount(run.idle)
        val cruiseTrim = trimSampleCount(run.cruise)
        if (idleTrim + cruiseTrim > 0 &&
            (idleTrim < FuelTrimConfig.MIN_SAMPLES || cruiseTrim < FuelTrimConfig.MIN_SAMPLES)
        ) {
            return empty.copy(blockReason = TrimBlockReason.INSUFFICIENT_SAMPLES)
        }

        val all = run.idle + run.cruise

        // المحرك بارد: التعديل بلا معنى قبل حرارة التشغيل
        val coolant = averageCoolant(all)
        if (coolant == null) return empty.copy(blockReason = TrimBlockReason.COOLANT_UNKNOWN, coolantC = null)
        if (coolant < FuelTrimConfig.MIN_COOLANT_C) {
            return empty.copy(blockReason = TrimBlockReason.COOLANT_COLD, coolantC = coolant)
        }

        // الحلقة المغلقة: شرط أساسي. غير المغلقة تمنع الحكم، وغير المعروفة تخفض الثقة.
        val (loopState, loopReason) = loopStateOf(all)
        if (loopState == LoopState.NOT_CLOSED) {
            return empty.copy(
                loopState = loopState,
                blockReason = loopReason,
                coolantC = coolant,
            )
        }

        val banks = listOf(
            bankStats(run.idle, TrimStep.IDLE, 1),
            bankStats(run.cruise, TrimStep.CRUISE, 1),
            bankStats(run.idle, TrimStep.IDLE, 2),
            bankStats(run.cruise, TrimStep.CRUISE, 2),
        ).filter { it.samples > 0 || it.total != null }

        val judged = banks.filter { it.total != null }
        if (judged.isEmpty()) {
            return empty.copy(
                verdict = FuelTrimVerdict.NOT_APPLICABLE,
                loopState = loopState,
                blockReason = TrimBlockReason.NO_TRIM_DATA,
                coolantC = coolant,
                banks = banks,
            )
        }

        val severity = judged.maxByOrNull { it.severity.rank }!!.severity
        val verdict = when {
            // الحلقة غير المؤكدة: لا نقول «طبيعي» بيقين
            loopState == LoopState.UNKNOWN -> FuelTrimVerdict.UNCERTAIN
            severity == TrimSeverity.PROBLEM -> FuelTrimVerdict.PROBLEM
            severity == TrimSeverity.ATTENTION -> FuelTrimVerdict.ATTENTION
            else -> FuelTrimVerdict.NORMAL
        }

        return FuelTrimResult(
            verdict = verdict,
            severity = severity,
            loopState = loopState,
            blockReason = null,
            banks = banks,
            causes = causesOf(judged, run.dtcCount),
            dtcCount = run.dtcCount,
            dtcCodes = run.dtcCodes,
            coolantC = coolant,
            idleSamples = run.idle.size,
            cruiseSamples = run.cruise.size,
        )
    }

    /**
     * الأسباب المحتملة مرتبة.
     *
     * القواعد:
     *  - تعديل موجب أسوأ عند اللاحم ويتحسن عند 2500 ⇒ تسريب هواء في الشفط.
     *  - تعديل موجب في الخطوتين ⇒ ضعف تغذية الوقود أو MAF متسخ.
     *  - تعديل سالب في الخطوتين ⇒ مخلوط غني.
     *  - بنك واحد غير طبيعي والآخر طبيعي ⇒ سبب خاص بالبنك.
     *  - تعديلات طبيعية مع أكواد مخزنة ⇒ نقول ذلك صراحةً.
     */
    fun causesOf(judged: List<BankTrim>, dtcCount: Int?): List<TrimCauseId> {
        val out = LinkedHashSet<TrimCauseId>()
        val byBank = judged.groupBy { it.bank }
        val abnormalBanks = byBank.count { (_, rows) -> rows.any { it.severity != TrimSeverity.NORMAL } }

        byBank.forEach { (_, rows) ->
            val idle = rows.firstOrNull { it.step == TrimStep.IDLE }
            val cruise = rows.firstOrNull { it.step == TrimStep.CRUISE }
            val idleTotal = idle?.total
            val cruiseTotal = cruise?.total
            val idleBad = idle != null && idle.severity != TrimSeverity.NORMAL
            val cruiseBad = cruise != null && cruise.severity != TrimSeverity.NORMAL

            when {
                idleBad && cruiseBad -> {
                    val bothPositive = idleTotal != null && cruiseTotal != null &&
                        idleTotal > 0f && cruiseTotal > 0f
                    val bothNegative = idleTotal != null && cruiseTotal != null &&
                        idleTotal < 0f && cruiseTotal < 0f
                    when {
                        bothPositive -> {
                            // تحسّن مع ارتفاع السرعة = تسريب هواء، وإلا فضعف في الوقود
                            val improved = idleTotal != null && cruiseTotal != null &&
                                (idleTotal - cruiseTotal) >= FuelTrimConfig.IMPROVEMENT_DELTA
                            if (improved) out += TrimCauseId.VACUUM_LEAK else out += TrimCauseId.WEAK_FUEL
                        }
                        bothNegative -> out += TrimCauseId.RICH
                        else -> out += TrimCauseId.UNCLEAR
                    }
                }
                idleBad && !cruiseBad && cruise != null -> {
                    // تحسّن إلى الطبيعي مع السرعة: نمط تسريب الهواء إن كان موجباً
                    if (idleTotal != null && idleTotal > 0f) out += TrimCauseId.VACUUM_LEAK
                    else out += TrimCauseId.UNCLEAR
                }
                idleBad && cruise == null -> {
                    // خطوة ثانية بلا أرقام: لا نقارنها بالطبيعي
                    out += TrimCauseId.UNCLEAR
                }
                !idleBad && cruiseBad -> {
                    // خلل في خطوة السرعة فقط: لا قاعدة مطابقة
                    out += TrimCauseId.UNCLEAR
                }
                else -> Unit // طبيعي في الخطوتين
            }
        }

        // خلل خاص ببنك واحد (والبنك الآخر طبيعي)
        if (abnormalBanks == 1 && byBank.size >= 2) out += TrimCauseId.BANK_SPECIFIC

        // أكواد مخزنة: نقولها صراحةً حتى لو كانت التعديلات طبيعية
        if (dtcCount != null && dtcCount > 0) out += TrimCauseId.STORED_DTC

        return out.sortedBy { it.rank }
    }
}
