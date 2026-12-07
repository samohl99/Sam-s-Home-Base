package com.homebase.launcher.badges

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Launcher3's badge rules and One UI's counting, fed with plain notification data. */
class BadgeCounterTest {

    private fun n(
        pkg: String = "com.chat",
        user: Long = 0,
        canShowBadge: Boolean = true,
        summary: Boolean = false,
        hasText: Boolean = true,
        ongoing: Boolean = false,
        channel: String? = "messages",
        number: Int = 0,
    ) = BadgeNotification(pkg, user, canShowBadge, summary, hasText, ongoing, channel, number)

    @Test
    fun plainNotification_counts() {
        assertTrue(BadgeCounter.counts(n()))
        assertEquals(mapOf("com.chat#0" to 1), BadgeCounter.countByApp(listOf(n())))
    }

    @Test
    fun badgeTurnedOffForAppOrChannel_isSkipped() {
        assertFalse(BadgeCounter.counts(n(canShowBadge = false)))
    }

    @Test
    fun groupSummary_isSkipped_butItsChildrenCount() {
        val group = listOf(n(summary = true), n(), n(), n())
        assertFalse(BadgeCounter.counts(group[0]))
        assertEquals(mapOf("com.chat#0" to 3), BadgeCounter.countByApp(group))
    }

    @Test
    fun notificationWithoutTitleOrText_isSkipped() {
        assertFalse(BadgeCounter.counts(n(hasText = false)))
    }

    @Test
    fun ongoingOnMiscellaneousChannel_isSkipped_onOtherChannelsCounts() {
        assertFalse(BadgeCounter.counts(n(ongoing = true, channel = "miscellaneous")))
        assertEquals("miscellaneous", BadgeCounter.MISCELLANEOUS_CHANNEL)
        assertTrue(BadgeCounter.counts(n(ongoing = true, channel = "navigation")))
        // A finished (not ongoing) notification on the legacy channel still counts.
        assertTrue(BadgeCounter.counts(n(channel = "miscellaneous")))
    }

    @Test
    fun countsAreKeptApartPerAppAndProfile() {
        val counts = BadgeCounter.countByApp(
            listOf(n(), n(), n(pkg = "com.mail"), n(user = 10), n(pkg = "com.mail", user = 10), n(pkg = "com.mail", user = 10)),
        )
        assertEquals(mapOf("com.chat#0" to 2, "com.mail#0" to 1, "com.chat#10" to 1, "com.mail#10" to 2), counts)
    }

    @Test
    fun oneUiCountsNotifications_launcher3CountsTheirNumbers() {
        val list = listOf(n(number = 5), n(number = 0), n(number = 2), n(summary = true, number = 7))
        // One UI's "Show with number": how many notifications.
        assertEquals(mapOf("com.chat#0" to 3), BadgeCounter.countByApp(list))
        // Launcher3: each notification's number, at least 1; the summary still doesn't count.
        assertEquals(mapOf("com.chat#0" to 8), BadgeCounter.countByApp(list, BadgeCountMode.NOTIFICATION_NUMBERS))
    }

    @Test
    fun nothingToCount_givesEmptyMap() {
        assertEquals(emptyMap<String, Int>(), BadgeCounter.countByApp(emptyList()))
        assertEquals(emptyMap<String, Int>(), BadgeCounter.countByApp(listOf(n(summary = true), n(canShowBadge = false))))
    }
}
