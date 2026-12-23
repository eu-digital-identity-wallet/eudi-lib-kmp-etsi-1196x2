/*
 * Copyright (c) 2026 European Commission
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package eu.europa.ec.eudi.etsi1196x2.consultation.certs

import eu.europa.ec.eudi.etsi1196x2.consultation.CertificateOperationsJvm
import eu.europa.ec.eudi.etsi1196x2.consultation.JvmSecurity
import kotlinx.coroutines.test.runTest
import java.security.cert.X509Certificate
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class CertificateProfileValidatorTest {
    private val validator = CertificateProfileValidator(CertificateOperationsJvm)

    private val profile = certificateProfile {
        endEntity()
        version3()
    }

    private val validCertificate =
        """
            -----BEGIN CERTIFICATE-----
            MIIBHDCBw6ADAgECAgEBMAoGCCqGSM49BAMCMA8xDTALBgNVBAMTBGdvb2QwHhcN
            MjYwMTAxMDAwMDAwWhcNNDYwMTAxMDAwMDAwWjAPMQ0wCwYDVQQDEwRnb29kMFkw
            EwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBu5QB9hRLpaNOwH2ujzkURimEjCi31MQ
            GjQkJz9iRFLylQnSiqW25eliFkc47Ww0Q3x6O2ldGGA2T2Pg/IMAgaMQMA4wDAYD
            VR0TAQH/BAIwADAKBggqhkjOPQQDAgNIADBFAiB2ILR8FcDBA3h3mu4LNyVEDoda
            fMmXGwArbmQDnFpm+QIhAJbGaVWsJ8Gc7gTAuElM8zwiqZQLtlEFVQPdmfPdsrk3
            -----END CERTIFICATE-----
        """.trimIndent().toX509Certificate()

    private val invalidCertificate =
        """
            -----BEGIN CERTIFICATE-----
            MIIBHTCBxKADAgECAgECMAoGCCqGSM49BAMCMA4xDDAKBgNVBAMTA2JhZDAeFw0y
            NjAxMDEwMDAwMDBaFw00NjAxMDEwMDAwMDBaMA4xDDAKBgNVBAMTA2JhZDBZMBMG
            ByqGSM49AgEGCCqGSM49AwEHA0IABOSIa7o7Y7WKGWOxt8dri43aPeYZABgRwKbY
            RvBkIufIZxUEnf6v9dMO6S8aUAo5r/rVt/P5gKe99YxSm3AAmvWjEzARMA8GA1Ud
            EwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDSAAwRQIhAMumpBzRwouEAg0OKhV1wTTn
            vlILHSKZW1P5lrWXoUhoAiAm/Zrx3bWa3u45X169+b/plOvogT6CYI0MAXNa9JDp
            OA==
            -----END CERTIFICATE-----
        """.trimIndent().toX509Certificate()

    @Test
    fun `ensureAllMet does not throw a when a certificate meets the profile requirements`() = runTest {
        validator.ensureAllMet(profile, listOf(validCertificate))
    }

    @Test
    fun `ensureAllMet throws when a certificate does not meet the profile requirements`() = runTest {
        val exception = assertFailsWith<IllegalStateException> {
            validator.ensureAllMet(profile, listOf(invalidCertificate))
        }
        assertTrue {
            "Profile violations on 1 anchors" in exception.message.orEmpty()
        }
    }

    @Test
    fun `ensureAllMet throws when at least one certificate does not meet the profile requirements`() = runTest {
        val exception = assertFailsWith<IllegalStateException> {
            validator.ensureAllMet(profile, listOf(validCertificate, invalidCertificate))
        }
        assertTrue {
            "Profile violations on 1 anchors" in exception.message.orEmpty()
        }
    }
}

private fun String.toX509Certificate(): X509Certificate = byteInputStream().use {
    JvmSecurity.DefaultX509Factory.generateCertificate(it) as X509Certificate
}
