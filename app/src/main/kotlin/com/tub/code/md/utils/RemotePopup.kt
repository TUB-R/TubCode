package com.tub.code.md.utils

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 远程弹窗（零第三方依赖：HttpURLConnection + org.json）
 *
 * 远端数据来源：仓库根目录 popup.json，只走 gh-proxy：
 *   https://gh-proxy.org/https://raw.githubusercontent.com/TUB-R/TubCode/main/popup.json
 * fetch() 返回 FetchResult：Show 就弹（toast 非空时同时 Toast）；Skip 不弹并 Toast message；Silent 不弹也不提示。
 *
 * popup.json 结构：
 * {
 *   "id": "notice-01",              // 弹窗 ID（数字或英文都行）
 *   "enabled": true,                // false 不弹
 *   "title": "提示",
 *   "content": "……",                // 字符串或字符串数组
 *   "toast": "……",                  // 可选：弹窗出现时同时 Toast 的提示文字
 *   "dismissible": true,            // 点空白处 / 返回键能否关闭
 *   "buttonCountdown": 0,           // 按钮倒计时秒数，0 = 不倒计时
 *   "options": [
 *     { "text": "去看看", "action": "url", "url": "https://..." },
 *     { "text": "不再提醒", "action": "never" },
 *     { "text": "知道了", "action": "none" }
 *   ]
 * }
 *
 * 选项 action：url 跳转浏览器 / none 只关弹窗 / never 关掉并记住 id（不再提醒）。
 * 记住的 id 与云端 id 相同 → 不再弹；云端 id 变了 → 清掉旧记录，重新弹。
 */
object RemotePopup {

    private const val REPO = "TUB-R/TubCode"
    private const val BRANCH = "main"
    private const val POPUP_JSON_URL =
        "https://gh-proxy.org/https://raw.githubusercontent.com/$REPO/$BRANCH/popup.json"

    private const val PREFS = "remote_popup"
    private const val KEY_DISMISSED_ID = "dismissed_id"

    /** 弹窗按钮支持的动作 */
    object Action {
        /** 只关闭弹窗 */
        const val NONE = "none"

        /** 调起浏览器打开 url */
        const val URL = "url"

        /** 关闭弹窗并记住这个 id（不再提醒） */
        const val NEVER = "never"
    }

    /** 弹窗里的单个选项 */
    data class PopupOption(
        val text: String,
        val action: String = Action.NONE,
        val url: String = ""
    )

    /** 云端下发的弹窗 */
    data class Popup(
        val id: String,
        val title: String,
        val content: String,
        val options: List<PopupOption>,
        val dismissible: Boolean = true,
        val countdownSeconds: Int = 0,
        val toast: String = ""
    )

    /** 拉取结果：Show = 要弹的弹窗；Skip = 不弹并 Toast；Silent = 不弹也不提示 */
    sealed class FetchResult {
        data class Show(val popup: Popup) : FetchResult()
        data class Skip(val message: String) : FetchResult()
        object Silent : FetchResult()
    }

    /**
     * 拉取云端弹窗。任何异常都不会抛，统一变成 Skip 提示。
     * 必须在协程中调用（内部已切到 IO 线程）。
     */
    suspend fun fetch(context: Context): FetchResult = withContext(Dispatchers.IO) {
        try {
            val raw = httpGet(POPUP_JSON_URL)
                ?: return@withContext FetchResult.Skip("远程弹窗无法解析")

            val trimmed = raw.trim().removePrefix("\uFEFF").trim()
            if (!trimmed.startsWith("{")) {
                return@withContext FetchResult.Skip("远程弹窗无法解析")
            }
            val json = JSONObject(trimmed)

            // 云端主动关闭弹窗：不弹也不提示
            if (!json.optBoolean("enabled", true)) {
                return@withContext FetchResult.Silent
            }

            val id = json.optString("id", "").trim()
            if (id.isEmpty()) {
                return@withContext FetchResult.Skip("远程弹窗无法解析")
            }

            val prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val dismissedId = prefs.getString(KEY_DISMISSED_ID, null)

            // 这个 id 已经点过“不再提醒” → 不弹
            if (dismissedId == id) {
                return@withContext FetchResult.Skip("不再提醒-弹窗未变动")
            }

            // 云端 id 变了 → 清掉旧记录，重新弹
            if (!dismissedId.isNullOrEmpty()) {
                prefs.edit().remove(KEY_DISMISSED_ID).apply()
            }

            FetchResult.Show(parse(json, id))
        } catch (e: Exception) {
            FetchResult.Skip("远程弹窗无法解析")
        }
    }

    /** 点了“不再提醒”：记住这个 id */
    fun markDismissed(context: Context, id: String) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISMISSED_ID, id)
            .apply()
    }

    private fun parse(json: JSONObject, id: String): Popup {
        val title = json.optString("title", "").trim().ifBlank { "提示" }
        val content = readContent(json.opt("content"))

        val dismissible = json.optBoolean("dismissible", true)

        // 按钮倒计时（秒）：0 = 不倒计时，最多 120 秒
        val countdown = json.optInt("buttonCountdown", 0).coerceIn(0, 120)

        val options = mutableListOf<PopupOption>()
        val arr = json.optJSONArray("options")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text", "").trim()
                if (text.isEmpty()) continue
                val actionRaw = o.optString("action", "none").trim().lowercase()
                val url = o.optString("url", "").trim()
                val action = when (actionRaw) {
                    Action.URL, "browser", "open", "link" ->
                        if (url.isNotEmpty()) Action.URL else Action.NONE
                    Action.NEVER, "dontremind", "dont-remind" -> Action.NEVER
                    else -> Action.NONE
                }
                options.add(PopupOption(text, action, if (action == Action.URL) url else ""))
            }
        }

        // 云端没给 / 给空了：给个默认按钮
        if (options.isEmpty()) {
            options.add(PopupOption("知道了", Action.NONE))
        }

        val toast = json.optString("toast", "").trim()

        return Popup(
            id = id,
            title = title,
            content = content,
            options = options,
            dismissible = dismissible,
            countdownSeconds = countdown,
            toast = toast
        )
    }

    /** content 兼容「字符串」和「字符串数组」两种写法 */
    private fun readContent(value: Any?): String = when (value) {
        is JSONArray -> {
            val lines = mutableListOf<String>()
            for (i in 0 until value.length()) {
                val line = value.optString(i)
                if (line.isNotEmpty()) lines.add(line)
            }
            lines.joinToString("\n")
        }
        null, JSONObject.NULL -> ""
        else -> value.toString()
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "TUB-Code-Android")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}