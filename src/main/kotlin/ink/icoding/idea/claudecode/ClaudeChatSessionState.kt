package ink.icoding.idea.claudecode

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

@Service(Service.Level.PROJECT)
@State(name = "ClaudeChatSessionState", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class ClaudeChatSessionState : PersistentStateComponent<ClaudeChatSessionState.Data> {

    data class SessionMeta(
        var id: String = "",
        var title: String = "",
        var resumeKey: String = "",
        var hasStarted: Boolean = false,
        var needsResync: Boolean = false
    )

    data class Data(
        var sessions: MutableList<SessionMeta> = mutableListOf(),
        var selectedSessionId: String = ""
    )

    private var data = Data()

    override fun getState(): Data = data

    override fun loadState(state: Data) {
        data = state
    }

    fun restoreSessions(): List<SessionMeta> = data.sessions.toList()

    fun selectedSessionId(): String = data.selectedSessionId

    fun saveSessions(sessions: List<SessionMeta>, selectedSessionId: String) {
        data.sessions = sessions.toMutableList()
        data.selectedSessionId = selectedSessionId
    }

    companion object {
        fun getInstance(project: Project): ClaudeChatSessionState = project.service()
    }
}

