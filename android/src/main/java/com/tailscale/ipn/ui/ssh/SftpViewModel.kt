// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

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
  private var sftp: ChannelSftp? = null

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
              val s = SshConnection.open(target)
              val ch = s.openChannel("sftp") as ChannelSftp
              ch.connect(15000)
              session = s
              sftp = ch
              SshStore.lastTarget = target
              ch
            }
          }
      result
          .onSuccess {
            _connected.value = true
            val start = runCatching { it.home }.getOrElse { "/" }
            loadPath(start)
          }
          .onFailure {
            _error.value = it.message ?: "连接失败"
            disconnect()
            _error.value = it.message ?: "连接失败"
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
    val parent = current.substringBeforeLast('/', "/").ifEmpty { "/" }
    loadPath(parent)
  }

  private fun loadPath(path: String) {
    if (!_connected.value) return
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val ch = sftp ?: error("未连接")
              @Suppress("UNCHECKED_CAST") val raw = ch.ls(path) as List<Any>
              raw.map { it as ChannelSftp.LsEntry }
                  .filter { it.filename != "." && it.filename != ".." }
                  .map { entry ->
                    SftpEntry(
                        name = entry.filename,
                        path = joinPath(path, entry.filename),
                        isDir = entry.attrs.isDir,
                        size = entry.attrs.size,
                    )
                  }
                  .sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
            }
          }
      result
          .onSuccess {
            _cwd.value = path
            _entries.value = it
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
              val ch = sftp ?: error("未连接")
              val dir = SshStore.transferDir
              val target = File(dir, entry.name)
              FileOutputStream(target).use { out -> ch.get(entry.path, out) }
              target
            }
          }
      result
          .onSuccess { _message.value = "已下载到 ${it.absolutePath}" }
          .onFailure { _error.value = it.message ?: "下载失败" }
    }
  }

  fun upload(file: File) {
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) {
              val ch = sftp ?: error("未连接")
              val remote = joinPath(_cwd.value, file.name)
              FileInputStream(file).use { input -> ch.put(input, remote) }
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
              val ch = sftp ?: error("未连接")
              if (entry.isDir) ch.rmdir(entry.path) else ch.rm(entry.path)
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
    runCatching { sftp?.disconnect() }
    runCatching { session?.disconnect() }
    sftp = null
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
