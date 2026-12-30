package darcy.veterinary.repository

import darcy.veterinary.domain.model.AccessState

interface AccessRepository {
    fun load(): AccessState

    /** Stores all of [state] or none of it. A state that is stored already writes nothing. */
    fun save(state: AccessState)
}
