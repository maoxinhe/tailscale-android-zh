// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.Session
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64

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

  // A single argv entry is capped at 128 KiB by the remote kernel; base64 grows by 4/3.
  private const val CHUNK_SIZE = 32 * 1024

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

  fun sizeOf(session: Session, path: String): Long {
    val result = exec(session, "stat -c %s -- ${quote(path)}")
    return result.text.trim().toLongOrNull() ?: -1L
  }

  fun readFile(session: Session, path: String): ByteArray {
    val expected = sizeOf(session, path)
    val data = exec(session, "cat -- ${quote(path)}").requireOk().stdout
    if (expected >= 0 && data.size.toLong() != expected) {
      error("下载不完整：期望 $expected 字节，实际 ${data.size} 字节")
    }
    return data
  }

  /**
   * Uploads by appending base64 chunks with `base64 -d`, instead of streaming into `cat`'s stdin.
   * Command output based transfer never depends on the channel's EOF handling, so it cannot hang
   * half way through a file.
   */
  fun writeFile(session: Session, path: String, data: ByteArray) {
    exec(session, ": > ${quote(path)}").requireOk()
    if (data.isEmpty()) return
    for (chunk in data.asList().chunked(CHUNK_SIZE)) {
      val b64 = Base64.getEncoder().encodeToString(chunk.toByteArray())
      exec(session, "printf '%s' '$b64' | base64 -d >> ${quote(path)}").requireOk()
    }
    val written = sizeOf(session, path)
    if (written != data.size.toLong()) {
      error("上传不完整：期望 ${data.size} 字节，服务器上只有 $written 字节")
    }
  }

  fun remove(session: Session, path: String, isDir: Boolean) {
    val cmd = if (isDir) "rm -rf -- ${quote(path)}" else "rm -f -- ${quote(path)}"
    exec(session, cmd).requireOk()
  }
}
