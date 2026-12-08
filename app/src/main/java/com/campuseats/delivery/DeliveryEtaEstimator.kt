package com.campuseats.delivery

import com.campuseats.storage.CourierType

/**
 * 离线距离档位：同省 / 跨省 / 偏远。无法从省名判断时允许用户手动点选。
 */
enum class DistanceTier(val displayName: String) {
    SAME_PROVINCE("同省"),
    CROSS_PROVINCE("跨省"),
    REMOTE("偏远"),
}

/**
 * 预计收货区间（按自然日，含首尾）。
 */
data class DeliveryEtaWindow(
    val startEpochDay: Long,
    val endEpochDay: Long,
) {
    init {
        require(endEpochDay >= startEpochDay) { "预计收货结束日不能早于开始日" }
    }
}

/**
 * 纯 Kotlin 离线快递时效推演：快递类型 × 距离档位 → 发货日后的收货区间。
 *
 * 规则按保守区间给出（顺丰冷链最快、普通快递最慢），不联网、不依赖具体网点。
 */
object DeliveryEtaEstimator {

    /** 常见发货城市 → 省份的离线映射，用于发货地只填城市名时的距离判定。 */
    val CITY_TO_PROVINCE: Map<String, String> = mapOf(
        "北京" to "北京",
        "上海" to "上海",
        "天津" to "天津",
        "重庆" to "重庆",
        "广州" to "广东",
        "深圳" to "广东",
        "东莞" to "广东",
        "佛山" to "广东",
        "珠海" to "广东",
        "杭州" to "浙江",
        "宁波" to "浙江",
        "温州" to "浙江",
        "义乌" to "浙江",
        "南京" to "江苏",
        "苏州" to "江苏",
        "无锡" to "江苏",
        "南通" to "江苏",
        "成都" to "四川",
        "长沙" to "湖南",
        "武汉" to "湖北",
        "西安" to "陕西",
        "郑州" to "河南",
        "济南" to "山东",
        "青岛" to "山东",
        "合肥" to "安徽",
        "福州" to "福建",
        "厦门" to "福建",
        "南昌" to "江西",
        "昆明" to "云南",
        "贵阳" to "贵州",
        "南宁" to "广西",
        "沈阳" to "辽宁",
        "大连" to "辽宁",
        "哈尔滨" to "黑龙江",
        "长春" to "吉林",
        "石家庄" to "河北",
        "太原" to "山西",
        "兰州" to "甘肃",
        "乌鲁木齐" to "新疆",
        "拉萨" to "西藏",
        "呼和浩特" to "内蒙古",
        "银川" to "宁夏",
        "西宁" to "青海",
        "海口" to "海南",
    )

    /**
     * 34 个标准省级行政区（下拉选单与时效识别共用的单一事实来源）。
     */
    val STANDARD_PROVINCES: List<String> = listOf(
        "北京", "上海", "天津", "重庆", "广东", "浙江", "江苏", "四川", "湖南", "湖北",
        "陕西", "河南", "山东", "安徽", "福建", "江西", "云南", "贵州", "广西", "辽宁",
        "黑龙江", "吉林", "河北", "山西", "甘肃", "新疆", "西藏", "内蒙古", "宁夏", "青海",
        "海南", "香港", "澳门", "台湾",
    )

    private val PROVINCE_NAMES = STANDARD_PROVINCES

    private val REMOTE_PROVINCES = setOf("新疆", "西藏", "青海", "内蒙古", "宁夏", "甘肃", "海南")

    /** 从任意文本（省份 / 城市 / 「浙江杭州」）中解析省份；无法识别返回 null。 */
    fun provinceOf(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        PROVINCE_NAMES.firstOrNull { text.contains(it) }?.let { return it }
        val city = CITY_TO_PROVINCE.keys
            .filter { text.contains(it) }
            .maxByOrNull { it.length }
        return city?.let { CITY_TO_PROVINCE[it] }
    }

    /** 同省 / 跨省 / 偏远；任一省份无法识别时返回 null，由用户手动点选。 */
    fun tierOf(origin: String?, destination: String?): DistanceTier? {
        val from = provinceOf(origin) ?: return null
        val to = provinceOf(destination) ?: return null
        return when {
            from == to -> DistanceTier.SAME_PROVINCE
            to in REMOTE_PROVINCES -> DistanceTier.REMOTE
            else -> DistanceTier.CROSS_PROVINCE
        }
    }

    fun estimate(
        shipEpochDay: Long,
        courier: CourierType,
        tier: DistanceTier,
    ): DeliveryEtaWindow {
        val (start, end) = when (courier) {
            CourierType.SF_EXPRESS_COLD -> when (tier) {
                DistanceTier.SAME_PROVINCE -> 1 to 2
                DistanceTier.CROSS_PROVINCE -> 2 to 3
                DistanceTier.REMOTE -> 3 to 5
            }
            CourierType.SF_STANDARD_JD -> when (tier) {
                DistanceTier.SAME_PROVINCE -> 2 to 3
                DistanceTier.CROSS_PROVINCE -> 3 to 4
                DistanceTier.REMOTE -> 4 to 6
            }
            CourierType.STANDARD -> when (tier) {
                DistanceTier.SAME_PROVINCE -> 3 to 4
                DistanceTier.CROSS_PROVINCE -> 4 to 6
                DistanceTier.REMOTE -> 6 to 9
            }
        }
        return DeliveryEtaWindow(shipEpochDay + start, shipEpochDay + end)
    }
}
