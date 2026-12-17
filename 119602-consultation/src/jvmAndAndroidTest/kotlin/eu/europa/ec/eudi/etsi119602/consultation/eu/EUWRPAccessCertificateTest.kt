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
package eu.europa.ec.eudi.etsi119602.consultation.eu

import eu.europa.ec.eudi.etsi119602.consultation.CertOps
import eu.europa.ec.eudi.etsi119602.consultation.CertOps.toX509Certificate
import eu.europa.ec.eudi.etsi119602.consultation.ETSI119411Part8
import eu.europa.ec.eudi.etsi1196x2.consultation.certs.*
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.DERIA5String
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.AccessDescription
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import java.security.cert.X509Certificate
import java.util.*
import kotlin.test.*

class EUWRPAccessCertificateTest {

    private val wrpacProviderName = X500NameBuilder(BCStyle.INSTANCE).apply {
        addRDN(BCStyle.C, "EU")
        addRDN(BCStyle.O, "Wallet Relying Party Authority")
        addRDN(BCStyle.ORGANIZATION_IDENTIFIER, "LEIEU-5493001KJTIIGC8Y1R12")
        addRDN(BCStyle.CN, "Wallet Relying Party Authority")
    }.build()

    // Subject DN with all required attributes for a legal person (organization)
    // Per ETSI EN 319 412-3: countryName, organizationName, organizationIdentifier, commonName
    private val legalPersonSubject =
        X500NameBuilder(BCStyle.INSTANCE).apply {
            addRDN(BCStyle.C, "EU")
            addRDN(BCStyle.O, "WRPAC Provider")
            addRDN(BCStyle.ORGANIZATION_IDENTIFIER, "VATEU-1KJTIIGC8Y12222")
            addRDN(BCStyle.CN, "Wallet Relying Party Registry")
        }.build()

    // Subject DN with all required attributes for a natural person
    // Per ETSI EN 319 412-2: countryName, givenName/surname/pseudonym, commonName, serialNumber
    private val naturalPersonSubject = X500NameBuilder(BCStyle.INSTANCE).apply {
        addRDN(BCStyle.C, "GR")
        addRDN(BCStyle.GIVENNAME, "John") // givenName
        addRDN(BCStyle.SURNAME, "Doe") // surname
        addRDN(BCStyle.CN, "John Doe")
        addRDN(BCStyle.SERIALNUMBER, "PASGR-839201")
    }.build()

    // Subject DN missing serialNumber (for testing serialNumber requirement)
    private val naturalPersonSubjectMissingSerialNumber = X500NameBuilder(BCStyle.INSTANCE).apply {
        addRDN(BCStyle.C, "EU")
        addRDN(BCStyle.GIVENNAME, "John") // givenName
        addRDN(BCStyle.SURNAME, "Doe") // surname
        addRDN(BCStyle.CN, "John Doe")
        // Missing SERIALNUMBER
    }.build()

    // Subject DN for a legal person missing organizationIdentifier (for testing GEN-6.6.1-05 /
    // EN 319 412-3 LEG-4.2.1-2 mandatory organizationIdentifier requirement, issue #149)
    private val legalPersonSubjectMissingOrganizationIdentifier = X500NameBuilder(BCStyle.INSTANCE).apply {
        addRDN(BCStyle.C, "EU")
        addRDN(BCStyle.O, "WRPAC Provider")
        addRDN(BCStyle.CN, "Wallet Relying Party Registry")
        // Missing ORGANIZATION_IDENTIFIER
    }.build()

    // Issuer DN for a legal person (WRPAC Provider CA) missing organizationIdentifier.
    // Per EN 319 412-2 GEN-4.2.3.1-3, organizationIdentifier is only mandatory for issuer DNs
    // when a registration number is known to exist, so its absence alone must not be flagged.
    private val wrpacProviderNameMissingOrganizationIdentifier = X500NameBuilder(BCStyle.INSTANCE).apply {
        addRDN(BCStyle.C, "EU")
        addRDN(BCStyle.O, "Wallet Relying Party Authority")
        addRDN(BCStyle.CN, "Wallet Relying Party Authority")
        // Missing ORGANIZATION_IDENTIFIER
    }.build()

