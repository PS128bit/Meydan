package com.supernova.meydan.data.remote

import android.content.Context
import android.net.Uri
import com.android.volley.DefaultRetryPolicy
import com.android.volley.NetworkResponse
import com.android.volley.Request
import com.android.volley.RequestQueue
import com.android.volley.VolleyError
import com.android.volley.toolbox.RequestFuture
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import com.supernova.meydan.data.Session
import org.json.JSONObject
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A failed API call. [code] is the "error" from the server (see API.md), e.g. SLOT_TAKEN. */
class ApiException(val status: Int, val code: String, message: String) : Exception(message) {
    /** No answer at all: offline, wrong server address, or XAMPP not running. */
    val isNetwork: Boolean get() = status == 0
    /** The server refused it for good (don't retry): validation, conflict, forbidden. */
    val isRejected: Boolean get() = status in 400..499 && status != 401 && status != 408 && status != 429
}

/**
 * Talks to the PHP Web API (backend/meydan_api) with Volley.
 * Every response looks like {"success":true,"data":{...},"server_time":"..."}.
 *
 * get()/post() are asynchronous (results arrive on the main thread) and are
 * used by screens. getSync()/postSync() block and are used by the background
 * sync (SyncEngine), which already runs off the main thread.
 */
object Api {

    private lateinit var queue: RequestQueue

    fun init(context: Context) {
        queue = Volley.newRequestQueue(context.applicationContext)
    }

    /** Full image URL for a path like "uploads/venues/x.jpg" (or a local file path, returned as is). */
    fun imageUrl(path: String?): String? = when {
        path == null -> null
        path.startsWith("http") || path.startsWith("/") -> path
        else -> Session.baseUrl + path
    }

    // ------------------------------------------------------------- async

    fun get(path: String, params: Map<String, Any?> = emptyMap(), onOk: (JSONObject) -> Unit, onError: (ApiException) -> Unit) {
        queue.add(request(Request.Method.GET, path, params, { onOk(it) }, onError))
    }

    fun post(path: String, params: Map<String, Any?> = emptyMap(), onOk: (JSONObject) -> Unit, onError: (ApiException) -> Unit) {
        queue.add(request(Request.Method.POST, path, params, { onOk(it) }, onError))
    }

    // ------------------------------------------------------------- blocking (sync worker only)

    /** Returns the whole response (data + server_time). Throws ApiException. */
    fun getSync(path: String, params: Map<String, Any?> = emptyMap()): JSONObject = blocking(Request.Method.GET, path, params)

    fun postSync(path: String, params: Map<String, Any?> = emptyMap()): JSONObject = blocking(Request.Method.POST, path, params)

    private fun blocking(method: Int, path: String, params: Map<String, Any?>): JSONObject {
        val future = RequestFuture.newFuture<String>()
        val req = object : StringRequest(method, url(method, path, params), future, future) {
            override fun getParams(): MutableMap<String, String> = formParams(method, params)
            override fun getHeaders(): MutableMap<String, String> = headers()
        }
        val big = params.values.any { it is String && it.length > 50_000 }
        req.setRetryPolicy(DefaultRetryPolicy(if (big) TIMEOUT_MS * 3 else TIMEOUT_MS, 0, 1f))
        req.setShouldCache(false)
        future.setRequest(queue.add(req))
        try {
            return parse(future.get(TIMEOUT_MS * 3L, TimeUnit.MILLISECONDS))
        } catch (e: ExecutionException) {
            throw toApiException(e.cause as? VolleyError)
        } catch (e: TimeoutException) {
            throw ApiException(0, "NETWORK", "The server took too long to answer")
        } catch (e: InterruptedException) {
            throw ApiException(0, "NETWORK", "Sync was interrupted")
        }
    }

    // ------------------------------------------------------------- helpers

    private const val TIMEOUT_MS = 15_000

    private fun request(
        method: Int, path: String, params: Map<String, Any?>,
        onOk: (JSONObject) -> Unit, onError: (ApiException) -> Unit,
    ): StringRequest {
        val req = object : StringRequest(method, url(method, path, params),
            { body ->
                try {
                    onOk(parse(body))
                } catch (e: ApiException) {
                    onError(e)
                }
            },
            { err -> onError(toApiException(err)) }) {
            override fun getParams(): MutableMap<String, String> = formParams(method, params)
            override fun getHeaders(): MutableMap<String, String> = headers()
        }
        // Photos (Base64) take longer to send.
        val big = params.values.any { it is String && it.length > 50_000 }
        req.setRetryPolicy(DefaultRetryPolicy(if (big) TIMEOUT_MS * 3 else TIMEOUT_MS, 0, 1f))
        req.setShouldCache(false)
        return req
    }

    /** GET puts params in the query string; POST sends them as form fields. */
    private fun url(method: Int, path: String, params: Map<String, Any?>): String {
        val base = Session.baseUrl + path
        if (method != Request.Method.GET) return base
        val b = Uri.parse(base).buildUpon()
        params.forEach { (k, v) -> if (v != null) b.appendQueryParameter(k, v.toString()) }
        return b.build().toString()
    }

    private fun formParams(method: Int, params: Map<String, Any?>): MutableMap<String, String> {
        if (method == Request.Method.GET) return mutableMapOf()
        val out = mutableMapOf<String, String>()
        params.forEach { (k, v) -> if (v != null) out[k] = v.toString() }
        return out
    }

    private fun headers(): MutableMap<String, String> {
        val h = mutableMapOf("Accept" to "application/json")
        Session.token?.let { h["X-Auth-Token"] = it }
        return h
    }

    /** {"success":true,...} → the whole object; {"success":false,...} → ApiException. */
    private fun parse(body: String): JSONObject {
        val json = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw ApiException(500, "SERVER", "The server sent something unexpected. Check the server address.")
        }
        if (!json.optBoolean("success")) {
            throw ApiException(500, json.optString("error", "SERVER"), json.optString("message", "Something went wrong"))
        }
        return json
    }

    private fun toApiException(err: VolleyError?): ApiException {
        val resp: NetworkResponse = err?.networkResponse
            ?: return ApiException(0, "NETWORK", "Can't reach the server. Check your internet connection.")
        val text = try {
            String(resp.data, Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
        return try {
            val j = JSONObject(text)
            ApiException(resp.statusCode, j.optString("error", "SERVER"), j.optString("message", "Something went wrong"))
        } catch (e: Exception) {
            ApiException(resp.statusCode, "SERVER", "Server error (${resp.statusCode})")
        }
    }
}

/** The "data" part of a response. */
val JSONObject.data: JSONObject get() = getJSONObject("data")
