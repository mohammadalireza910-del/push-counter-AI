package com.pushcounter.pushupcounter.ml

/**
 * انتقال دقیق کلاس Python به نام `PushupCounter` (فایل push up counter.txt).
 *
 * منطق بدون هیچ تغییر:
 * - وضعیت اولیه waiting_down است.
 * - دریافت DOWN وضعیت را down می‌کند.
 * - فقط UP بعد از DOWN شمارنده را یک واحد زیاد می‌کند و وضعیت waiting_down می‌شود.
 * - MIDDLE هیچ اثری روی شمارنده ندارد.
 */
class PushupCounter {

    var count: Int = 0
        private set

    var state: State = State.WAITING_DOWN
        private set

    enum class State {
        WAITING_DOWN,
        DOWN
    }

    @Synchronized
    fun update(pred: Int): Int {
        if (pred == DOWN) {
            state = State.DOWN
        } else if (pred == UP && state == State.DOWN) {
            count += 1
            state = State.WAITING_DOWN
        }
        return count
    }

    @Synchronized
    fun reset() {
        count = 0
        state = State.WAITING_DOWN
    }

    companion object {
        const val UP = 0
        const val MIDDLE = 1
        const val DOWN = 2
    }
}

/** نمایش خوانای کلاس خروجی مدل برای UI؛ نگاشت عددی همان نگاشت Python است. */
enum class PushupClass(val label: String) {
    UP("UP"),
    MIDDLE("MIDDLE"),
    DOWN("DOWN");

    companion object {
        fun from(pred: Int): PushupClass? = entries.firstOrNull {
            when (it) {
                UP -> pred == PushupCounter.UP
                MIDDLE -> pred == PushupCounter.MIDDLE
                DOWN -> pred == PushupCounter.DOWN
            }
        }
    }
}
