// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.Session
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Runs one-shot commands over the SSH connection. The self-hosted servers we talk to only expose an
 * interactive shell (no SFTP subsystem), so the file manager is built on top of `find`, `cat` and
 * `rm` instead of `ChannelSftp`.
 */
object RemoteShell {

  data class Result(val exit: Int, val stdout: ByteArray, val stderr: String) {
    val text: String
      get() = String(stdout, Charsets.UTF_8)

    fun requireOk(): Result {
      if (exit != 0) error(stderr.ifBlank { "命令执行失败（退出码 $exit）" }.trim().take(300))
      return this
    }
  }

  fun exec(
      session: Session,
      command: String,
      stdin: ByteArray? = null,
      timeoutMs: Int = 30000,
  ): Result {
    val channel = session.openChannel("exec") as ChannelExec
    val out = ByteArrayOutputStream()
    val err = ByteArrayOutputStream()
    try {
      channel.setCommand(command)
      channel.setErrStream(err, false)
      if (stdin != null) channel.setInputStream(ByteArrayInputStream(stdin))
      channel.connect(timeoutMs)
      val input = channel.inputStream
      val buffer = ByteArray(8192)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
      }
      // Wait for the exit status to be delivered.
      var waited = 0
      while (!channel.isClosed && waited < timeoutMs) {
        Thread.sleep(20)
        waited += 20
      }
      return Result(channel.exitStatus, out.toByteArray(), err.toString("UTF-8"))
    } finally {
      runCatching { channel.disconnect() }
    }
  }

  private fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

  data class RawEntry(val name: String, val isDir: Boolean, val size: Long)

  /** Lists one directory. Uses `find -printf` so names with spaces survive intact. */
  fun list(session: Session, path: String): List<RawEntry> {
    val cmd =
        "cd ${quote(path)} 2>/dev/null && find . -mindepth 1 -maxdepth 1 -printf '%y\\t%s\\t%f\\n' 2>/dev/null"
    val result = exec(session, cmd)
    if (result.exit != 0) {
      error(result.stderr.ifBlank { "无法进入目录 $path" }.trim().take(200))
    }
    return result.text
        .lineSequence()
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
          val parts = line.split("\t")
          if (parts.size < 3) null
          else RawEntry(parts[2], parts[0] == "d", parts[1].toLongOrNull() ?: 0L)
        }
        .toList()
  }

  fun home(session: Session): String {
    val result = exec(session, "printf '%s' \"\$HOME\"")
    val home = result.text.trim()
    return if (home.startsWith("/")) home else "/"
  }

  fun readFile(session: Session, path: String): ByteArray =
      exec(session, "cat -- ${quote(path)}").requireOk().stdout

  fun writeFile(session: Session, path: String, data: ByteArray) {
    exec(session, "cat > ${quote(path)}", stdin = data).requireOk()
  }

  fun remove(session: Session, path: String, isDir: Boolean) {
    val cmd = if (isDir) "rm -rf -- ${quote(path)}" else "rm -f -- ${quote(path)}"
    exec(session, cmd).requireOk()
  }
}
