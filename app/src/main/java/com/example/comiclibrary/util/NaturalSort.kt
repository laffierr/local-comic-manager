package com.example.comiclibrary.util

import java.text.Collator
import java.util.Locale

/** 文件名自然排序；按数字长度比较，避免超长数字溢出。 */
object NaturalSort {
    private val collators = ThreadLocal.withInitial { Collator.getInstance(Locale.CHINESE) }

    fun comparator(): Comparator<String> = Comparator { a, b ->
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val aNumeric = a[ia] in '0'..'9'
            val bNumeric = b[ib] in '0'..'9'
            if (aNumeric && bNumeric) {
                val startA = ia
                val startB = ib
                while (ia < a.length && a[ia] in '0'..'9') ia++
                while (ib < b.length && b[ib] in '0'..'9') ib++
                var significantA = startA
                var significantB = startB
                while (significantA < ia && a[significantA] == '0') significantA++
                while (significantB < ib && b[significantB] == '0') significantB++
                val lengthComparison = (ia - significantA).compareTo(ib - significantB)
                if (lengthComparison != 0) return@Comparator lengthComparison
                while (significantA < ia) {
                    val digitComparison = a[significantA++].compareTo(b[significantB++])
                    if (digitComparison != 0) return@Comparator digitComparison
                }
            } else if (aNumeric != bNumeric) {
                return@Comparator if (aNumeric) -1 else 1
            } else {
                val startA = ia
                val startB = ib
                while (ia < a.length && a[ia] !in '0'..'9') ia++
                while (ib < b.length && b[ib] !in '0'..'9') ib++
                val comparison = collators.get()!!.compare(a.substring(startA, ia), b.substring(startB, ib))
                if (comparison != 0) return@Comparator comparison
            }
        }
        val remainder = (a.length - ia).compareTo(b.length - ib)
        // 数值相同时以原始字符串打破平局，使顺序稳定且区分前导零。
        if (remainder != 0) remainder else a.compareTo(b)
    }
}
