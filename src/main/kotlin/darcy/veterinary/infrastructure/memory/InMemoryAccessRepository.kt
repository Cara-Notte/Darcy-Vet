package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.repository.AccessRepository

class InMemoryAccessRepository : AccessRepository {
    private var state = AccessState()

    override fun load(): AccessState = state

    override fun save(state: AccessState) {
        this.state = state
    }
}
