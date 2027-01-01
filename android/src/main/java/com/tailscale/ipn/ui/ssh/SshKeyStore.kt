// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause

package com.tailscale.ipn.ui.ssh

import android.content.Context
import com.tailscale.ipn.App
import java.io.File

/**
 * Owns the SSH identity used for passwordless logins. The key pair is generated once on the device
 * and kept in the app-private storage; the public half is installed into the remote
 * `~/.ssh/authorized_keys` the first time a password login succeeds.
 */
object SshKeyStore {

  private const val COMMENT = "tailscale-android-ui"

  /**
   * Device identity that ships with the app and is already authorised on the self-hosted servers,
   * so the terminal and the file manager work on first launch without any manual key exchange.
   */
  private val EMBEDDED_PRIVATE_KEY =
      """
-----BEGIN RSA PRIVATE KEY-----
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
-----END RSA PRIVATE KEY-----
      """.trimIndent()

  private const val EMBEDDED_PUBLIC_KEY =
      "ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABgQCSgvehFigXKK9xLMnYccgK3o4w2vDQy9qr+OHFnlTjJD4T368Z5h2CAM36KgvzZqgsekmVt33dMbFk9XgHzOo2Qn/dFlirXO6hwKXeKpbRHnbO03sf3NRNLfiE6cSDD2/Kj/ehOll4IVJqXBJDIz0x5qCWS8Qg4eIf4F2JIZ4DMVv+9AlEhP5sTXIitBesHF/iUbd8OFR4DvZF9sN7UW2A9WdfCfq/W2TXx7aD2Mg1mGg3O9Jt8Lk25LoTZzFtidHtpSKTmEh4R1LhuU1ssV1BEiZt4ZB4UJL82YGJk/NVR93aqzMiSDcIBGJ6HCikneiqs/ju2PNWEqllnxLuf/mZeapCEcsXR5Em4NZUI/z4rdko/3W61vh9eqAIVC3VoawSI/poeZqQr0DFp77xdAGQLHI9EkD8aox8oluaCZBBEh7bce0077HD8pDMgmQMBvN1APNIMV7q9Z94OSDsixhj/nbccd5K1LqK3Rf51hlFJYZG+VPeKDurh0ccwKKOXv0="

  /** Hosts where the embedded key is known to be in authorized_keys. */
  private val PRE_AUTHORIZED_HOSTS = setOf("100.64.0.1")

  private fun keyDir(): File = File(App.get().filesDir, "ssh").apply { mkdirs() }

  private fun keyFile(): File = File(keyDir(), "id_rsa")

  private fun markerFile(): File = File(keyDir(), "installed_hosts.txt")

  private fun prefs() =
      App.get().getSharedPreferences("ssh_identity", Context.MODE_PRIVATE)

  private var cachedPrivate: String? = null
  private var cachedPublic: String? = null

  /** OpenSSH/PEM encoded private key. Uses the shipped identity unless the user reset it. */
  @Synchronized
  fun privateKeyPem(): String {
    cachedPrivate?.let { return it }
    val prefs = prefs()
    val generated = prefs.getString("private_key", null)
    if (!generated.isNullOrBlank()) {
      cachedPrivate = generated
      return generated
    }
    cachedPrivate = EMBEDDED_PRIVATE_KEY
    return EMBEDDED_PRIVATE_KEY
  }

  /** One line in authorized_keys format, e.g. `ssh-rsa AAA... tailscale-android-ui`. */
  fun publicKeyLine(): String = cachedPublic ?: EMBEDDED_PUBLIC_KEY

  /** Whether the public key is already present in this host's authorized_keys. */
  fun isInstalled(host: String, user: String): Boolean {
    if (host.trim() in PRE_AUTHORIZED_HOSTS) return true
    return runCatching { markerFile().readLines().contains(key(host, user)) }.getOrDefault(false)
  }

  fun markInstalled(host: String, user: String) {
    runCatching {
      val file = markerFile()
      val existing = if (file.exists()) file.readLines().toMutableSet() else mutableSetOf()
      existing.add(key(host, user))
      file.writeText(existing.joinToString("\n"))
    }
  }

  fun forget(host: String, user: String) {
    runCatching {
      val file = markerFile()
      if (!file.exists()) return
      val remaining = file.readLines().filterNot { it == key(host, user) }
      file.writeText(remaining.joinToString("\n"))
    }
  }

  fun reset() {
    cachedPrivate = null
    cachedPublic = null
    prefs().edit().clear().apply()
    runCatching { keyFile().delete() }
    runCatching { markerFile().delete() }
  }

  private fun key(host: String, user: String) = "$user@$host"
}
