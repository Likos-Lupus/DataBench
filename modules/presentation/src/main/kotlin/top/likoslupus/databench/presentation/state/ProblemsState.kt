package top.likoslupus.databench.presentation.state

enum class ProblemsTab {

    FILE,
    PROJECT_ERRORS,

}

enum class ProblemsCommand {

    FILE,
    PROJECT_ERRORS,
    REFRESH,
    CANCEL,

}

enum class InspectionPhase {

    IDLE,
    WAITING,
    INSPECTING,
    COMPLETE,
    PARTIAL,
    CANCELLED,
    FAILED,
    UNAVAILABLE,

}

data class InspectionProgress(
    val phase: InspectionPhase = InspectionPhase.IDLE,
    val processed: Int = 0,
    val total: Int = 0,
    val failure: String? = null,
) {

    val running get() = phase == InspectionPhase.WAITING || phase == InspectionPhase.INSPECTING

}
