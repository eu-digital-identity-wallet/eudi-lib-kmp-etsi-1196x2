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

import eu.europa.ec.eudi.etsi119602.consultation.eu.ServiceDigitalIdentityCertificateType
import eu.europa.ec.eudi.etsi119602.datamodel.ServiceDigitalIdentity
import eu.europa.ec.eudi.etsi119602.datamodel.ServiceInformation
import eu.europa.ec.eudi.etsi119602.datamodel.Uri
import eu.europa.ec.eudi.etsi1196x2.consultation.*
import eu.europa.ec.eudi.etsi1196x2.consultation.certs.CertificateProfile
import eu.europa.ec.eudi.etsi1196x2.consultation.certs.CertificateProfileValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.time.Clock
import kotlin.time.Duration

/**
 * Metadata associated with a specific LoTE configuration, used by [ProvisionTrustAnchorsFromLoTEs]
 *
 * Requirements
 * - The LoTE must include a [eu.europa.ec.eudi.etsi119602.datamodel.ServiceInformation.typeIdentifier] (in general it is optional), for every information
 * - All service type identifies in [svcTypePerCtx] are available to the same LoTE profile
 * - For each trusted service there is at least one certificate within [ServiceDigitalIdentity.x509Certificates]
 *
 * @param svcTypePerCtx A map which correlates a verification context [CTX] to a [eu.europa.ec.eudi.etsi119602.datamodel.ServiceInformation.typeIdentifier].
 * @param serviceDigitalIdentityCertificateType A hint, indicating whether the [ServiceDigitalIdentity.x509Certificates]
 * are expecting/required to be End-Entity, CA or Both. This will drive the selection of chain validation method (direct trust, PKIX, or both)
 *
 * @param CTX the type representing a verification context
 * @see ProvisionTrustAnchorsFromLoTEs
 */
public data class LotEMeta<CTX>(
    val svcTypePerCtx: Map<CTX, SvcAndEEProfile>,
    val serviceDigitalIdentityCertificateType: ServiceDigitalIdentityCertificateType,
    val statusCheck: StatusCheck,
) {
    public data class SvcAndEEProfile(
        val svcTypeIdentifier: Uri,
        val endEntityProfile: CertificateProfile?,
    )

    public sealed interface StatusCheck {
        public data object NotApplicable : StatusCheck
        public data class OneOf(val statuses: Set<Uri>) : StatusCheck {
            init {
                require(statuses.isNotEmpty())
            }
        }
    }
}

/**
 * Provides functionality for provisioning trust anchors derived from Lots of Trust Entities (LoTEs) and validating
 * certificate chains. The class supports both cached and non-cached configurations for trust anchor extraction and
 * chain validation.
 *
 * @param CHAIN The type representing a certificate chain.
 * @param CTX The type representing a context within which a trust decision is made.
 * @param CERT The type representing a X509 Certificate, found in [CHAIN]
 *
 * @property loadLoTEAndPointers A loader for fetching LoTEs and their pointers.
 * @property svcTypePerCtx Supported metadata linked to LoTEs, defining service types per specific contexts.
 * @property directTrust A certificate chain validator based on direct trust.
 * @property pkix A certificate chain validator based on PKIX.
 * @property continueOnProblem Strategy indicating whether to continue on specific problems while loading other LoTE pointers.
 * Defaults to [ContinueOnProblem.Never]. Failing to load a main LoTE is always an unrecoverable error.
 * @property certificateProfileValidator an abstraction for certificate operations. It will be used to thread validation
 * of end-entity certificate of a chain to the chain validation.
 * @param endEntityCertificateOf A way to obtain the end entity certificate from a chain.
 */
