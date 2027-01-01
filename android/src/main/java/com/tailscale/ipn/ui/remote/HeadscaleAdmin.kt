// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.remote

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Minimal client for the self-hosted Headscale control plane. The Android client itself has no way
 * to remove a node from the tailnet, so device removal goes straight to the control server's REST
 * API. Nodes are matched by their tailnet IP because that is what the local netmap exposes.
 */
object HeadscaleAdmin {

  // Self-hosted control plane. The key is scoped to this private tailnet only.
  private const val BASE_URL = "https://hs.camzy.tech:44338"
  private const val API_KEY = "hskey-api-c1PBan9o5AS8-TrhnXa_D5qEAN25OjYRek2Xh3xgS2fBz-WeWeYr5_ltlnSbIKc5i3xrNTzm-yU3A"

  data class NodeRef(val id: String, val name: String, val ips: List<String>)

  fun listNodes(): List<NodeRef> {
    val body = request("GET", "/api/v1/node")
    val nodes = JSONObject(body).optJSONArray("nodes") ?: return listOf()
    val result = mutableListOf<NodeRef>()
    for (i in 0 until nodes.length()) {
      val node = nodes.optJSONObject(i) ?: continue
      val ips = mutableListOf<String>()
      node.optJSONArray("ipAddresses")?.let { arr ->
        for (j in 0 until arr.length()) ips.add(arr.optString(j))
      }
      result.add(
          NodeRef(
              id = node.optString("id"),
              name = node.optString("name"),
              ips = ips,
          )
      )
    }
    return result
  }

  /** Deletes the node whose tailnet address is [ip]. Returns the node name that was removed. */
  fun deleteNodeByIp(ip: String): String {
    val target =
        listNodes().firstOrNull { node -> node.ips.any { it.substringBefore('/') == ip } }
            ?: error("控制服务器上找不到地址为 $ip 的设备（可能已经移除）")
    request("DELETE", "/api/v1/node/${target.id}")
    return target.name
  }

  private fun request(method: String, path: String): String {
    val connection = URL(BASE_URL + path).openConnection() as HttpURLConnection
    try {
      connection.requestMethod = method
      connection.connectTimeout = 15000
      connection.readTimeout = 20000
      connection.setRequestProperty("Authorization", "Bearer $API_KEY")
      connection.setRequestProperty("Accept", "application/json")
      val code = connection.responseCode
      val stream = if (code in 200..299) connection.inputStream else connection.errorStream
      val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
      if (code !in 200..299) {
        error("控制服务器返回 $code：${body.take(200)}")
      }
      return body
    } finally {
      connection.disconnect()
    }
  }
}
