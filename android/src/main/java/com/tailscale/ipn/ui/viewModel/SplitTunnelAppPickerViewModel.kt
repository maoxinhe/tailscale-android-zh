// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.viewModel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tailscale.ipn.App
import com.tailscale.ipn.mdm.MDMSettings
import com.tailscale.ipn.mdm.SettingState
import com.tailscale.ipn.ui.util.InstalledApp
import com.tailscale.ipn.ui.util.InstalledAppsManager
import com.tailscale.ipn.ui.util.set
import com.tailscale.ipn.util.TSLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SplitTunnelAppPickerViewModel : ViewModel() {
  val installedAppsManager = InstalledAppsManager(packageManager = App.get().packageManager)

  private val _installedApps = MutableStateFlow<List<InstalledApp>>(listOf())
  val installedApps: StateFlow<List<InstalledApp>> = _installedApps

  /**
   * Loading is tracked explicitly rather than inferred from an empty list, so the screen can tell
   * "still fetching" apart from "there is really nothing to show" and offer a retry action instead
   * of spinning forever.
   */
  private val _loading = MutableStateFlow(true)
  val loading: StateFlow<Boolean> = _loading

  private val _loadFailed = MutableStateFlow(false)
  val loadFailed: StateFlow<Boolean> = _loadFailed

  val selectedPackageNames: StateFlow<List<String>> = MutableStateFlow(listOf())

  val allowSelected: StateFlow<Boolean> = MutableStateFlow(App.get().allowSelectedPackages())
  val showHeaderMenu: StateFlow<Boolean> = MutableStateFlow(false)
  val showSwitchDialog: StateFlow<Boolean> = MutableStateFlow(false)

  val mdmExcludedPackages: StateFlow<SettingState<String?>> = MDMSettings.excludedPackages.flow
  val mdmIncludedPackages: StateFlow<SettingState<String?>> = MDMSettings.includedPackages.flow

  private var saveJob: Job? = null

  init {
    reload()
  }

  /** Fetch, or re-fetch, the list of installed apps that are allowed to reach the network. */
  fun reload() {
    _loading.set(true)
    _loadFailed.set(false)
    viewModelScope.launch {
      val result =
          runCatching {
            withContext(Dispatchers.IO) { installedAppsManager.fetchInstalledApps() }
          }
      result
          .onSuccess {
            TSLog.d("SplitTunnel", "fetched ${it.size} installed apps")
            _installedApps.set(it)
            initSelectedPackageNames()
          }
          .onFailure {
            TSLog.e("SplitTunnel", "failed to fetch installed apps", it)
            _loadFailed.set(true)
          }
      _loading.set(false)
    }
  }

  private fun initSelectedPackageNames() {
    allowSelected.set(App.get().allowSelectedPackages())
    selectedPackageNames.set(
        App.get()
            .selectedPackageNames()
            .let {
              if (!allowSelected.value) {
                it.union(App.get().builtInDisallowedPackageNames)
              } else {
                it
              }
            }
            .intersect(installedApps.value.map { it.packageName }.toSet())
            .toList()
    )
  }

  fun performSelectionSwitch() {
    App.get().switchUserSelectedPackages()
    initSelectedPackageNames()
  }

  fun select(packageName: String) {
    if (selectedPackageNames.value.contains(packageName)) return

    selectedPackageNames.set(selectedPackageNames.value + packageName)
    debounceSave()
  }

  fun deselect(packageName: String) {
    if (!selectedPackageNames.value.contains(packageName)) return

    selectedPackageNames.set(selectedPackageNames.value - packageName)
    debounceSave()
  }

  private fun debounceSave() {
    saveJob?.cancel()
    saveJob =
        viewModelScope.launch {
          delay(500) // Wait to batch multiple rapid updates
          App.get().updateUserSelectedPackages(selectedPackageNames.value)
        }
  }
}
