package no.nav.tms.minesaker.api.innsendte

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.http.*
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import no.nav.tms.minesaker.api.common.externalServiceClient
import no.nav.tms.minesaker.api.setup.CommunicationException
import no.nav.tms.minesaker.api.setup.TokendingsExchange
import no.nav.tms.minesaker.api.setup.createUrl
import no.nav.tms.minesaker.api.setup.jsonConfig
import no.nav.tms.token.support.user.token.verification.UserPrincipal
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

internal class DigiSosConsumerTest {

    private val objectMapper = jacksonObjectMapper().jsonConfig()
    private val digiSosEndpoint = createUrl("https://digisos")
    private val userToken = "<original>"
    private val user = mockk<UserPrincipal>().also {
        every { it.accessToken } returns userToken
    }

    private val tokendingsExchange = mockk<TokendingsExchange>().also {
        coEvery { it.digisosToken(userToken) } returns "<exchanged>"
    }

    @Test
    fun `returnerer true hvis bruker har noen innsendte søknader i ny tjeneste`() {
        val response = objectMapper.writeValueAsString(listOf(responseSisteEndretEnUkeSiden()))

        digiSosTest(response) { consumer ->
            consumer.harInnsendte(user) shouldBe true
        }
    }

    @Test
    fun `returnerer false hvis bruker ikke har innsendte søknader`() = digiSosTest("[]") { consumer ->
        consumer.harInnsendte(user) shouldBe false
    }

    @Test
    fun `kaster CommunicationException ved ugyldig JSON fra DigiSos`() = digiSosTest("invalid response") { consumer ->
        shouldThrow<CommunicationException> {
            consumer.harInnsendte(user)
        }
    }

    @Test
    fun `kaster CommunicationException ved HTTP-feil fra DigiSos`() = digiSosTest("[]", HttpStatusCode.BadGateway) { consumer ->
        shouldThrow<CommunicationException> {
            consumer.harInnsendte(user)
        }
    }

    private fun digiSosTest(
        response: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        testBlock: suspend (DigiSosConsumer) -> Unit
    ) = testApplication {
        val authorizations = mutableListOf<String?>()
        val httpClient = externalServiceClient(digiSosEndpoint) {
            get("/minesaker/innsendte") {
                authorizations += call.request.headers[HttpHeaders.Authorization]
                call.respondText(response, ContentType.Application.Json, status)
            }
        }

        testBlock(DigiSosConsumer(httpClient, tokendingsExchange, digiSosEndpoint))
        authorizations shouldBe listOf("Bearer <exchanged>")
    }
}

private fun responseSisteEndretEnUkeSiden() = DigiSosResponse(
    "Økonomisk sosialhjelp",
    "KOM",
    LocalDateTime.now().minusWeeks(1)
)
