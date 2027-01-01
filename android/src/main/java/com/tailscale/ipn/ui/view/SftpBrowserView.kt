// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.view

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tailscale.ipn.R
import com.tailscale.ipn.ui.components.Header
import com.tailscale.ipn.ui.ssh.SftpEntry
import com.tailscale.ipn.ui.ssh.SftpViewModel
import com.tailscale.ipn.ui.ssh.SshTarget
import com.tailscale.ipn.ui.util.Lists
import com.tailscale.ipn.ui.util.AndroidTVUtil
import java.io.File

@Composable
fun SftpBrowserView(
    backToSettings: () -> Unit,
    initialHost: String? = null,
    model: SftpViewModel = viewModel(),
    isTv: Boolean = AndroidTVUtil.isAndroidTV(),
) {
  val target by model.target.collectAsStateWithLifecycle()
  val entries by model.entries.collectAsStateWithLifecycle()
  val cwd by model.cwd.collectAsStateWithLifecycle()
  val connected by model.connected.collectAsStateWithLifecycle()
  val busy by model.busy.collectAsStateWithLifecycle()
  val error by model.error.collectAsStateWithLifecycle()
  val message by model.message.collectAsStateWithLifecycle()

  var host by remember { mutableStateOf(target.host) }
  var port by remember { mutableStateOf(target.port) }
  var user by remember { mutableStateOf(target.user) }
  var password by remember { mutableStateOf(target.password) }
  var showLocal by remember { mutableStateOf(false) }

  androidx.compose.runtime.LaunchedEffect(initialHost) {
    if (initialHost != null) {
      model.prepareFor(initialHost)
      host = initialHost
      user = model.target.value.user
    }
  }

  var localFiles by remember { mutableStateOf(listOf<File>()) }

  Scaffold(
      topBar = {
        Header(
            titleRes = R.string.sftp_title,
            onBack = backToSettings,
            isTv = isTv,
            actions = {
              TextButton(
                  onClick = {
                    localFiles = model.localFiles()
                    showLocal = !showLocal
                  }
              ) { Text(stringResource(R.string.sftp_local_files)) }
            },
        )
      }
  ) { innerPadding ->
    Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
      if (!connected) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
              value = host,
              onValueChange = { host = it },
              label = { Text(stringResource(R.string.ssh_host)) },
              singleLine = true,
              modifier = Modifier.weight(2f),
          )
          OutlinedTextField(
              value = port,
              onValueChange = { port = it.filter { c -> c.isDigit() } },
              label = { Text(stringResource(R.string.ssh_port)) },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f),
          )
        }
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text(stringResource(R.string.ssh_user)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.ssh_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
          TextButton(
              onClick = {
                model.setTarget(
                    SshTarget(
                        host = host.trim(),
                        port = port.trim().ifEmpty { "32090" },
                        user = user.trim(),
                        password = password,
                        privateKey = model.target.value.privateKey,
                    )
                )
                model.connect()
              },
              enabled = !busy,
          ) {
            Text(
                stringResource(if (busy) R.string.ssh_connecting else R.string.connect),
                fontWeight = FontWeight.SemiBold,
            )
          }
        }
      } else {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          TextButton(onClick = { model.up() }) { Text(stringResource(R.string.sftp_up)) }
          TextButton(onClick = { model.refresh() }) { Text(stringResource(R.string.sftp_refresh)) }
          TextButton(onClick = { model.disconnect() }) { Text(stringResource(R.string.disconnect)) }
        }
        Text(
            text = cwd,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
      }

      error?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
      }
      message?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
      }

      if (connected && !showLocal) {
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
          items(entries, key = { it.path }) { entry ->
            SftpRow(
                entry = entry,
                onOpen = { model.enter(entry) },
                onDownload = { model.download(entry) },
                onDelete = { model.delete(entry) },
            )
            Lists.ItemDivider()
          }
        }
      }

      if (showLocal) {
        Text(
            text = stringResource(R.string.sftp_local_files),
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
          items(localFiles, key = { it.absolutePath }) { file ->
            ListItem(
                headlineContent = { Text(file.name) },
                supportingContent = { Text(formatSize(file.length())) },
                trailingContent = {
                  TextButton(
                      onClick = {
                        model.upload(file)
                        showLocal = false
                      },
                      enabled = connected,
                  ) { Text(stringResource(R.string.sftp_upload)) }
                },
            )
            Lists.ItemDivider()
          }
          if (localFiles.isEmpty()) {
            item("empty") {
              Text(
                  text = stringResource(R.string.sftp_no_local_files),
                  color = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.padding(16.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SftpRow(
    entry: SftpEntry,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
  ListItem(
      modifier =
          Modifier.clickable(enabled = entry.isDir) {
            if (entry.isDir) onOpen()
          },
      headlineContent = { Text(if (entry.isDir) "${entry.name}/" else entry.name) },
      supportingContent = { Text(if (entry.isDir) "目录" else formatSize(entry.size)) },
      trailingContent = {
        Row {
          if (!entry.isDir) {
            TextButton(onClick = onDownload) { Text(stringResource(R.string.sftp_download)) }
          }
          TextButton(onClick = onDelete) { Text(stringResource(R.string.sftp_delete)) }
        }
      },
  )
}

private fun formatSize(bytes: Long): String {
  if (bytes < 1024) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024) return String.format("%.1f KB", kb)
  val mb = kb / 1024.0
  if (mb < 1024) return String.format("%.1f MB", mb)
  return String.format("%.1f GB", mb / 1024.0)
}
