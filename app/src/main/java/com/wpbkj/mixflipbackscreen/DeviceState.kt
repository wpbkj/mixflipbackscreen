// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * 通过 device_state 覆盖把手机置于 OPENED_PRESENTATION(5) 状态，
 * 从而同时点亮内外屏。优先尝试免 root 的 cmd，失败后回退 su。
 */
object DeviceState {
    private const val TAG = "OuterTest"

    data class Result(val ok: Boolean, val method: String, val message: String)

    private fun exec(vararg args: String, timeoutSec: Long = 5): Triple<Int, String, Boolean> {
        return try {
            val p = ProcessBuilder(*args).redirectErrorStream(true).start()
            val finished = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                p.destroy()
            }
            val out = try {
                p.inputStream.bufferedReader().use { it.readText() }
            } catch (t: Throwable) {
                ""
            }
            if (!finished) Triple(-1, out, false) else Triple(p.exitValue(), out, true)
        } catch (t: Throwable) {
            Triple(-1, t.toString(), false)
        }
    }

    fun query(): String =
        exec("cmd", "device_state", "print-state").second.trim().lines().lastOrNull()?.trim().orEmpty()

    fun setConcurrent(): Result {
        val direct = exec("cmd", "device_state", "state", "5")
        Log.i(TAG, "direct state 5 exit=${direct.first} out=${direct.second}")
        if (direct.third && direct.first == 0 && query() == "5") {
            return Result(true, "direct", direct.second)
        }
        val su = exec("su", "-c", "cmd device_state state 5", timeoutSec = 20)
        Log.i(TAG, "su state 5 exit=${su.first} out=${su.second}")
        if (su.third && su.first == 0 && query() == "5") {
            return Result(true, "su", su.second)
        }
        return Result(
            false,
            "none",
            "direct=${direct.first}:${direct.second.trim()} su=${su.first}:${su.second.trim()}"
        )
    }

    fun reset(): Result {
        val direct = exec("cmd", "device_state", "state", "reset")
        if (direct.third && direct.first == 0) return Result(true, "direct", direct.second)
        val su = exec("su", "-c", "cmd device_state state reset", timeoutSec = 5)
        return Result(su.third && su.first == 0, "su", su.second)
    }
}
