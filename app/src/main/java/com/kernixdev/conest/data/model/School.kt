package com.kernixdev.conest.data.model

import kotlinx.serialization.Serializable

/** 离线学校名单里的一条（assets JSON 的字段与之逐一对齐）。 */
@Serializable
data class School(
    val name: String = "",
    val province: String = "",
    val city: String = "",
    /** 首字拼音首字母，非汉字归 `#`。 */
    val initial: String = "#",
)

/** 名单类型：中学 / 大学。 */
enum class SchoolType(val assetFile: String) {
    Middle("schools_middle.json"),
    University("universities.json"),
}
