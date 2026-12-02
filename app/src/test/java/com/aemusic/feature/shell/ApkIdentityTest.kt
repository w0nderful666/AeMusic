package com.aemusic.feature.shell

import org.junit.Assert.fail
import org.junit.Test

class ApkIdentityTest {
    private val current = ApkIdentity("com.aemusic.app.internal", 18, setOf("certificate"))
    @Test fun newerSameSignedPackageCanInstall() {
        validateApkIdentity(current, current.copy(versionCode = 19))
    }
    @Test fun otherPackagesOldVersionsAndDifferentSignaturesAreRejected() {
        val invalid = listOf(
            current.copy(packageName = "another.app", versionCode = 19),
            current,
            current.copy(versionCode = 17),
            current.copy(versionCode = 19, certificates = setOf("other")),
            current.copy(versionCode = 19, certificates = emptySet()),
        )
        invalid.forEach { candidate ->
            try {
                validateApkIdentity(current, candidate)
                fail("Invalid candidate was accepted")
            } catch (_: IllegalArgumentException) {
                // Expected rejection.
            }
        }
    }
}
