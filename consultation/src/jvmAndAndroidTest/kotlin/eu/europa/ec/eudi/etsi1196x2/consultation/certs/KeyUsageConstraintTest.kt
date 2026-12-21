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

import eu.europa.ec.eudi.etsi1196x2.consultation.CertOps
import eu.europa.ec.eudi.etsi1196x2.consultation.CertOps.toX509Certificate
import eu.europa.ec.eudi.etsi1196x2.consultation.CertificateOperationsJvm
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.KeyUsage
import java.security.cert.X509Certificate
import kotlin.test.Test
import kotlin.test.assertTrue

private val ETSI_319_412_KEY_USAGE_TYPES = arrayOf(
    KeyUsageSetting.TYPE_A,
    KeyUsageSetting.TYPE_B,
    KeyUsageSetting.TYPE_C,
    KeyUsageSetting.TYPE_F_KEY_ENCIPHERMENT,
    KeyUsageSetting.TYPE_F_KEY_AGREEMENT,
)

class KeyUsageConstraintTest {

    private val x500Name = X500Name("CN=Foo")
    private val certificateProfileValidator = CertificateProfileValidator(CertificateOperationsJvm)

    @Test
    fun `KeyUsageConstraint should reject when digitalSignature not set`() = runTest {
        // Generate a CA certificate (has keyCertSign, not digitalSignature)
        val (_, certHolder) = CertOps.genTrustAnchor("SHA256withECDSA", x500Name)
        val certificate = certHolder.toX509Certificate()

        // Create constraint for digitalSignature

        val profile = certificateProfile { keyUsageDigitalSignature() }

        // Validate
        val constraintEvaluation = certificateProfileValidator.validate(profile, certificate)

        // Should fail - CA certificate has keyCertSign, not digitalSignature
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("keyUsage") })
    }

    private fun caIssuedEndEntity(keyUsage: KeyUsage?): X509Certificate {
        val (caKeyPair, caCertHolder) = CertOps.genTrustAnchor("SHA256withECDSA", X500Name("CN=Test CA"))
        val (_, eeCertHolder) = CertOps.genEndEntity(
            caCertHolder,
            caKeyPair.private,
            "SHA256withECDSA",
            x500Name,
            keyUsage = keyUsage,
        )
        return eeCertHolder.toX509Certificate()
    }

    private suspend fun evaluateKeyUsageOneOfEtsiTypes(
        certificate: X509Certificate,
    ): CertificateConstraintEvaluation {
        val profile = certificateProfile { keyUsageOneOf(*ETSI_319_412_KEY_USAGE_TYPES) }
        return certificateProfileValidator.validate(profile, certificate)
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should accept Type A (nonRepudiation only)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(constraintEvaluation.isMet(), "Type A should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should accept Type B (nonRepudiation + digitalSignature)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(constraintEvaluation.isMet(), "Type B should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should accept Type C (digitalSignature only)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(constraintEvaluation.isMet(), "Type C should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should accept Type F (nonRepudiation + digitalSignature + keyEncipherment)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature or KeyUsage.keyEncipherment))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(constraintEvaluation.isMet(), "Type F (keyEncipherment) should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should accept Type F (nonRepudiation + digitalSignature + keyAgreement)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature or KeyUsage.keyAgreement))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(constraintEvaluation.isMet(), "Type F (keyAgreement) should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should reject CA keyUsage (keyCertSign + cRLSign)`() = runTest {
        val (_, certHolder) = CertOps.genTrustAnchor("SHA256withECDSA", x500Name)
        val certificate = certHolder.toX509Certificate()
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("keyUsage", ignoreCase = true) })
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should reject mixed keyUsage (digitalSignature + keyCertSign)`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyCertSign))
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("keyUsage", ignoreCase = true) })
    }

    @Test
    fun `keyUsageOneOf with ETSI 319 412 types should reject certificate without keyUsage extension`() = runTest {
        val certificate = caIssuedEndEntity(keyUsage = null)
        val constraintEvaluation = evaluateKeyUsageOneOfEtsiTypes(certificate)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("does not contain keyUsage", ignoreCase = true) })
    }

    private suspend fun evaluateKeyUsageOneOf(
        certificate: X509Certificate,
        vararg settings: KeyUsageSetting,
    ): CertificateConstraintEvaluation {
        val profile = certificateProfile { keyUsageOneOf(*settings) }
        return certificateProfileValidator.validate(profile, certificate)
    }

    @Test
    fun `keyUsageOneOf should accept an exact match`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature))
        val constraintEvaluation = evaluateKeyUsageOneOf(certificate, KeyUsageSetting.TYPE_C)
        assertTrue(constraintEvaluation.isMet(), "Exact match should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageOneOf should reject a near match with an extra bit`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation))
        val constraintEvaluation = evaluateKeyUsageOneOf(certificate, KeyUsageSetting.TYPE_C)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("keyUsage", ignoreCase = true) })
    }

    @Test
    fun `keyUsageOneOf should accept any setting of a multi-setting list`() = runTest {
        val settings = arrayOf(KeyUsageSetting.TYPE_A, KeyUsageSetting.TYPE_B)
        val typeACert = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation))
        val typeBCert = caIssuedEndEntity(KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature))
        val digitalSignatureOnlyCert = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature))
        assertTrue(evaluateKeyUsageOneOf(typeACert, *settings).isMet(), "Type A should be accepted")
        assertTrue(evaluateKeyUsageOneOf(typeBCert, *settings).isMet(), "Type B should be accepted")
        assertTrue(!evaluateKeyUsageOneOf(digitalSignatureOnlyCert, *settings).isMet(), "Type C only should be rejected")
    }

    @Test
    fun `keyUsageOneOf should reject certificate without keyUsage extension`() = runTest {
        val certificate = caIssuedEndEntity(keyUsage = null)
        val constraintEvaluation = evaluateKeyUsageOneOf(certificate, KeyUsageSetting.TYPE_C)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("does not contain keyUsage", ignoreCase = true) })
    }

    @Test
    fun `keyUsageCertSign should accept keyCertSign with extra bits`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.keyCertSign or KeyUsage.digitalSignature))
        val profile = certificateProfile { keyUsageCertSign() }
        val constraintEvaluation = certificateProfileValidator.validate(profile, certificate)
        assertTrue(constraintEvaluation.isMet(), "keyCertSign + digitalSignature should be accepted: $constraintEvaluation")
    }

    @Test
    fun `keyUsageCertSign should reject when keyCertSign is not set`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature))
        val profile = certificateProfile { keyUsageCertSign() }
        val constraintEvaluation = certificateProfileValidator.validate(profile, certificate)
        assertTrue(!constraintEvaluation.isMet())
        assertTrue(constraintEvaluation.violations.any { it.reason.contains("keyUsage") })
    }

    @Test
    fun `keyUsageDigitalSignature should accept digitalSignature with extra bits`() = runTest {
        val certificate = caIssuedEndEntity(KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation))
        val profile = certificateProfile { keyUsageDigitalSignature() }
        val constraintEvaluation = certificateProfileValidator.validate(profile, certificate)
        assertTrue(constraintEvaluation.isMet(), "digitalSignature + nonRepudiation should be accepted: $constraintEvaluation")
    }
}
