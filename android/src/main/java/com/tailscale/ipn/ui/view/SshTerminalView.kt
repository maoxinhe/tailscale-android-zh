// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.view

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tailscale.ipn.R
import com.tailscale.ipn.ui.components.Header
import com.tailscale.ipn.ui.ssh.SshTarget
import com.tailscale.ipn.ui.ssh.SshViewModel
import com.tailscale.ipn.ui.util.AndroidTVUtil

@Composable
fun SshTerminalView(
    backToSettings: () -> Unit,
    initialHost: String? = null,
    model: SshViewModel = viewModel(),
    isTv: Boolean = AndroidTVUtil.isAndroidTV(),
) {
  val target by model.target.collectAsStateWithLifecycle()
  val lines by model.lines.collectAsStateWithLifecycle()
  val connected by model.connected.collectAsStateWithLifecycle()
  val busy by model.busy.collectAsStateWithLifecycle()
  val error by model.error.collectAsStateWithLifecycle()

  var host by remember { mutableStateOf(target.host) }
  var port by remember { mutableStateOf(target.port) }
  var user by remember { mutableStateOf(target.user) }
  var password by remember { mutableStateOf(target.password) }
  var input by remember { mutableStateOf("") }
  var showConnectPanel by remember { mutableStateOf(true) }

  LaunchedEffect(initialHost) {
    if (initialHost != null) {
      model.prepareFor(initialHost)
      host = initialHost
      user = model.target.value.user
    }
  }

  val listState = rememberLazyListState()
  LaunchedEffect(lines.size) {
    if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
  }
  LaunchedEffect(connected) { if (connected) showConnectPanel = false }

  Scaffold(
      topBar = {
        Header(
            titleRes = R.string.ssh_title,
            onBack = backToSettings,
            isTv = isTv,
            actions = {
              TextButton(onClick = { showConnectPanel = !showConnectPanel }) {
                Text(stringResource(R.string.ssh_connection))
              }
            },
        )
      }
  ) { innerPadding ->
    Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
      if (showConnectPanel) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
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
          Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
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
                enabled = !busy && !connected,
            ) {
              Text(
                  stringResource(if (busy) R.string.ssh_connecting else R.string.connect),
                  fontWeight = FontWeight.SemiBold,
              )
            }
            TextButton(
                onClick = {
                  model.disconnect()
                  showConnectPanel = true
                },
                enabled = connected,
            ) {
              Text(stringResource(R.string.disconnect))
            }
          }
          error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
          }
        }
      }

      Surface(
          modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 8.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
      ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        ) {
          itemsIndexed(lines) { _, line ->
            Text(
                text = line.ifEmpty { " " },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = { Text("输入命令") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = {
              if (input.isNotEmpty()) {
                model.send(input)
                input = ""
              }
            },
            enabled = connected,
        ) {
          Text(stringResource(R.string.ssh_send))
        }
      }
      Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        TextButton(onClick = { model.sendControl('\u0003') }, enabled = connected) {
          Text("Ctrl+C")
        }
        TextButton(onClick = { model.sendControl('\t') }, enabled = connected) {
          Text("Tab")
        }
        TextButton(onClick = { model.clear() }) { Text(stringResource(R.string.ssh_clear)) }
      }
      androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(4.dp))
    }
  }
}
