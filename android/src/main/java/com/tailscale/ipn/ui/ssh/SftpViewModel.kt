// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SftpEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
)

class SftpViewModel : ViewModel() {

  private val _target = MutableStateFlow(SshStore.lastTarget)
  val target: StateFlow<SshTarget> = _target

  private val _cwd = MutableStateFlow("/")
  val cwd: StateFlow<String> = _cwd

  private val _entries = MutableStateFlow<List<SftpEntry>>(listOf())
  val entries: StateFlow<List<SftpEntry>> = _entries

  private val _connected = MutableStateFlow(false)
  val connected: StateFlow<Boolean> = _connected

  private val _busy = MutableStateFlow(false)
  val busy: StateFlow<Boolean> = _busy

  private val _message = MutableStateFlow<String?>(null)
  val message: StateFlow<String?> = _message

  private val _error = MutableStateFlow<String?>(null)
  val error: StateFlow<String?> = _error

  private var session: Session? = null

  fun setTarget(target: SshTarget) {
    _target.value = target
  }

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
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val opened = SshConnection.openAuto(target)
              val home = runCatching { RemoteShell.home(opened) }.getOrElse { "/" }
              opened to home
            }
          }
      result
          .onSuccess { pair ->
            session = pair.first
            SshStore.lastTarget = target.copy(password = "", privateKey = SshKeyStore.privateKeyPem())
            _connected.value = true
            loadPath(pair.second)
          }
          .onFailure {
            val raw = it.message ?: "连接失败"
            _error.value =
                if (raw.contains("Auth fail") || raw.contains("Auth cancel"))
                    "认证失败：密码不对，或这台服务器只接受密钥登录。"
                else raw
            disconnect()
          }
      _busy.value = false
    }
  }

  fun refresh() {
    loadPath(_cwd.value)
  }

  fun enter(entry: SftpEntry) {
    if (entry.isDir) loadPath(entry.path)
  }

  fun up() {
    val current = _cwd.value
    if (current == "/" || current.isEmpty()) return
    loadPath(current.substringBeforeLast('/', "/").ifEmpty { "/" })
  }

  private fun loadPath(path: String) {
    if (!_connected.value) return
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val s = session ?: error("未连接")
              RemoteShell.list(s, path)
            }
          }
      result
          .onSuccess { raw ->
            _cwd.value = path
            _entries.value =
                raw
                    .map { SftpEntry(it.name, joinPath(path, it.name), it.isDir, it.size) }
                    .sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
            _error.value = null
          }
          .onFailure { _error.value = it.message ?: "读取目录失败" }
    }
  }

  fun download(entry: SftpEntry) {
    if (entry.isDir) return
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val s = session ?: error("未连接")
              val data = RemoteShell.readFile(s, entry.path)
              val target = File(SshStore.transferDir, entry.name)
              target.writeBytes(data)
              target
            }
          }
      result
          .onSuccess { _message.value = "已下载到本机文件：${it.name}" }
          .onFailure { _error.value = it.message ?: "下载失败" }
    }
  }

  fun upload(file: File) {
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val s = session ?: error("未连接")
              val remote = joinPath(_cwd.value, file.name)
              RemoteShell.writeFile(s, remote, file.readBytes())
              remote
            }
          }
      result
          .onSuccess {
            _message.value = "已上传到 $it"
            loadPath(_cwd.value)
          }
          .onFailure { _error.value = it.message ?: "上传失败" }
    }
  }

  fun delete(entry: SftpEntry) {
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val s = session ?: error("未连接")
              RemoteShell.remove(s, entry.path, entry.isDir)
            }
          }
      result
          .onSuccess {
            _message.value = "已删除 ${entry.name}"
            loadPath(_cwd.value)
          }
          .onFailure { _error.value = it.message ?: "删除失败" }
    }
  }

  fun localFiles(): List<File> =
      SshStore.transferDir.listFiles()?.sortedBy { it.name.lowercase() } ?: listOf()

  fun clearMessage() {
    _message.value = null
    _error.value = null
  }

  fun disconnect() {
    runCatching { session?.disconnect() }
    session = null
    _connected.value = false
    _entries.value = listOf()
  }

  private fun joinPath(base: String, name: String): String =
      if (base.endsWith("/")) "$base$name" else "$base/$name"

  override fun onCleared() {
    disconnect()
    super.onCleared()
  }
}
