package io.github.dp_sys.multifolderftp

import org.junit.Assert.assertNotNull
import org.junit.Test

class FtpSettingsTest {
    @Test
    fun reservesAnonymousUsernameForAnonymousAuthentication() {
        assertNotNull(FtpSettings(username = "anonymous").validate())
        assertNotNull(FtpSettings(username = "Anonymous").validate())
    }

    @Test
    fun anonymousAccessStillRequiresCredentialsForTheNamedLogin() {
        assertNotNull(FtpSettings(anonymousEnabled = true, password = "").validate())
    }
}
