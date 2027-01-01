// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import com.tailscale.ipn.App
import java.io.File

/** Where to connect: a tailnet node, or any reachable host. */
data class SshTarget(
    val host: String = "100.64.0.1",
    val port: String = "22",
    val user: String = "root",
    val password: String = "",
    val privateKey: String = "",
) {
  val portNumber: Int
    get() = port.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 22

  val usesKey: Boolean
    get() = privateKey.isNotBlank()

  val isValid: Boolean
    get() = host.isNotBlank() && user.isNotBlank() && (password.isNotEmpty() || usesKey)
}

/**
 * Keeps the last used credentials so that moving from the terminal to the file manager does not
 * require typing them again. Credentials live in memory only and are never written to disk.
 */
object SshStore {
  var lastTarget: SshTarget = SshTarget()

  /**
   * A target pre-filled for [host] that already carries this device's private key, so tapping a
   * device's SSH entry lands on a passwordless login once the key is installed.
   */
  fun forHost(host: String, user: String = "root"): SshTarget {
    val clean = host.trim().substringBefore('/')
    val key = SshKeyStore.privateKeyPem()
    val last = lastTarget
    if (last.host == clean) return last.copy(privateKey = key, password = "")
    val port = ports[clean] ?: "22"
    return SshTarget(host = clean, user = user, port = port, password = "", privateKey = key)
  }

  private val ports = mutableMapOf<String, String>()

  fun rememberPort(host: String, port: Int) {
    ports[host.trim().substringBefore('/')] = port.toString()
  }

  fun rememberedPort(host: String): Int? =
      ports[host.trim().substringBefore('/')]?.toIntOrNull()

  fun keyInstalled(target: SshTarget): Boolean =
      SshKeyStore.isInstalled(target.host.trim(), target.user.trim())

  /** App-private directory used for both downloads and uploads. */
  val transferDir: File
    get() {
      val app = App.get()
      val base = app.getExternalFilesDir(null) ?: app.filesDir
      return File(base, "sftp").apply { mkdirs() }
    }
}
