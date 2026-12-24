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
package eu.europa.ec.eudi.etsi119602.consultation

import eu.europa.ec.eudi.etsi119602.datamodel.ServiceDigitalIdentity
import eu.europa.ec.eudi.etsi119602.datamodel.ServiceInformation
import eu.europa.ec.eudi.etsi119602.datamodel.x509Certificate
import eu.europa.ec.eudi.etsi1196x2.consultation.*
import eu.europa.ec.eudi.etsi1196x2.consultation.certs.CertificateProfileValidator
import java.security.cert.TrustAnchor
import java.security.cert.X509Certificate

public fun ProvisionTrustAnchorsFromLoTEs.Companion.eudiwJvm(
    loadLoTEAndPointers: LoadLoTEAndPointers,
    svcTypePerCtx: SupportedLists<LotEMeta<VerificationContext>> = SupportedLists.eu(),
    continueOnProblem: ContinueOnProblem = ContinueOnProblem.Never,
    directTrust: ValidateCertificateChainUsingDirectTrust<List<X509Certificate>, TrustAnchor> = ValidateCertificateChainUsingDirectTrustJvm,
    pkix: ValidateCertificateChainUsingPKIX<List<X509Certificate>, TrustAnchor> = ValidateCertificateChainUsingPKIXJvm(),
): ProvisionTrustAnchorsFromLoTEs<List<X509Certificate>, VerificationContext, X509Certificate> = jvm(
    loadLoTEAndPointers,
    svcTypePerCtx,
    ::defaultCreateTrustAnchors,
    continueOnProblem,
    directTrust,
    pkix,
)

public fun <CTX : Any> ProvisionTrustAnchorsFromLoTEs.Companion.jvm(
    loadLoTEAndPointers: LoadLoTEAndPointers,
    svcTypePerCtx: SupportedLists<LotEMeta<CTX>>,
    createTrustAnchors: (ServiceDigitalIdentity) -> List<TrustAnchor> = ::defaultCreateTrustAnchors,
    continueOnProblem: ContinueOnProblem = ContinueOnProblem.Never,
    directTrust: ValidateCertificateChainUsingDirectTrust<List<X509Certificate>, TrustAnchor> = ValidateCertificateChainUsingDirectTrustJvm,
    pkix: ValidateCertificateChainUsingPKIX<List<X509Certificate>, TrustAnchor> = ValidateCertificateChainUsingPKIXJvm(),
): ProvisionTrustAnchorsFromLoTEs<List<X509Certificate>, CTX, X509Certificate> = ProvisionTrustAnchorsFromLoTEs(
    loadLoTEAndPointers,
    svcTypePerCtx,
    continueOnProblem = continueOnProblem,
    directTrust = { chain, trustAnchors ->
        val serviceInformationPerTrustAnchor: Map<TrustAnchor, ServiceInformation> =
            trustAnchors.serviceInformationPerTrustAnchor(createTrustAnchors)
        val tas = checkNotNull(NonEmptyList.nelOrNull(serviceInformationPerTrustAnchor.keys.toList()))
        directTrust.invoke(chain, tas).map(serviceInformationPerTrustAnchor)
    },
    pkix = { chain, trustAnchors ->
        val serviceInformationPerTrustAnchor = trustAnchors.serviceInformationPerTrustAnchor(createTrustAnchors)
        val tas = checkNotNull(NonEmptyList.nelOrNull(serviceInformationPerTrustAnchor.keys.toList()))
        pkix.invoke(chain, tas).map(serviceInformationPerTrustAnchor)
    },
    certificateProfileValidator = CertificateProfileValidator(CertificateOperationsJvm),
    endEntityCertificateOf = { checkNotNull(it.firstOrNull()) { "Chain cannot be empty" } },
)

public fun defaultCreateTrustAnchors(serviceDigitalIdentity: ServiceDigitalIdentity): List<TrustAnchor> = serviceDigitalIdentity.x509Certificates.orEmpty().map {
    TrustAnchor(it.x509Certificate(), null)
}

private fun NonEmptyList<ServiceInformation>.serviceInformationPerTrustAnchor(
    createTrustAnchors: (ServiceDigitalIdentity) -> List<TrustAnchor>,
): Map<TrustAnchor, ServiceInformation> = buildMap {
    list.forEach { serviceInformation ->
        createTrustAnchors(serviceInformation.digitalIdentity).forEach { trustAnchor ->
            put(trustAnchor, serviceInformation)
        }
    }
}

private fun <A : Any, B : Any> CertificationChainValidation<A>.map(
    serviceInformationPerTrustAnchor: Map<A, B>,
): CertificationChainValidation<B> = when (this) {
    is CertificationChainValidation.NotTrusted -> this

    is CertificationChainValidation.Trusted<A> -> {
        val serviceInformation = serviceInformationPerTrustAnchor[trustAnchor]
        checkNotNull(serviceInformation)
        CertificationChainValidation.Trusted(serviceInformation)
    }
}
