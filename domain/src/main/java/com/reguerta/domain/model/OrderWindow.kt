package com.reguerta.domain.model

import com.reguerta.domain.enums.WeekDay
import com.reguerta.domain.enums.isReservedDayFor
import com.reguerta.domain.enums.toWeekDay
import java.time.LocalDate
import java.time.temporal.IsoFields

enum class OrderPhase { PREVIOUS, RESERVED, OPEN }

data class OrderWindow(val date: LocalDate, val deliveryDay: WeekDay) {
    val phase = with(date.dayOfWeek.toWeekDay()) {
        when {
            this <= deliveryDay -> OrderPhase.PREVIOUS
            isReservedDayFor(deliveryDay) -> OrderPhase.RESERVED
            else -> OrderPhase.OPEN
        }
    }

    val week: Int = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
}
