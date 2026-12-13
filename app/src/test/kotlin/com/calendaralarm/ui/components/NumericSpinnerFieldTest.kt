package com.calendaralarm.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class NumericSpinnerFieldTest {

    @Test
    fun incrementsAndDecrementsWithinBounds() {
        assertEquals(11, stepNumericInput("10", delta = 1, minValue = 0, maxValue = 60))
        assertEquals(9, stepNumericInput("10", delta = -1, minValue = 0, maxValue = 60))
    }

    @Test
    fun clampsAtMinAndMaxBounds() {
        assertEquals(0, stepNumericInput("0", delta = -1, minValue = 0, maxValue = 60))
        assertEquals(1, stepNumericInput("1", delta = -1, minValue = 1, maxValue = 60))
        assertEquals(60, stepNumericInput("60", delta = 1, minValue = 1, maxValue = 60))
    }

    @Test
    fun clampsOutOfRangeTypedValuesBeforeStepping() {
        assertEquals(59, stepNumericInput("999", delta = -1, minValue = 1, maxValue = 60))
        assertEquals(60, stepNumericInput("999", delta = 1, minValue = 1, maxValue = 60))
        assertEquals(2, stepNumericInput("0", delta = 1, minValue = 1, maxValue = 60))
    }

    @Test
    fun handlesEmptyOrBlankInput() {
        assertEquals(1, stepNumericInput("", delta = 1, minValue = 0, maxValue = 60))
        assertEquals(0, stepNumericInput("", delta = -1, minValue = 0, maxValue = 60))
        assertEquals(2, stepNumericInput("", delta = 1, minValue = 1, maxValue = 60))
        assertEquals(1, stepNumericInput("", delta = -1, minValue = 1, maxValue = 60))
    }
}