    private suspend fun evaluateEndEntityCertificateConstraints(
        certificate: X509Certificate,
    ): CertificateConstraintEvaluation = CertificateProfileValidatorJVM.validate(wrpAccessCertificateProfile(), certificate)

    private fun wrpacProvider(subject: X500Name = wrpacProviderName) = CertOps.genTrustAnchor(
        sigAlg = "SHA256withECDSA",
        subject = subject,
        policyOids = null,
        pathLenConstraint = null,
    )

    private fun genCAIssuedEndEntityCertificate(
        subject: X500Name = X500Name("C=EU,O=Test,CN=Test Wallet Relying Party"),
        qcStatements: List<QCStatementInfo>? = null,
        policyOids: List<String>? = listOf("0.4.0.194118.1.1"), // Default: NCP-n-eudiwrp
        caIssuersUri: String? = "http://ca.example.com/ca.crt",
        ocspUri: String? = "http://ocsp.example.com/",
        crlDistributionPointUri: String? = null,
        subjectAltNameUri: String? = "https://wallet-relying-party.example.com",
        keyUsage: KeyUsage = KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation), // Default: Type B
        keyUsageCritical: Boolean = true,
        basicConstraintsCritical: Boolean = true,
        subjectAltNameCritical: Boolean = false,
        certificatePoliciesCritical: Boolean = false,
        customExtensions: List<Triple<String, Boolean, ASN1Encodable>> = emptyList(),
    ): X509Certificate {
        val (caKeyPair, caCert) = wrpacProvider()
        val (_, certHolder) = CertOps.genCAIssuedEndEntityCertificate(
            signerCert = caCert,
            signerKey = caKeyPair.private,
            sigAlg = "SHA256withECDSA",
            subject = subject,
            keyUsage = keyUsage,
            qcStatements = qcStatements,
            policyOids = policyOids,
            caIssuersUri = caIssuersUri,
            ocspUri = ocspUri,
            crlDistributionPointUri = crlDistributionPointUri,
            subjectAltNameUri = subjectAltNameUri,
            keyUsageCritical = keyUsageCritical,
            basicConstraintsCritical = basicConstraintsCritical,
            subjectAltNameCritical = subjectAltNameCritical,
            certificatePoliciesCritical = certificatePoliciesCritical,
            customExtensions = customExtensions,
        )
        return certHolder.toX509Certificate()
    }

    @Test
    fun `WRPAC should require policy`() = runTest {
        // Generate end-entity certificate WITHOUT policy (all other attributes present)
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = null, // Only missing attribute
        )

        // Validate as WRPAC end-entity
        val constraintEvaluation = evaluateEndEntityCertificateConstraints(certificate)

        // Should fail - missing policy OID only
        assertFalse(constraintEvaluation.isMet())
        constraintEvaluation.violations.forEach { println(it.reason) }
        constraintEvaluation.assertSingleViolation { it.contains("certificate policies", ignoreCase = true) }
    }

    @Test
    fun `WRPAC should accept NCP-n policy`() = shouldAcceptPolicy(ETSI119411Part8.NCP_N_EUDIWRP, naturalPersonSubject)

    @Test
    fun `WRPAC should accept NCP-l policy`() = shouldAcceptPolicy(ETSI119411Part8.NCP_L_EUDIWRP, legalPersonSubject)

    @Test
    fun `WRPAC should accept QCP-n policy`() = shouldAcceptPolicy(ETSI119411Part8.QCP_N_EUDIWRP, naturalPersonSubject)

    @Test
    fun `WRPAC should accept QCP-l policy`() = shouldAcceptPolicy(ETSI119411Part8.QCP_L_EUDIWRP, legalPersonSubject)

    fun shouldAcceptPolicy(policyOid: String, subject: X500Name) = runTest {
        val qcStatements = when (policyOid) {
            ETSI119411Part8.QCP_N_EUDIWRP -> listOf(
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_COMPLIANCE),
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_SSCD),
            )

            ETSI119411Part8.QCP_L_EUDIWRP -> listOf(
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_COMPLIANCE),
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_SSCD),
                QCStatementInfo.QcType(ETSI319412.ID_ETSI_QCT_ESEAL),
            )

            else -> null
        }
        val certificate = genCAIssuedEndEntityCertificate(
            subject = subject,
            policyOids = listOf(policyOid),
            qcStatements = qcStatements,
        )
        val constraintEvaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(constraintEvaluation.isMet())
    }

    // RFC 5280 §4.2.1.3: "When present, conforming CAs SHOULD mark this extension as critical." §4.2.1.9: basicConstraints
    // "MAY appear as a critical or non-critical extension in end entity certificates." EN 319 412-2 GEN-4.1-2 allows
    // criticality where RFC 5280 allows or requires it, and requires none for either extension.

    private fun CertificateConstraintEvaluation.reasons(): String = (this as? CertificateConstraintEvaluation.Violated)?.violations.orEmpty().joinToString { it.reason }

    @Test
    fun `WRPAC with critical keyUsage and basicConstraints is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with a non-critical keyUsage is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsageCritical = false,
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with keyUsage Type A (nonRepudiation only) is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.nonRepudiation),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with keyUsage Type B is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with keyUsage Type F (keyEncipherment) is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature or KeyUsage.keyEncipherment),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with keyUsage Type F (keyAgreement) is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.nonRepudiation or KeyUsage.digitalSignature or KeyUsage.keyAgreement),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with keyUsage Type C (digitalSignature only) is rejected`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.digitalSignature),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains("keyUsage", ignoreCase = true) }
    }

    @Test
    fun `WRPAC with keyUsage keyCertSign only is rejected`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            keyUsage = KeyUsage(KeyUsage.keyCertSign),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains("keyUsage", ignoreCase = true) }
    }

    @Test
    fun `WRPAC with a non-critical basicConstraints is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            basicConstraintsCritical = false,
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with a critical extendedKeyUsage is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            customExtensions = listOf(
                Triple(RFC5280.EXT_EXTENDED_KEY_USAGE, true, ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth)),
            ),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with a critical subjectAltName is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            subjectAltNameCritical = true,
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with a critical certificatePolicies is accepted`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            certificatePoliciesCritical = true,
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertTrue(evaluation.isMet(), evaluation.reasons())
    }

    @Test
    fun `WRPAC with a critical authorityInfoAccess is rejected`() = runTest {
        // RFC 5280 §4.2.2.1: "Conforming CAs MUST mark this extension as non-critical."
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            caIssuersUri = null,
            ocspUri = null,
            customExtensions = listOf(
                Triple(
                    RFC5280.EXT_AUTHORITY_INFO_ACCESS,
                    true,
                    DERSequence(
                        arrayOf(
                            AccessDescription(
                                AccessDescription.id_ad_caIssuers,
                                GeneralName(
                                    GeneralName.uniformResourceIdentifier,
                                    DERIA5String("http://ca.example.com/ca.crt"),
                                ),
                            ),
                            AccessDescription(
                                AccessDescription.id_ad_ocsp,
                                GeneralName(
                                    GeneralName.uniformResourceIdentifier,
                                    DERIA5String("http://ocsp.example.com/"),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains(RFC5280.EXT_AUTHORITY_INFO_ACCESS) }
    }

    @Test
    fun `WRPAC should reject unknown policy`() = runTest {
        // Create an end-entity certificate with unknown policy OID (all other attributes present)
        val unknownPolicyOid = "0.4.0.194118.999.999"
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(unknownPolicyOid), // Only different attribute
        )

        val constraintEvaluation = evaluateEndEntityCertificateConstraints(certificate)

        assertFalse(constraintEvaluation.isMet())
        constraintEvaluation.assertSingleViolation {
            it.contains("do not match any of the required policies")
        }
    }

    @Test
    fun `WRPAC should not be CA certificate`() = runTest {
        val (_, certHolder) = CertOps.genTrustAnchor(
            sigAlg = "SHA256withECDSA",
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_N_EUDIWRP),
        )
        val certificate = certHolder.toX509Certificate()

        // Validate as WRPAC end-entity
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)

        // Should fail - CA certificate, not end-entity
        assertFalse(evaluation.isMet())
        assertTrue(
            evaluation.violations.any {
                it.reason.contains("Certificate type mismatch", ignoreCase = true)
            },
        )
    }

    @Test
    fun `WRPAC should not be self-signed`() = runTest {
        // Generate a self-signed end-entity certificate with valid WRPAC policy
        // Note: Self-signed certificates will fail multiple requirements (self-signed, missing AIA, etc.)
        val (_, certHolder) = CertOps.genSelfSignedEndEntityCertificate(
            sigAlg = "SHA256withECDSA",
            subject = naturalPersonSubject,
            keyUsage = KeyUsage(KeyUsage.digitalSignature),
            policyOids = listOf(ETSI119411Part8.NCP_N_EUDIWRP),
        )
        val certificate = certHolder.toX509Certificate()

        // Validate as WRPAC end-entity
        val constraintEvaluation = evaluateEndEntityCertificateConstraints(certificate)

        // Should fail - WRPAC must not be self-signed (among other violations)
        assertFalse(constraintEvaluation.isMet())
        // Check that at least one violation mentions self-signed
        assertTrue(
            constraintEvaluation.violations.any {
                it.reason.contains("self-signed", ignoreCase = true)
            },
            "Expected at least one violation about self-signed certificate",
        )
    }

    @Test
    fun `WRPAC should reject CA-issued certificate without AIA`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            caIssuersUri = null,
            ocspUri = null,
            crlDistributionPointUri = "http://crl.example.com/crl.crl", // present so only AIA violation fires
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains("AIA", ignoreCase = true) }
    }

    @Test
    fun `WRPAC should reject QCP-n without QCStatements`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = naturalPersonSubject,
            policyOids = listOf(ETSI119411Part8.QCP_N_EUDIWRP),
            qcStatements = null, // Only missing attribute
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        // QCP-n requires two QCStatements: QcCompliance and QcSSCD; both will be missing → 2 violations
        assertEquals(2, evaluation.violations.size)
        evaluation.violations.forEach {
            assertTrue(it.reason.contains("qcstatement", ignoreCase = true))
        }
    }

    @Test
    fun `WRPAC should reject QCP-n missing QcSSCD`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = naturalPersonSubject,
            policyOids = listOf(ETSI119411Part8.QCP_N_EUDIWRP),
            qcStatements = listOf(QCStatementInfo.OtherQcStatement(ETSI319412.QC_COMPLIANCE)), // Missing QcSSCD
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains("qcstatement", ignoreCase = true) }
    }

    @Test
    fun `WRPAC should reject certificate with disallowed public key algorithm`() = runTest {
        // DSA is not an allowed algorithm for WRPAC
        val (caKeyPair, caCert) = wrpacProvider()
        val (_, certHolder) = CertOps.genCAIssuedEndEntityCertificate(
            signerCert = caCert,
            signerKey = caKeyPair.private,
            sigAlg = "SHA256withECDSA",
            subject = legalPersonSubject,
            qcStatements = null,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            caIssuersUri = "http://ca.example.com/ca.crt",
            ocspUri = "http://ocsp.example.com/",
            subjectAltNameUri = "https://wallet-relying-party.example.com",
            subjectKeyPairAlg = "RSA",
            subjectKeySize = 1024, // Too small for RSA (< 2048)
        )
        val certificate = certHolder.toX509Certificate()
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation {
            it.contains(
                "does not satisfy any of the required options",
                ignoreCase = true,
            )
        }
    }

    @Test
    fun `WRPAC should reject QCP-l missing QcPurpose`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.QCP_L_EUDIWRP),
            qcStatements = listOf(
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_COMPLIANCE),
                QCStatementInfo.OtherQcStatement(ETSI319412.QC_SSCD),
            ), // Missing QcType
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)
        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation {
            it.contains("required QcType identified by '${ETSI319412.ID_ETSI_QCT_ESEAL}'")
        }
    }

    @Test
    fun `WRPAC should reject natural person certificate missing serialNumber`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = naturalPersonSubjectMissingSerialNumber,
            policyOids = listOf(ETSI119411Part8.NCP_N_EUDIWRP),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)

        assertFalse(evaluation.isMet())
        evaluation.assertSingleViolation { it.contains("serialNumber", ignoreCase = true) }
    }

    // Issue #149: Per ETSI TS 119 411-8 GEN-6.6.1-05 and EN 319 412-3 LEG-4.2.1-2,
    // organizationIdentifier is mandatory for legal-person WRPAC subjects.
    @Test
    fun `WRPAC should reject legal person subject missing organizationIdentifier`() = runTest {
        val certificate = genCAIssuedEndEntityCertificate(
            subject = legalPersonSubjectMissingOrganizationIdentifier,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
        )
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)

        assertFalse(evaluation.isMet(), "Legal person subject without organizationIdentifier must be rejected")
        evaluation.assertSingleViolation { it.contains("organizationIdentifier", ignoreCase = true) && it.contains("missing", ignoreCase = true) }
    }

    // Issue #149 (analysis): organizationIdentifier is only conditionally mandatory for issuer DNs
    // (EN 319 412-2 GEN-4.2.3.1-3), so a WRPAC Provider CA issuer without it must still be accepted.
    @Test
    fun `WRPAC should accept legal person certificate when issuer is missing organizationIdentifier`() = runTest {
        val (caKeyPair, caCert) = wrpacProvider(subject = wrpacProviderNameMissingOrganizationIdentifier)
        val (_, certHolder) = CertOps.genCAIssuedEndEntityCertificate(
            signerCert = caCert,
            signerKey = caKeyPair.private,
            sigAlg = "SHA256withECDSA",
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            caIssuersUri = "http://ca.example.com/ca.crt",
            ocspUri = "http://ocsp.example.com/",
            subjectAltNameUri = "https://wallet-relying-party.example.com",
        )
        val certificate = certHolder.toX509Certificate()
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)

        assertTrue(evaluation.isMet(), "Issuer missing organizationIdentifier alone must not cause rejection: ${evaluation.reasons()}")
    }

    @Test
    fun `WRPAC should reject validity-assured short-term certificate`() = runTest {
        val (caKeyPair, caCert) = wrpacProvider()
        val notBefore = Date()
        val notAfter = Date(notBefore.time + 6 * 24 * 60 * 60 * 1000L) // 6 days (<= 7 days)

        val (_, certHolder) = CertOps.genCAIssuedEndEntityCertificate(
            signerCert = caCert,
            signerKey = caKeyPair.private,
            sigAlg = "SHA256withECDSA",
            subject = legalPersonSubject,
            policyOids = listOf(ETSI119411Part8.NCP_L_EUDIWRP),
            notAfter = notAfter,
            caIssuersUri = "http://ca.example.com/ca.crt",
            ocspUri = "http://ocsp.example.com/",
            subjectAltNameUri = "https://wallet-relying-party.example.com",
            customExtensions = listOf(
                Triple(ETSI319412Part1.EXT_ETSI_VAL_ASSURED_ST_CERTS, false, DERNull.INSTANCE),
                Triple(ETSI319412Part1.EXT_NO_REVOCATION_AVAIL, false, DERNull.INSTANCE),
            ),
        )

        val certificate = certHolder.toX509Certificate()
        val evaluation = evaluateEndEntityCertificateConstraints(certificate)

        assertFalse(evaluation.isMet(), "WRPAC must not be a validity-assured short-term certificate")
        assertTrue(evaluation.violations.any { it.reason.contains("short-term", ignoreCase = true) })
    }
}
