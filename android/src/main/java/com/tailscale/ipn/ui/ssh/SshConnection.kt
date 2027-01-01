// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.util.Properties

/** Shared JSch plumbing for the terminal and the file manager. */
object SshConnection {

  fun open(target: SshTarget, timeoutMs: Int = 15000): Session {
    val jsch = JSch()
    if (target.usesKey) {
      jsch.addIdentity("tailscale-ui-key", target.privateKey.toByteArray(), null, null)
    }
    val session = jsch.getSession(target.user, target.host, target.portNumber)
    if (target.password.isNotEmpty()) {
      session.setPassword(target.password)
    }
    val config = Properties()
    // The tailnet is already an authenticated network, so host keys are not pinned here.
    config["StrictHostKeyChecking"] = "no"
    config["PreferredAuthentications"] =
        if (target.usesKey) "publickey,password,keyboard-interactive"
        else "password,keyboard-interactive,publickey"
    session.setConfig(config)
    session.connect(timeoutMs)
    return session
  }

  /** Removes the escape sequences a remote shell emits so the output stays readable. */
  private val ansi = Regex("\u001B\\[[0-9;?]*[A-Za-z]")
  private val osc = Regex("\u001B\\][^\u0007]*\u0007")

  fun clean(text: String): String =
      text.replace(osc, "").replace(ansi, "").replace("\r", "").replace("\u0007", "")
}
