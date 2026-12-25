package com.alarmour.model

/** How the ringing alarm must be turned off. */
enum class DismissMode { BASIC, MATH, SEQUENCE }

enum class Difficulty { EASY, MEDIUM, HARD }

/**
 * One alarm.
 *
 * @param days bit mask of repeat days, bit 0 = Monday … bit 6 = Sunday. 0 means "ring once".
 * @param groupId the [AlarmGroup] it belongs to, or null when ungrouped.
 * @param mathProblems how many math problems must be solved in a row (MATH mode only).
 * @param volume ringing volume, percent of the phone's maximum alarm volume.
 * @param quickAt for a [QuickAlarm], the exact moment (epoch ms) it rings; null for ordinary alarms.
 */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    val days: Int = 0,
    val enabled: Boolean = true,
    val groupId: Int? = null,
    val mode: DismissMode = DismissMode.BASIC,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val mathProblems: Int = DEFAULT_MATH_PROBLEMS,
    val volume: Int = DEFAULT_VOLUME,
    val quickAt: Long? = null,
) {
    val repeats: Boolean get() = days != 0
    val isQuick: Boolean get() = quickAt != null

    fun repeatsOn(dayIndexMondayZero: Int): Boolean = days and (1 shl dayIndexMondayZero) != 0

    companion object {
        const val MIN_MATH_PROBLEMS = 1
        const val MAX_MATH_PROBLEMS = 10
        const val DEFAULT_MATH_PROBLEMS = 3
        const val MIN_VOLUME = 10
        const val MAX_VOLUME = 100
        const val VOLUME_STEP = 10
        const val DEFAULT_VOLUME = 80
    }
}

/** A named set of alarms with a master switch. */
data class AlarmGroup(
    val id: Int,
    val name: String,
    val enabled: Boolean = true,
)

/**
 * Everything the app stores. Pure value: every edit returns a new state, which keeps
 * the "is this alarm actually armed?" rule in one place and easy to test.
 */
data class AlarmState(
    val alarms: List<Alarm> = emptyList(),
    val groups: List<AlarmGroup> = emptyList(),
) {
    fun group(id: Int?): AlarmGroup? = id?.let { gid -> groups.firstOrNull { it.id == gid } }

    fun alarm(id: Int): Alarm? = alarms.firstOrNull { it.id == id }

    /**
     * An alarm rings only when its own switch is on AND its group's switch (if any) is on.
     * Turning a group off therefore silences all of its alarms without forgetting which
     * ones were individually on; turning it back on restores exactly those.
     */
    fun isArmed(alarm: Alarm): Boolean = alarm.enabled && (group(alarm.groupId)?.enabled ?: true)

    fun armedAlarms(): List<Alarm> = alarms.filter(::isArmed)

    fun alarmsInGroup(groupId: Int?): List<Alarm> =
        alarms.filter { it.groupId == groupId && !it.isQuick }.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))

    /** Quick alarms still counting down, soonest first. */
    fun quickAlarms(): List<Alarm> = alarms.filter { it.isQuick && it.enabled }.sortedBy { it.quickAt }

    fun nextId(): Int = (alarms.maxOfOrNull { it.id } ?: 0) + 1

    fun nextGroupId(): Int = (groups.maxOfOrNull { it.id } ?: 0) + 1

    fun upsert(alarm: Alarm): AlarmState =
        if (alarms.any { it.id == alarm.id }) copy(alarms = alarms.map { if (it.id == alarm.id) alarm else it })
        else copy(alarms = alarms + alarm)

    fun removeAlarm(id: Int): AlarmState = copy(alarms = alarms.filterNot { it.id == id })

    fun upsertGroup(group: AlarmGroup): AlarmState =
        if (groups.any { it.id == group.id }) copy(groups = groups.map { if (it.id == group.id) group else it })
        else copy(groups = groups + group)

    /**
     * The group's master switch. Switching a group on when every alarm in it is off would
     * change nothing, so in that case all of its alarms are switched on too.
     */
    fun setGroupEnabled(groupId: Int, enabled: Boolean): AlarmState {
        val next = copy(groups = groups.map { if (it.id == groupId) it.copy(enabled = enabled) else it })
        val members = alarms.filter { it.groupId == groupId }
        return if (enabled && members.isNotEmpty() && members.none { it.enabled }) {
            next.copy(alarms = alarms.map { if (it.groupId == groupId) it.copy(enabled = true) else it })
        } else {
            next
        }
    }

    /** Deleting a group keeps its alarms; they become ungrouped. */
    fun removeGroup(groupId: Int): AlarmState = copy(
        groups = groups.filterNot { it.id == groupId },
        alarms = alarms.map { if (it.groupId == groupId) it.copy(groupId = null) else it },
    )
}
