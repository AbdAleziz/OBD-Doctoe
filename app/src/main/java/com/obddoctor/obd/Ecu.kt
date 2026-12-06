package com.obddoctor.obd

import androidx.annotation.StringRes
import com.obddoctor.R

/**
 * وحدات التحكم وعناوين الطلب (CAN بمعرّف 11 بت، ISO 15765-4). رد الوحدة يأتي من العنوان + 8.
 *
 * المعيار يثبّت فقط 7E0 للمحرك و7E1 لناقل الحركة. بقية العناوين تخصصها كل شركة مصنّعة
 * بطريقتها، وأغلب وحدات ABS والوسائد ولوحة العدادات لا تستجيب لأوامر OBD-II العامة أصلاً
 * (أكوادها تحتاج بروتوكول UDS/KWP الخاص بالشركة). لذلك هي هنا «محاولات» وليست مضمونة.
 * العنوان يُرسل للجهاز عبر ATSH، ويُطبَّق على CAN 11 بت فقط (انظر Elm327.applyEcuLocked).
 */
enum class Ecu(@StringRes val labelRes: Int, val address: String, @StringRes val hintRes: Int) {
    ENGINE(R.string.ecu_engine, "7E0", R.string.ecu_engine_hint),
    TRANSMISSION(R.string.ecu_transmission, "7E1", R.string.ecu_transmission_hint),
    ABS(R.string.ecu_abs, "7E3", R.string.ecu_nonstandard_hint),
    CLUSTER(R.string.ecu_cluster, "7E4", R.string.ecu_nonstandard_hint),
    AIRBAG(R.string.ecu_airbag, "7E6", R.string.ecu_nonstandard_hint),
    BODY(R.string.ecu_body, "7E7", R.string.ecu_nonstandard_hint),
    ALL(R.string.ecu_all, "7DF", R.string.ecu_all_hint),
}
