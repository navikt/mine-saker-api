package no.nav.tms.minesaker.api.journalpost

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.kotest.matchers.shouldBe
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.auth.*
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.mockk
import no.nav.dokument.saf.selvbetjening.generated.dto.AlleJournalposter
import no.nav.dokument.saf.selvbetjening.generated.dto.HentJournalpost
import no.nav.dokument.saf.selvbetjening.generated.dto.allejournalposter.Dokumentoversikt
import no.nav.dokument.saf.selvbetjening.generated.dto.enums.Journalposttype
import no.nav.dokument.saf.selvbetjening.generated.dto.enums.Variantformat
import no.nav.dokument.saf.selvbetjening.generated.dto.hentjournalpost.DokumentInfo
import no.nav.dokument.saf.selvbetjening.generated.dto.hentjournalpost.Dokumentvariant
import no.nav.tms.minesaker.api.common.externalServiceClient
import no.nav.tms.minesaker.api.journalpost.query.AlleJournalposterRequest
import no.nav.tms.minesaker.api.journalpost.query.GraphQLResponse
import no.nav.tms.minesaker.api.journalpost.query.HentJournalpostV2Request
import no.nav.tms.minesaker.api.mineSakerApi
import no.nav.tms.minesaker.api.representasjon.ReprTestSessionStore
import no.nav.tms.minesaker.api.setup.TokendingsExchange
import no.nav.tms.minesaker.api.setup.createUrl
import no.nav.tms.token.support.user.token.verification.Issuer
import no.nav.tms.token.support.user.token.verification.LevelOfAssurance
import no.nav.tms.token.support.user.token.verificaton.mock.userTokenMock
import org.junit.jupiter.api.Test
import no.nav.dokument.saf.selvbetjening.generated.dto.hentjournalpost.Journalpost as HentSafJournalpost

class SorteringsdatoApiTest {

    private val objectMapper = jacksonObjectMapper()
    private val ident = "111"

    private val datoFraSaf = "2025-01-15T00:30:00"
    private val forventetDatoFraApi = "2025-01-14T23:30:00Z"

    @Test
    fun `alle journalposter returnerer sorteringsdato og opprettet fra SAF konvertert fra norsk tid til UTC`() =
        journalpostApiTest { client ->
            val journalpost = client.get("v2/journalposter/alle").json().first()

            journalpost["sorteringsdato"].asText() shouldBe forventetDatoFraApi
            journalpost["opprettet"].asText() shouldBe forventetDatoFraApi
        }

    @Test
    fun `hent journalpost returnerer sorteringsdato og opprettet fra SAF konvertert fra norsk tid til UTC`() =
        journalpostApiTest { client ->
            val journalpost = client.get("v2/journalposter/journalpost/123").json()

            journalpost["sorteringsdato"].asText() shouldBe forventetDatoFraApi
            journalpost["opprettet"].asText() shouldBe forventetDatoFraApi
        }

    @Test
    fun `siste journalposter returnerer sorteringsdato og opprettet fra SAF konvertert fra norsk tid til UTC`() =
        journalpostApiTest { client ->
            val journalpost = client.get("v2/journalposter/siste").json().first()

            journalpost["sorteringsdato"].asText() shouldBe forventetDatoFraApi
            journalpost["opprettet"].asText() shouldBe forventetDatoFraApi
        }

    private suspend fun HttpResponse.json(): JsonNode {
        status shouldBe HttpStatusCode.OK
        return objectMapper.readTree(bodyAsText())
    }

    private fun alleJournalposterFraSaf(datoSortering: String) = AlleJournalposter.Result(
        Dokumentoversikt(listOf(JournalpostTestData.inngaaendeDokument(sorteringsdato = datoSortering)))
    )

    private fun hentJournalpostFraSaf(datoSortering: String) = HentJournalpost.Result(
        HentSafJournalpost(
            tittel = "Dummytittel",
            tema = "AAP",
            journalpostId = "123",
            journalposttype = Journalposttype.I,
            datoSortering = datoSortering,
            dokumenter = listOf(
                DokumentInfo(
                    tittel = "Dummytittel med arkivert",
                    dokumentInfoId = "dummyId001",
                    dokumentvarianter = listOf(
                        Dokumentvariant(Variantformat.ARKIV, true, listOf("ok"), "PDF", 1_000_000)
                    )
                )
            )
        )
    )

    private fun journalpostApiTest(testBlock: suspend (HttpClient) -> Unit) = testApplication {
        val safEndpoint = createUrl("http://saf")
        val safHttpClient = externalServiceClient(safEndpoint) {
            post("/graphql") {
                call.request.headers[HttpHeaders.Authorization] shouldBe "Bearer <dummytoken>"
                val body = objectMapper.readTree(call.receiveText())
                val safSvar = when (body["query"].asText()) {
                    AlleJournalposterRequest.queryString -> {
                        body["variables"]["ident"].asText() shouldBe ident
                        alleJournalposterFraSaf(datoFraSaf)
                    }
                    HentJournalpostV2Request.queryString -> {
                        body["variables"]["journalpostId"].asText() shouldBe "123"
                        hentJournalpostFraSaf(datoFraSaf)
                    }
                    else -> error("Ukjent spørring til SAF")
                }
                call.respondText(objectMapper.writeValueAsString(GraphQLResponse(safSvar)), ContentType.Application.Json)
            }
        }

        val safService = SafService(
            safConsumer = SafConsumer(safHttpClient, safEndpoint),
            tokendingsExchange = mockk<TokendingsExchange>().also {
                coEvery { it.safToken(any()) } returns "<dummytoken>"
            }
        )

        application {
            mineSakerApi(
                safService = safService,
                digiSosConsumer = mockk(),
                httpClient = safHttpClient,
                corsAllowedOrigins = "*",
                reprService = mockk(),
                reprSessionStore = ReprTestSessionStore(),
                authConfig = {
                    authentication {
                        userTokenMock {
                            levelOfAssurance = LevelOfAssurance.High
                            enableDefaultAuthentication {
                                tokenIssuer = Issuer.IdPorten
                                tokenIdent = ident
                            }
                        }
                    }
                }
            )
        }

        testBlock(client)
    }
}
