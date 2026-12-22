# Consultation Module

The EUDI ETSI 119 6x2 Consultation module
is a Kotlin implementation designed for the European Digital Identity (EUDI) Wallet ecosystem.
Its purpose is to provide an extensible and secure framework for Certificate Chain Validation against dynamic Trust
Anchors.

The module enables Wallets, Issuers, and Verifiers
to verify the trustworthiness of credentials (PIDs, EAAs)
and attestation objects (WIA, WUA) by navigating trust trees within
the European Union's identity framework.

---

## Quick Start

### 1. Add dependency

Add the following to your `build.gradle.kts`:

```kotlin
dependencies {
    // Replace $version with the latest release version
    // All modules share the same version number
    implementation("eu.europa.ec.eudi:etsi-1196x2-consultation:$version")
}
```

> [!NOTE]
> Replace `$version` with the latest release version from
> the [releases page](https://github.com/eu-digital-identity-wallet/eudi-lib-kmp-etsi-1196x2/releases).

### 2. Configure Attestation Classifications

Define how different attestation types (MDoc, SD-JWT VC) map to your `VerificationContext`.

```kotlin
val classifications = AttestationClassifications(
    pids = MDoc("eu.europa.ec.eudi.pid.1").predicate,
    pubEAAs = AttestationIdentifierPredicate.sdJwtVcMatching(Regex(".*PublicEAA.*", RegexOption.IGNORE_CASE))
)
```

### 3. Use the High-Level API

```kotlin
val isChainTrusted: IsChainTrustedForEUDIW<List<X509Certificate>, TrustAnchor> // an implementation of IsChainTrustedForEUDIW

val isChainTrustedForAttestation = IsChainTrustedForAttestation(
    isChainTrustedForEUDIW = isChainTrusted,
    classifications = classifications
)
val result = isChainTrustedForAttestation.issuance(chain, MDoc("eu.europa.ec.eudi.pid.1"))
```

---

## Core abstractions

The library separates the discovery of trust from the execution of validation logic using
a high-level functional approach.

🛡️ **Validation & Context**

- `VerificationContext`: A sealed hierarchy representing specific EUDI use cases.
    - `PID`, `PubEAA`, `QEAA`: For credentials.
    - `WalletProviderAttestation`: For wallet instance and key attestations.
    - `WalletOrKeyStorageStatus`: For the status lists of wallet instances and key storage.
    - `WalletRelyingPartyRegistrationCertificate`: For Verifier/Issuer certificates.
- `ValidateCertificateChain`: A functional interface defining the contract for certificate chain validation, with two
  main implementations:
    - `ValidateCertificateChainUsingPKIX`: Performs traditional cryptographic PKIX validation (signature verification,
      path building, etc.)
    - `ValidateCertificateChainUsingDirectTrust`: Performs direct certificate matching by comparing the complete (DER-encoded) certificate
- `IsChainTrustedForEUDIW`: The high-level orchestrator that resolves the correct trust anchors for a given context and
  triggers the validation engine.

🔍 **Trust Discovery**

- `GetTrustAnchors`: A functional interface for retrieving anchors based on a query (e.g., a Regex or a Context).
- `IsChainTrustedForContext`: The elementary aggregation unit that combines trust anchors and validation logic for a set
  of supported contexts.
- `ComposeChainTrust`: A higher-level aggregator that combines multiple `IsChainTrustedForContext` instances.

🏷️ **Attestation Classification**

- `AttestationIdentifier`: Support for both ISO/IEC 18013-5 (MDoc), SD-JWT VC or other formats.
- `AttestationClassifications`: A predicate-based system that maps raw credential types to their required security
  levels and trust roots.

📋 **Certificate Constraint Evaluation**

- `CertificateOperationsAlgebra`: A sealed interface representing the algebra of certificate operations (the "functor" in
  a free monad design). Each operation extracts specific information from a certificate:
    - `GetBasicConstraints`: Extract CA/end-entity status and path length constraint
    - `GetKeyUsage`: Extract key usage bits (digitalSignature, keyCertSign, etc.)
    - `GetValidity`: Extract validity period (notBefore, notAfter)
    - `GetPolicies`: Extract certificate policy OIDs
    - `CheckSelfSigned`: Check if certificate is self-signed
    - `GetAia`: Extract Authority Information Access (AIA) extension
    - `GetQcStatements(statementId)`: Extract QCStatements of a specific type

- `CertificateProfile`: An immutable collection of `CertificateConstraint` instances that define a complete certificate
  profile

- `CertificateProfileValidator<CERT>`: High-level validator that combines interpreter and profile validation

### Example: Creating a Certificate Profile

```kotlin
import eu.europa.ec.eudi.etsi1196x2.consultation.certs.*

// Create a profile for PID Provider end-entity certificates
val pidProviderProfile = certificateProfile {
    endEntity()
    mandatoryQcType(innerIdentifier = "0.4.0.194126.1.1")
    keyUsageDigitalSignature()
    validAt()
    policyIsPresent()
    authorityInformationAccessIfCAIssued()
}

// Create a validator using platform-specific operations
val validator = CertificateProfileValidator(CertificateOperationsJvm)

// Validate a certificate against the profile
val result = validator.validate(pidProviderProfile, certificate)
if (result.isMet()) {
    println("Certificate satisfies PID Provider profile")
} else {
    println("Certificate violations: ${result.violations}")
}
```

## Architecture Overview

The following diagram illustrates how a raw attestation moves through the library to reach a trust decision, supporting
both PKIX-based and direct-trust validation approaches:

```mermaid
graph TD
    A[Attestation: MDoc/SD-JWT/etc] --> B{AttestationClassifications}
    B -->|Classify| C[VerificationContext]
    C --> D[IsChainTrustedForContext]
    D --> E{GetTrustAnchors}
    E -->|Lookup| F[KeyStore / Remote Source]
    F -->|Return| G[List of TrustAnchors]

    subgraph Validation Approaches
        G --> H1[ValidateCertificateChain]
        H1 -->|PKIX Validation| I1[CertificationChainValidation Result]
        G --> H2[ValidateCertificateChainUsingDirectTrust]
        H2 -->|Direct Trust Validation| I2[CertificationChainValidation Result]
    end

    I1 -->|Trusted| J((Pass))
    I1 -->|NotTrusted| K((Fail))
    I2 -->|Trusted| J((Pass))
    I2 -->|NotTrusted| K((Fail))
```

The library supports two validation strategies:

- **PKIX-based validation**: Traditional certificate chain validation using cryptographic PKIX algorithms
- **Direct-trust validation**: Direct certificate matching where the head certificate is compared against trust anchors
  by its complete DER encoding

## Implementation Choices

🧩 **Functional & Declarative Architecture**

The library favors Functional Interfaces and Composition over complex inheritance.
Patterns like `contraMap` allow developers to adapt query dialects, while the `or` and `plus` operators enable
the seamless merging of multiple trust sources.

🚀 **Non-Blocking & Coroutine Native**

Designed from the ground up for asynchronous environments (KMP):

- `suspend` everywhere: All I/O-bound and CPU-intensive tasks are suspendable.
- **Structured Concurrency**: Uses `SupervisorJob` and explicit `CoroutineDispatchers` to ensure stability.
- **Concurrency Guarding**: Features an `AsyncCache` to prevent redundant computations and "cache stampedes".

## Platform Support

The consultation module is a **Kotlin Multiplatform (KMP)** module.

- **commonMain**: Core logic and abstractions.
- **jvmAndAndroidMain**: Specific implementations for JVM and Android (e.g., `ValidateCertificateChainUsingPKIXJvm`).
- **iosMain**: iOS implementations backed by the internal `PKIXBridge` framework (SecTrust-based validation).

> [!IMPORTANT]
> **iOS Maven/Gradle consumers must link `PKIXBridge` themselves.** The published
> cinterop klib declares the Swift API but does not bundle the implementation.
> See [iOS support in the root README](../README.md#ios) and
> [docs/iOS-PKIXBridge.md](../docs/iOS-PKIXBridge.md) for the linker setup.

### Revocation checking

Revocation checking is delegated to the platform's PKIX implementation and is **enabled by default** on
both platforms. A chain whose revocation status cannot be established is reported as `NotTrusted`.
On iOS, OCSP is checked by `Security.framework`, while CRLs are checked by a `CheckRevocationIos`
the application supplies, because `Security.framework` never reports a positive response from a CRL.

| Platform      | Mechanism                                                                                                                                   | How to configure                                                                                       |
|---------------|---------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| JVM / Android | Whatever the JDK `PKIX` `CertPathValidator` is configured for (OCSP and/or CRL, see `ocsp.enable`, `com.sun.security.enableCRLDP`)          | `ValidateCertificateChainUsingPKIXJvm(customization = { ... })` — e.g. add a `PKIXRevocationChecker`   |
| iOS           | OCSP via `Security.framework` (`SecPolicyCreateRevocation`); CRL and mixed methods via a `CheckRevocationIos` supplied by the application; a positive response is required | `ValidateCertificateChainUsingPKIXIos(IosRevocationMethod.CRL, checkCrlRevocation)` or a `PKIXConfiguration` instance |

```kotlin
// The application supplies the CRL check, because Security.framework never reports
// a positive response from a CRL
val checkCrlRevocation = CheckRevocationIos { certificate, issuer ->
    // check `certificate` against the CRLs published by `issuer`
    IosRevocationStatus.Good
}

//
// accept whichever of OCSP/CRL the certificate advertises, trying CRL first
//

// jvm 
val anyPreferCrl = ValidateCertificateChainUsingPKIXJvm.withRevocationChecker {
  options = EnumSet.of(PKIXRevocationChecker.Option.PREFER_CRLS)
}
// iOS
val anyPreferCrl = ValidateCertificateChainUsingPKIXIos(IosRevocationMethod.ANY_PREFER_CRL, checkCrlRevocation)

//
// use CRLs instead of OCSP
//

// jvm
val validator = ValidateCertificateChainUsingPKIXJvm.withRevocationChecker {
  options = EnumSet.of(PKIXRevocationChecker.Option.PREFER_CRLS, PKIXRevocationChecker.Option.NO_FALLBACK)
}
// iOS
val validator = ValidateCertificateChainUsingPKIXIos(IosRevocationMethod.CRL, checkCrlRevocation)

// iOS: disable revocation checking entirely (e.g. offline tests)
val noRevocation = ValidateCertificateChainUsingPKIXIos(IosRevocationMethod.CRL, isRevocationEnabled = false)
// or via the native configuration
val noRevocationConfig = ValidateCertificateChainUsingPKIXIos(PKIXConfiguration(isRevocationEnabled = false))
```

The `119602-consultation` iOS entry points take the PKIX validator as a parameter, so the same
choice applies whether anchors come from downloaded LoTEs (`EudiwIosTrust.cached` / `nonCached`)
or from certificates bundled with the app (`EudiwIosTrust.usingBundledAnchors`). The overloads
without validator parameters keep the default (OCSP):

```kotlin
val anchors = BundledAnchors().apply { wrpac = listOf(wrpacCaDer) }

// bundled anchors, CRL-only revocation checking
val bundledCrl = EudiwIosTrust.usingBundledAnchors(
    anchors = anchors,
    method = BundledAnchorMethod.PKIX,
    pkix = ValidateCertificateChainUsingPKIXIos(IosRevocationMethod.CRL, checkCrlRevocation),
)
```

Swift consumers of the `PKIXBridge` framework use the same options directly:

```swift
// The application supplies the CRL checker, because Security.framework never reports
// a positive response from a CRL
let crlChecker: PKIXRevocationChecker = MyCrlChecker()
let config = PKIXConfiguration(isRevocationEnabled: true, revocationMethod: .crl)
let validator = PKIXValidator(configuration: config, crlChecker: crlChecker)
```

> [!NOTE]
> Direct-trust validation (`IsChainTrustedForEUDIW` / `IsChainTrustedForAttestation` matching the head certificate
> against a trust anchor) performs no revocation checking on any platform.

## Examples

### Combining trust anchors from multiple sources

```kotlin
// 1. Define your specific trust fetchers
val nationalIdFetcher = GetTrustAnchors<VerificationContext, TrustAnchor> { query ->
    // Logic to fetch anchors from a local Secure Element or Government LOTL
    loadGovernmentRoots()
}

val universityFetcher = GetTrustAnchors<VerificationContext, TrustAnchor> { query ->
    // Logic to fetch anchors from a Sector-Specific University Trust List
    loadEducationRoots()
}

// 2. Create IsChainTrustedForContext instances
val isChainTrustedForPID = IsChainTrustedForContext(
    supportedContexts = setOf<VerificationContext>(VerificationContext.PID),
    getTrustAnchors = nationalIdFetcher,
    validateCertificateChain = ValidateCertificateChainUsingDirectTrustJvm
)

val isChainTrustedForUniversityDiploma = IsChainTrustedForContext(
    supportedContexts = setOf<VerificationContext>(VerificationContext.EAA("UniversityDiploma")),
    getTrustAnchors = universityFetcher,
    validateCertificateChain = ValidateCertificateChainUsingDirectTrustJvm
)

// 3. Combine the validators using ComposeChainTrust
val isChainTrusted = ComposeChainTrust.of(isChainTrustedForPID, isChainTrustedForUniversityDiploma)

// 4. Usage in the validation engine
val pidIssuanceResult = isChainTrusted(chain, VerificationContext.PID)
```

### Using cached() for in-memory caching (`Disposable`)

You can add transparent in-memory caching to any `GetTrustAnchors` source using the `cached()` decorator.

Important: The source returned by `cached()` is `Disposable`. You must manage its lifecycle and call `dispose()` when
it is no longer needed to release resources and stop background operations.

```kotlin
// 1. Define a base trust anchors source
// and decorate it with caching
val cachedGetTrustAnchors = GetTrustAnchors<VerificationContext, TrustAnchor> { ctx ->
    // Fetch anchors for the given context
    fetchAnchorsFor(ctx)
}.cached(
    ttl = 10.minutes,
    expectedQueries = 10
)

// 2. Use the cached source with IsChainTrustedForContext
useResources {
  val getTrustAnchors = cachedGetTrustAnchors.bind()
  val isChainTrusted = getTrustAnchors.validator(
    supportedQueries = setOf(VerificationContext.PID),
    validateCertificateChain = ValidateCertificateChainUsingPKIXJvm()
  )

  val result = isChainTrusted(chain, VerificationContext.PID)
}
```

Notes:

- `cached()` prevents duplicate concurrent computations for the same query and refreshes entries after `ttl`.
- Failing to `dispose()` the cached source may keep background coroutines alive longer than needed and retain memory.
- Register the `Disposable` with a DI framework to ensure it is closed when no longer needed.

---

## See Also

- **[Root README](../README.md)** - Project overview and installation
- **[Consultation-DSS Module](../consultation-dss/README.md)** - ETSI Trusted Lists support via DSS
- **[119602-data-model Module](../119602-data-model/README.md)** - ETSI TS 119 602 LoTE JSON data model