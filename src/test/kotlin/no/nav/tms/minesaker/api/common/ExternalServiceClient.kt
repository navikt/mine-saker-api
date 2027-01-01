package no.nav.tms.minesaker.api.common

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.jackson.jackson
import io.ktor.server.routing.Route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import no.nav.tms.minesaker.api.setup.jsonConfig
import java.net.URL

internal fun ApplicationTestBuilder.externalServiceClient(endpoint: URL, routes: Route.() -> Unit): HttpClient {
    externalServices {
        hosts(endpoint.toString()) {
            routing { routes() }
        }
    }

    return createClient {
        install(ContentNegotiation) {
            jackson { jsonConfig() }
        }
        install(HttpTimeout)
    }
}
