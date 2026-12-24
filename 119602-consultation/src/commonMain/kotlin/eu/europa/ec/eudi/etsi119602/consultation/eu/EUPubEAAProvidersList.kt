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

import eu.europa.ec.eudi.etsi119602.datamodel.CountryCode
import eu.europa.ec.eudi.etsi119602.datamodel.ETSI19602
import eu.europa.ec.eudi.etsi119602.datamodel.MultiLanguageURI
import eu.europa.ec.eudi.etsi119602.datamodel.Uri

public val EUPubEAAProvidersList: EUListOfTrustedEntitiesProfile =
    EUListOfTrustedEntitiesProfile(
        listAndSchemeInformation =
        EUListAndSchemeInformationProfile(
            type = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_LOTE),
            statusDeterminationApproach = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_STATUS_DETERMINATION_APPROACH),
            schemeCommunityRules = listOf(MultiLanguageURI.en(Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_SCHEME_COMMUNITY_RULES))),
            schemeTerritory = CountryCode.EU,
            maxMonthsUntilNextUpdate = 6,
            historicalInformationPeriod = ValueRequirement.Absent,
        ),
        trustedEntities =
        EUTrustedEntitiesProfile(
            serviceTypeIdentifiers = ServiceTypeIdentifiers.IssuanceAndRevocation(
                issuance = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_SVC_TYPE_ISSUANCE),
                revocation = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_SVC_TYPE_REVOCATION),
            ),
            serviceDigitalIdentityMustHaveCertificates = false,
            serviceStatuses = ServiceStatuses.Applicable(
                active = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_SVC_STATUS_NOTIFIED),
                nonActive = Uri.parse(ETSI19602.EU_PUB_EAA_PROVIDERS_SVC_STATUS_WITHDRAWN),
            ),
            serviceDigitalIdentityCertificateType = ServiceDigitalIdentityCertificateType.EndEntityOrCA,
        ),
    )
