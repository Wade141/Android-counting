package com.example.monthlyexpense.analysis.security

import javax.crypto.SecretKey

internal fun interface CipherKeyProvider { fun get(): SecretKey }
