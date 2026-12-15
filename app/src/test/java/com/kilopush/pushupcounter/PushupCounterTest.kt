package com.pushcounter.pushupcounter

import com.pushcounter.pushupcounter.ml.PushupCounter
import org.junit.Assert.assertEquals
import org.junit.Test

class PushupCounterTest {

    @Test
    fun `counts only DOWN then UP`() {
        val counter = PushupCounter()
        assertEquals(0, counter.update(PushupCounter.UP))
        assertEquals(0, counter.update(PushupCounter.MIDDLE))
        assertEquals(0, counter.update(PushupCounter.DOWN))
        assertEquals(PushupCounter.State.DOWN, counter.state)
        assertEquals(0, counter.update(PushupCounter.MIDDLE))
        assertEquals(1, counter.update(PushupCounter.UP))
        assertEquals(PushupCounter.State.WAITING_DOWN, counter.state)
        // UP دوم بدون DOWN نباید بشمارد
        assertEquals(1, counter.update(PushupCounter.UP))
        assertEquals(1, counter.update(PushupCounter.DOWN))
        assertEquals(2, counter.update(PushupCounter.UP))
    }

    @Test
    fun `reset returns to initial state`() {
        val counter = PushupCounter()
        counter.update(PushupCounter.DOWN)
        counter.update(PushupCounter.UP)
        counter.update(PushupCounter.DOWN)
        counter.reset()
        assertEquals(0, counter.count)
        assertEquals(PushupCounter.State.WAITING_DOWN, counter.state)
    }
}
