// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

private const val MAX_LINES = 3000

class SshViewModel : ViewModel() {

  private val _target = MutableStateFlow(SshStore.lastTarget)
  val target: StateFlow<SshTarget> = _target

  private val _lines = MutableStateFlow<List<String>>(listOf())
  val lines: StateFlow<List<String>> = _lines

  private val _connected = MutableStateFlow(false)
  val connected: StateFlow<Boolean> = _connected

  private val _busy = MutableStateFlow(false)
  val busy: StateFlow<Boolean> = _busy

  private val _error = MutableStateFlow<String?>(null)
  val error: StateFlow<String?> = _error

  private var session: Session? = null
  private var channel: ChannelShell? = null
  private var shellIn: InputStream? = null
  private var shellOut: OutputStream? = null
  private var readerJob: Job? = null

  fun setTarget(target: SshTarget) {
    _target.value = target
  }

  /** Called when entering the terminal for a specific device. */
  fun prepareFor(host: String) {
    _target.value = SshStore.forHost(host)
  }

  fun connect() {
    if (_busy.value || _connected.value) return
    val target = _target.value
    if (!target.isValid) {
      _error.value = "请填写主机、用户名以及密码或私钥"
      return
    }
    _busy.value = true
    _error.value = null
    viewModelScope.launch {
      val result = runCatching { withContext(Dispatchers.IO) { openShell(target) } }
      result.onFailure {
        val raw = it.message ?: "连接失败"
        _error.value =
            if (raw.contains("Auth fail") || raw.contains("Auth cancel"))
                "认证失败。首次连接请填写密码，连上后会自动安装免密公钥；也可以手动把本机公钥加到服务器的 ~/.ssh/authorized_keys。"
            else raw
        closeQuietly()
      }
      _busy.value = false
    }
  }

  private fun openShell(target: SshTarget) {
    val s = SshConnection.openAuto(target)
    val ch = s.openChannel("shell") as ChannelShell
    ch.setPtyType("xterm")
    val input = ch.inputStream
    val output = ch.outputStream
    ch.connect(15000)
    // A password login authorises us to install the device key, after which key auth is used.
    if (target.password.isNotEmpty() && !SshKeyStore.isInstalled(target.host, target.user)) {
      SshConnection.installPublicKey(s).fold(
          onSuccess = {
            SshKeyStore.markInstalled(target.host, target.user)
            appendText("[已把本机公钥写入 authorized_keys，以后免密登录]\n")
          },
          onFailure = { appendText("[公钥安装失败：${it.message}]\n") },
      )
    }
    session = s
    channel = ch
    shellIn = input
    shellOut = output
    SshStore.lastTarget = target.copy(password = "", privateKey = SshKeyStore.privateKeyPem())
    _connected.value = true
    appendText("已连接到 ${target.user}@${target.host}:${target.portNumber}\n")
    readerJob = viewModelScope.launch(Dispatchers.IO) { readLoop() }
  }

  private fun readLoop() {
    val buffer = ByteArray(4096)
    val pending = StringBuilder()
    try {
      while (true) {
        val read = shellIn?.read(buffer) ?: -1
        if (read <= 0) break
        pending.append(String(buffer, 0, read, Charsets.UTF_8))
        val text = pending.toString()
        val cut = text.lastIndexOf('\n')
        if (cut >= 0) {
          appendText(text.substring(0, cut + 1))
          pending.clear()
          pending.append(text.substring(cut + 1))
        }
      }
    } catch (_: Exception) {
      // Stream closed; the connection state is updated in the finally block.
    } finally {
      if (_connected.value) {
        appendText("\n[连接已关闭]\n")
      }
      _connected.value = false
    }
  }

  fun send(command: String) {
    val output = shellOut ?: return
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        output.write((command + "\n").toByteArray())
        output.flush()
      }
    }
  }

  fun sendControl(c: Char) {
    val output = shellOut ?: return
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        output.write(c.code)
        output.flush()
      }
    }
  }

  fun clear() {
    _lines.value = listOf()
  }

  fun disconnect() {
    readerJob?.cancel()
    readerJob = null
    runCatching { channel?.disconnect() }
    runCatching { session?.disconnect() }
    channel = null
    session = null
    shellIn = null
    shellOut = null
    _connected.value = false
  }

  private fun closeQuietly() {
    runCatching { channel?.disconnect() }
    runCatching { session?.disconnect() }
    channel = null
    session = null
    shellIn = null
    shellOut = null
    _connected.value = false
  }

  private fun appendText(text: String) {
    val cleaned = SshConnection.clean(text)
    if (cleaned.isEmpty()) return
    val incoming = cleaned.split("\n").dropLastWhile { it.isEmpty() }
    val combined = _lines.value + incoming
    _lines.value = if (combined.size > MAX_LINES) combined.takeLast(MAX_LINES) else combined
  }

  override fun onCleared() {
    disconnect()
    super.onCleared()
  }
}
