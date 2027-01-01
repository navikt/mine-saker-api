package no.nav.tms.minesaker.api.journalpost

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.http.*
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.testing.testApplication
import io.ktor.utils.io.*
import no.nav.dokument.saf.selvbetjening.generated.dto.AlleJournalposter
import no.nav.tms.minesaker.api.common.externalServiceClient
import no.nav.tms.minesaker.api.journalpost.query.AlleJournalposterRequest
import no.nav.tms.minesaker.api.journalpost.query.GraphQLError
import no.nav.tms.minesaker.api.journalpost.query.GraphQLResponse
import no.nav.tms.minesaker.api.setup.*
import org.junit.jupiter.api.Test

internal class SafConsumerTest {

    private val objectMapper = jacksonObjectMapper()
    private val safEndpoint = createUrl("https://saf")
    private val dummyToken = "<access_token>"
    private val dummyIdent = "123"
    private val request = AlleJournalposterRequest.create(dummyIdent)

    @Test
    fun `Skal kunne hente journalposter`() {
        val externalResponse = response()

        graphqlTest(objectMapper.writeValueAsString(externalResponse)) { consumer ->
            val internalSakstema = consumer.alleJournalposter(request, dummyToken)
            val externalSakstema = externalResponse.data!!.dokumentoversiktSelvbetjening.journalposter
            internalSakstema.shouldBeInstanceOf<List<Journalpost>>()
            internalSakstema.first().temakode shouldBe externalSakstema[0].tema
            internalSakstema shouldNotBe externalSakstema
        }
    }

    @Test
    fun `Skal takle at det oppstaar en http-feil, og kaste en intern feil videre`() =
        graphqlTest(objectMapper.writeValueAsString(response()), HttpStatusCode.BadRequest) { consumer ->
            shouldThrow<CommunicationException> {
                consumer.alleJournalposter(request, dummyToken)
            }
        }

    @Test
    fun `Skal takle at graphQL rapporterer en feil, skal da kaste en intern feil videre`() {
        val externalErrorResponse = responseWithError()

        graphqlTest(objectMapper.writeValueAsString(externalErrorResponse)) { consumer ->
            val exception = shouldThrow<SafResultException> {
                consumer.alleJournalposter(request, dummyToken)
            }
            exception.errors?.size shouldBe externalErrorResponse.errors?.size
            exception.extensions?.size shouldBe externalErrorResponse.extensions?.size
        }
    }

    @Test
    fun `Skal returnere data når GraphQL rapporterer både data og feil`() {
        val data = AlleJournalposterResultTestData.journalposterResult()

        graphqlTest(objectMapper.writeValueAsString(responseWithError(data))) { consumer ->
            val journalposter = consumer.alleJournalposter(request, dummyToken)
            journalposter.map { it.journalpostId } shouldBe data.dokumentoversiktSelvbetjening.journalposter.map { it.journalpostId }
        }
    }

    @Test
    fun `Skal takle uventede feil, og kaste en intern feil videre`() =
        graphqlTest("""{"invalid:"json"}""") { consumer ->
            shouldThrow<CommunicationException> {
                consumer.alleJournalposter(request, dummyToken)
            }
        }

    @Test
    fun `Skal kaste intern feil videre ved tomt data-felt, selv om graphQL ikke har feil i feillisten`() =
        graphqlTest(objectMapper.writeValueAsString(GraphQLResponse<Unit>())) { consumer ->
            shouldThrow<SafResultException> {
                consumer.alleJournalposter(request, dummyToken)
            }
        }

    @Test
    fun `Skal kunne hente et dokument`() {
        val bytes = "dummy data for å simulere binære data".toByteArray()

        dokumentTest(bytes) { consumer ->
            consumer.hentDokument("123", "456", false, dummyToken) {
                it.size shouldBe bytes.size
                it.receiveBody() shouldBe bytes
            }
        }
    }

    @Test
    fun `Skal takle at et dokument ikke blir funnet`() =
        dokumentTest(status = HttpStatusCode.NotFound) { consumer ->
            shouldThrow<DocumentNotFoundException> {
                consumer.hentDokument("123", "456", false, dummyToken) {}
            }
        }

    @Test
    fun `Skal rapportere forespurt variant ved manglende tilgang til dokument`() =
        dokumentTest(status = HttpStatusCode.Forbidden) { consumer ->
            val exception = shouldThrow<DocumentFormatNotAvailableException> {
                consumer.hentDokument("123", "456", true, dummyToken) {}
            }
            exception.requestedVariant shouldBe "SLADDET"
        }

    @Test
    fun `Skal takle serverfeil ved henting av dokument`() =
        dokumentTest(status = HttpStatusCode.InternalServerError) { consumer ->
            shouldThrow<CommunicationException> {
                consumer.hentDokument("123", "456", false, dummyToken) {}
            }
        }

    @Test
    fun `Skal takle at dokument fra saf er av annen type enn pdf`() {
        val bytes = """{"dokument": "response"}""".toByteArray()

        dokumentTest(bytes, ContentType.Application.Json) { consumer ->
            consumer.hentDokument("123", "456", false, dummyToken) {
                it.size shouldBe bytes.size
                it.contentType shouldBe ContentType.Application.Json
                it.receiveBody() shouldBe bytes
            }
        }
    }

    private fun graphqlTest(
        response: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        testBlock: suspend (SafConsumer) -> Unit
    ) = testApplication {
        val authorizations = mutableListOf<String?>()
        val httpClient = externalServiceClient(safEndpoint) {
            post("/graphql") {
                val body = objectMapper.readTree(call.receiveText())
                body["query"].asText() shouldBe request.query
                body["variables"]["ident"].asText() shouldBe dummyIdent
                authorizations += call.request.headers[HttpHeaders.Authorization]
                call.respondText(response, ContentType.Application.Json, status)
            }
        }

        testBlock(SafConsumer(httpClient, safEndpoint))
        authorizations shouldBe listOf("Bearer $dummyToken")
    }

    private fun dokumentTest(
        response: ByteArray = byteArrayOf(),
        contentType: ContentType? = null,
        status: HttpStatusCode = HttpStatusCode.OK,
        testBlock: suspend (SafConsumer) -> Unit
    ) = testApplication {
        val authorizations = mutableListOf<String?>()
        val httpClient = externalServiceClient(safEndpoint) {
            get("/rest/hentdokument/123/456") {
                authorizations += call.request.headers[HttpHeaders.Authorization]
                call.respondBytes(response, contentType, status)
            }
        }

        testBlock(SafConsumer(httpClient, safEndpoint))
        authorizations shouldBe listOf("Bearer $dummyToken")
    }
}

private suspend fun DokumentStream.receiveBody(): ByteArray {
    val buffer = ByteArray(size.toInt())
    channel.readFully(buffer)
    return buffer
}

private fun response(): GraphQLResponse<AlleJournalposter.Result> {
    val data = AlleJournalposterResultTestData.journalposterResult()
    return GraphQLResponse(data)
}

private fun responseWithError(data: AlleJournalposter.Result? = null): GraphQLResponse<AlleJournalposter.Result> {
    val error = GraphQLError("Feilet ved henting av data for bruker.")

    return GraphQLResponse(data, listOf(error))
}
