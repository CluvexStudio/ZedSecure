package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.domain.config.AutoSelectTags
import dev.cluvex.zedsecure.domain.config.XrayJsonBuilder

object TrafficTags {
    private val NOT_A_METER =
        setOf("direct", "block", "blocked", "dns-out", "dns_out", "api", "fragment", XrayJsonBuilder.CHAIN_OUT_TAG)

    fun pick(moved: Map<String, LongArray>): Pair<Long, Long> {
        val members = moved.filterKeys(AutoSelectTags::isMember)
        val main = members.ifEmpty { moved.filterKeys { it == AutoSelectTags.GROUP } }.values
        val down = main.sumOf { it[0] }
        val up = main.sumOf { it[1] }
        if (down != 0L || up != 0L) return down to up
        val busiest = moved.filterKeys { it !in NOT_A_METER }.values.maxByOrNull { it[0] + it[1] } ?: return 0L to 0L
        return busiest[0] to busiest[1]
    }
}
