package no.nav.tms.minesaker.api.representasjon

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
                Representert(
                    navn = navn[it.fullmaktsgiver] ?: it.fullmaktsgiver,
                    ident = it.fullmaktsgiver,
                    type = Representasjonstype.Fullmakt
                )
            }

        val vergehavere = kanRepresentere.vergemaal
            .distinct()
            .map {
                Representert(
                    navn = navn[it.vergehaver] ?: it.vergehaver,
                    ident = it.vergehaver,
                    type = Representasjonstype.Verge
                )
            }

        return Representantforhold(
            navn = navnFetcher.getNavn(user) ?: user.ident,
            ident = user.ident,
            fullmaktsgivere = fullmaktsGivere,
            vergehavere = vergehavere
        )
    }

    suspend fun validateForhold(user: UserPrincipal, giverIdent: String, type: Representasjonstype): Representert {
        val kanRepresentere = reprConsumer.getRepresenterte(user)

        return if (type == Representasjonstype.Fullmakt) {
            kanRepresentere.fullmakt.find { it.fullmaktsgiver == giverIdent }
                ?.let {
                    Representert(
                        navn = navnFetcher.getNavn(giverIdent) ?: giverIdent,
                        ident = giverIdent,
                        type = Representasjonstype.Fullmakt

                    )
                } ?: throw UgyldigRepresentantException("Manglende forhold", representert = giverIdent, representant = user.ident)
        } else {
            kanRepresentere.vergemaal.find { it.vergehaver == giverIdent }
                ?.let {
                    Representert(
                        navn = navnFetcher.getNavn(giverIdent) ?: giverIdent,
                        ident = giverIdent,
                        type = Representasjonstype.Verge

                    )
                } ?: throw UgyldigRepresentantException("Manglende forhold", representert = giverIdent, representant = user.ident)
        }
    }

    private fun getNavn(kanRepresentere: KanRepresentere): Map<String, String> {
        val identer = kanRepresentere.run {
            fullmakt.map { it.fullmaktsgiver } + vergemaal.map { it.vergehaver }
        }

        return navnFetcher.getNavn(identer)
    }

    suspend fun token(user: UserPrincipal) = reprConsumer.token(user)
}

data class Representantforhold(
    val navn: String,
    val ident: String,
    val fullmaktsgivere: List<Representert>,
    val vergehavere: List<Representert>
) {
    @Deprecated("Feilaktig stor bokstav") val fullmaktsGivere = fullmaktsgivere
    @Deprecated("Feiltolkning av ord") val verger = vergehavere
}

data class Representert(
    val navn: String,
    val ident: String,
    val type: Representasjonstype
)

enum class Representasjonstype {
    Fullmakt, Verge
}

class UgyldigRepresentantException(
    override val message: String,
    val representert: String,
    val representant: String
): IllegalArgumentException(message)
