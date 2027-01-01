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

  /** App-private directory used for both downloads and uploads. */
  val transferDir: File
    get() {
      val app = App.get()
      val base = app.getExternalFilesDir(null) ?: app.filesDir
      return File(base, "sftp").apply { mkdirs() }
    }
}