public class ProvisionTrustAnchorsFromLoTEs<CHAIN : Any, CTX : Any, in CERT : Any>(
    private val loadLoTEAndPointers: LoadLoTEAndPointers,
    private val svcTypePerCtx: SupportedLists<LotEMeta<CTX>>,
    private val directTrust: ValidateCertificateChainUsingDirectTrust<CHAIN, ServiceInformation>,
    private val pkix: ValidateCertificateChainUsingPKIX<CHAIN, ServiceInformation>,
    private val continueOnProblem: ContinueOnProblem = ContinueOnProblem.Never,
    private val certificateProfileValidator: CertificateProfileValidator<CERT>,
    private val endEntityCertificateOf: (CHAIN) -> CERT,
) {

    /**
     * Creates a [ComposeChainTrust] for a given LoTE configuration and trust anchor extraction function, suitable to be
     * used in a low-concurrency environment where caching is not required.
     *
     * @param loteLocationsSupported the list of LoTE locations to use
     *
     * @return a [ComposeChainTrust] instance
     */
    public fun nonCached(loteLocationsSupported: SupportedLists<Uri>): ComposeChainTrust<CHAIN, CTX, ServiceInformation> = loteLocationsSupported
        .cfgs()
        .flatMap { cfg -> createValidators(cfg.metadata, createGetTrustAnchorsFromLoTE(cfg)) }
        .compose()

    /**
     * Creates a [ComposeChainTrust] for a given LoTE configuration and trust anchor extraction function, suitable to be
     * used in a high-concurrency environment where caching is required.
     *
     * Each of the individual [GetTrustAnchorsFromLoTE] will be cached, offering thread-safe caching.
     *
     * @param disposableScope the [DisposableScope] to use for binding the cache sources
     * @param loteLocationsSupported the list of LoTE locations to use
     * @param ttl the time-to-live for cached entries
     * @param cacheDispatcher the dispatcher to use for the cache background operations. Defaults to [Dispatchers.Default]
     * @param clock the clock to use by the cache. Defaults to [Clock.System]
     *
     * @see GetTrustAnchorsCachedSource
     * @see DisposableScope
     */
    public fun cached(
        disposableScope: DisposableScope,
        loteLocationsSupported: SupportedLists<Uri>,
        ttl: Duration,
        cacheDispatcher: CoroutineDispatcher = Dispatchers.Default,
        clock: Clock = Clock.System,
    ): ComposeChainTrust<CHAIN, CTX, ServiceInformation> = with(disposableScope) {
        val cacheArguments = CacheArguments(cacheDispatcher, clock, ttl)
        loteLocationsSupported
            .cfgs()
            .associate { cfg -> cfg.metadata to createGetTrustAnchorsFromLoTE(cfg, cacheArguments).bind() }
            .flatMap { (metadata, getTrustAnchors) -> createValidators(metadata, getTrustAnchors) }
            .compose()
    }

    private fun createValidators(
        metadata: LotEMeta<CTX>,
        getTrustAnchors: GetTrustAnchors<SvcTypeQuery, ServiceInformation>,
    ): List<IsChainTrustedForContext<CHAIN, CTX, ServiceInformation>> {
        val baseChainValidator: ValidateCertificateChain<CHAIN, ServiceInformation> =
            baseCertificateChainValidators(metadata)
        val statuses = when (val check = metadata.statusCheck) {
            LotEMeta.StatusCheck.NotApplicable -> emptySet()
            is LotEMeta.StatusCheck.OneOf -> check.statuses
        }
        return metadata.groupPerCertificateProfile().map { (certProf, svcTypePerCtx) ->
            createValidator(svcTypePerCtx, getTrustAnchors, baseChainValidator, certProf, statuses)
        }
    }

    private fun LotEMeta<CTX>.groupPerCertificateProfile(): Map<CertificateProfile?, Map<CTX, Uri>> = buildMap {
        val withoutCertificateProfile = svcTypePerCtx
            .filter { (_, v) -> v.endEntityProfile == null }
            .mapValues { it.value.svcTypeIdentifier }
        if (withoutCertificateProfile.isNotEmpty()) {
            put(null, withoutCertificateProfile)
        }

        val withCertificateProfile: Map<CertificateProfile?, Map<CTX, Uri>> =
            svcTypePerCtx.filter { (_, v) -> v.endEntityProfile != null }
                .map { Triple(it.key, it.value.svcTypeIdentifier, it.value.endEntityProfile!!) }
                .groupBy({ it.third }, { it.first to it.second })
                .mapValues { it.value.toMap() }
        putAll(withCertificateProfile)
    }

    private fun createValidator(
        svcTypePerCtx: Map<CTX, Uri>,
        getTrustAnchors: GetTrustAnchors<SvcTypeQuery, ServiceInformation>,
        baseChainValidator: ValidateCertificateChain<CHAIN, ServiceInformation>,
        endEntityCertificateProfile: CertificateProfile?,
        statuses: Set<Uri>,
    ): IsChainTrustedForContext<CHAIN, CTX, ServiceInformation> {
        checkNotNull(svcTypePerCtx.isNotEmpty()) { "svcTypePerCtx cannot be empty" }
        val transformation: Map<CTX, SvcTypeQuery> = svcTypePerCtx.mapValues { SvcTypeQuery(it.value, statuses) }
        val chainValidator = endEntityCertificateProfile
            ?.let { baseChainValidator.withEndEntityProfile(it) }
            ?: baseChainValidator
        val isChainTrustedForCtx = getTrustAnchors.validator(transformation, chainValidator)
        return isChainTrustedForCtx
    }

    private fun ValidateCertificateChain<CHAIN, ServiceInformation>.withEndEntityProfile(endEntityCertificateProfile: CertificateProfile) = withEndEntityProfile(certificateProfileValidator, endEntityCertificateProfile, endEntityCertificateOf)

    private fun createGetTrustAnchorsFromLoTE(
        cfg: LoTECfg<CTX>,
        args: CacheArguments,
    ): GetTrustAnchorsCachedSource<SvcTypeQuery, ServiceInformation> {
        val getTrustAnchors = createGetTrustAnchorsFromLoTE(cfg)
        return getTrustAnchors.cached(args, cfg.metadata.svcTypePerCtx.size)
    }

    private fun createGetTrustAnchorsFromLoTE(
        cfg: LoTECfg<CTX>,
    ): GetTrustAnchors<SvcTypeQuery, ServiceInformation> = GetTrustAnchorsFromLoTE(
        loTEDownloadUrl = cfg.downloadUrl,
        loadLoTEAndPointers = loadLoTEAndPointers,
        continueOnProblem = continueOnProblem,
    )

    private fun baseCertificateChainValidators(
        metadata: LotEMeta<CTX>,
    ): ValidateCertificateChain<CHAIN, ServiceInformation> = when (metadata.serviceDigitalIdentityCertificateType) {
        ServiceDigitalIdentityCertificateType.EndEntity -> directTrust
        ServiceDigitalIdentityCertificateType.CA -> pkix
        ServiceDigitalIdentityCertificateType.EndEntityOrCA -> directTrust or pkix
    }

    private fun GetTrustAnchors<SvcTypeQuery, ServiceInformation>.cached(
        args: CacheArguments,
        expectedQueries: Int,
    ): GetTrustAnchorsCachedSource<SvcTypeQuery, ServiceInformation> = cached(args.cacheDispatcher, args.clock, args.ttl, expectedQueries)

    private fun SupportedLists<Uri>.cfgs(): SupportedLists<LoTECfg<CTX>> = SupportedLists.combine(this, svcTypePerCtx) { url, ctx ->
        LoTECfg(url, ctx)
    }

    private data class LoTECfg<CTX : Any>(
        val downloadUrl: Uri,
        val metadata: LotEMeta<CTX>,
    )

    private data class CacheArguments(
        val cacheDispatcher: CoroutineDispatcher,
        val clock: Clock,
        val ttl: Duration,
    )

    public companion object {
        public fun <CHAIN : Any, CERT : Any> eudiw(
            loadLoTEAndPointers: LoadLoTEAndPointers,
            svcTypePerCtx: SupportedLists<LotEMeta<VerificationContext>> = SupportedLists.eu(),
            directTrust: ValidateCertificateChainUsingDirectTrust<CHAIN, ServiceInformation>,
            pkix: ValidateCertificateChainUsingPKIX<CHAIN, ServiceInformation>,
            continueOnProblem: ContinueOnProblem = ContinueOnProblem.Never,
            certificateProfileValidator: CertificateProfileValidator<CERT>,
            endEntityCertificateOf: (CHAIN) -> CERT,
        ): ProvisionTrustAnchorsFromLoTEs<CHAIN, VerificationContext, CERT> = ProvisionTrustAnchorsFromLoTEs(
            loadLoTEAndPointers,
            svcTypePerCtx,
            directTrust,
            pkix,
            continueOnProblem,
            certificateProfileValidator,
            endEntityCertificateOf,
        )
    }
}
