// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import com.jcraft.jsch.ChannelExec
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

  /**
   * Appends our public key to the remote `~/.ssh/authorized_keys` so that later logins can use key
   * auth only. Runs over an exec channel on an already authenticated session.
   */
  fun installPublicKey(session: Session): Result<Unit> = runCatching {
    val pub = SshKeyStore.publicKeyLine()
    if (pub.isBlank()) error("本机密钥还没生成")
    val quoted = pub.replace("'", "'\\''")
    val command =
        "mkdir -p ~/.ssh && chmod 700 ~/.ssh && touch ~/.ssh/authorized_keys && " +
            "(grep -qF '$quoted' ~/.ssh/authorized_keys || echo '$quoted' >> ~/.ssh/authorized_keys) && " +
            "chmod 600 ~/.ssh/authorized_keys && echo INSTALLED_OK"
    val channel = session.openChannel("exec") as ChannelExec
    channel.setCommand(command)
    val input = channel.inputStream
    channel.connect(15000)
    val output = input.bufferedReader().use { it.readText() }
    channel.disconnect()
    if (!output.contains("INSTALLED_OK")) error("服务器拒绝了公钥安装：${output.trim().take(200)}")
    Unit
  }

  /** Removes the escape sequences a remote shell emits so the output stays readable. */
  private val ansi = Regex("\u001B\\[[0-9;?]*[A-Za-z]")
  private val osc = Regex("\u001B\\][^\u0007]*\u0007")

  fun clean(text: String): String =
      text.replace(osc, "").replace(ansi, "").replace("\r", "").replace("\u0007", "")
}
