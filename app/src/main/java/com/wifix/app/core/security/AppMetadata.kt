package com.wifix.app.core.security

object AppMetadata {
    const val DEVELOPER_NAME = "Shahalam Laskar"
    const val DEVELOPER_EMAIL = "shahalamlaskar.official@gmail.com"
    const val DEVELOPER_GITHUB_LABEL = "github.com/shahalamlaskarofficial"
    const val DEVELOPER_GITHUB_URL = "https://github.com/shahalamlaskarofficial"

    const val TERMS_VERSION = 1

    val termsPoints = listOf(
        "Local Privacy" to "All speed logs, credentials, and caches stay on your device. Sensitive router and relay keys are encrypted with Android Keystore.",
        "Authorized Use Only" to "Use Router Manager and network tools only on networks and gateways you own or are authorized to manage.",
        "Data & Carrier Notice" to "Speed tests, parallel downloads, and Wi-Fi + Mobile bonding consume real bandwidth. Mobile carrier charges may apply.",
        "No Warranty" to "WiFiX is provided as-is. You are responsible for any router QoS/SQM edits or network configuration changes."
    )
}
