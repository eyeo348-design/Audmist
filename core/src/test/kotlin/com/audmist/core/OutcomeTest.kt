package com.audmist.core

import java.io.FileNotFoundException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OutcomeTest {
    @Test
    fun successKeepsTheValue() {
        assertEquals(Outcome.Success(4), outcomeOf { 2 }.map { it * 2 })
    }

    @Test
    fun exceptionBecomesAppError() {
        val result = outcomeOf<Int> { throw FileNotFoundException() }
        assertTrue((result as Outcome.Failure).error is AppError.FileNotFound)
    }

    @Test
    fun failureSkipsLaterSteps() {
        val failure: Outcome<Int> = Outcome.Failure(AppError.CorruptedData())
        assertSame(failure, failure.flatMap { Outcome.Success(it + 1) })
    }

    @Test
    fun cancellationIsNotCaught() {
        assertThrows(CancellationException::class.java) {
            outcomeOf { throw CancellationException() }
        }
    }
}
