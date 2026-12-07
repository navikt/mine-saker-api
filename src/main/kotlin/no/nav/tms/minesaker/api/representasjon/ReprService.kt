package no.nav.tms.minesaker.api.representasjon

import com.fasterxml.jackson.annotation.JsonIgnore
import no.nav.tms.token.support.user.token.verification.UserPrincipal

class ReprService(
    private val reprConsumer: ReprConsumer,
    private val navnFetcher: NavnFetcher
) {
    suspend fun getFullmaktForhold(user: UserPrincipal): Representantforhold {
        val kanRepresentere = reprConsumer.getRepresenterte(user)

        val navn = getNavn(kanRepresentere)

        val fullmaktsGivere = kanRepresentere.fullmakt
            .distinct()
            .map {
                RepresentertLegacy(
                    navn = navn[it.fullmaktsgiver]?.fullnavn() ?: it.fullmaktsgiver,
                    ident = it.fullmaktsgiver,
                    type = Representasjonstype.Fullmakt
                )
            }

        val vergehavere = kanRepresentere.vergemaal
            .map {
                RepresentertLegacy(
                    navn = navn[it.vergehaver]?.fullnavn()  ?: it.vergehaver,
                    ident = it.vergehaver,
                    type = Representasjonstype.Verge
                )
            }

        val representerte = kanRepresentere.typerPerRepresentert()
            .map { (ident, typer) ->
                Representert(
                    ident = ident,
                    personNavn = navn[ident],
                    typer = typer
                )
            }.sortedWith(compareBy(
                {it.personNavn?.etternavn},
                {it.personNavn?.fornavn},
                {it.personNavn?.mellomnavn},
                {it.ident}
            ))


        return Representantforhold(
            navn = navnFetcher.getNavn(user)?.fullnavn() ?: user.ident,
            ident = user.ident,
            fullmaktsgivere = fullmaktsGivere,
            vergehavere = vergehavere,
            representerte = representerte
        )
    }

    suspend fun validateForhold(user: UserPrincipal, giverIdent: String): Representert {
        val kanRepresentere = reprConsumer.getRepresenterte(user)

        return kanRepresentere.typerPerRepresentert()
            .find { it.first == giverIdent }
            ?.let { (_, typer) ->
                Representert(
                    ident = giverIdent,
                    personNavn = navnFetcher.getNavn(giverIdent),
                    typer = typer
                )
            } ?: throw UgyldigRepresentantException("Manglende forhold", representert = giverIdent, representant = user.ident)

    }

    private fun getNavn(kanRepresentere: KanRepresentere): Map<String, PersonNavn> {
        val identer = kanRepresentere.run {
            fullmakt.map { it.fullmaktsgiver } + vergemaal.map { it.vergehaver }
        }

        return navnFetcher.getNavn(identer)
    }

    private fun KanRepresentere.typerPerRepresentert(): List<Pair<String, List<Representasjonstype>>> {
        return listOf(
            fullmakt.distinct().map { it.fullmaktsgiver to Representasjonstype.Fullmakt },
            vergemaal.distinct().map { it.vergehaver to Representasjonstype.Verge }
        )
            .flatten()
            .groupBy(Pair<String, Representasjonstype>::first) { it.second }
            .toList()
    }
}

data class Representantforhold(
    val navn: String,
    val ident: String,
    val fullmaktsgivere: List<RepresentertLegacy>,
    val vergehavere: List<RepresentertLegacy>,
    val representerte: List<Representert>
) {
    @Deprecated("Feilaktig stor bokstav") val fullmaktsGivere = fullmaktsgivere
    @Deprecated("Feiltolkning av ord") val verger = vergehavere
}

data class RepresentertLegacy(
    val navn: String,
    val ident: String,
    val type: Representasjonstype
)

data class Representert(
    val ident: String,
    val typer: List<Representasjonstype>,
    @JsonIgnore val personNavn: PersonNavn? // for sorting
) {
    val navn: String = personNavn?.fullnavn() ?: ident
}

enum class Representasjonstype {
    Fullmakt, Verge
}

class UgyldigRepresentantException(
    override val message: String,
    val representert: String,
    val representant: String
): IllegalArgumentException(message)
