package top.likoslupus.databench.client.screen

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.*

class ProblemRowsTest {

    private val pack = checkNotNull(PackId.parse("example"))
    private val a = checkNotNull(WorkspacePath.parse(pack, "data/a/function/test.mcfunction"))
    private val b = checkNotNull(WorkspacePath.parse(pack, "data/b/function/test.mcfunction"))

    @Test
    fun collapsingOneGroupPreservesTheCountAndNavigationTargetsOfEqualNamedFiles() {
        val issue = ProblemUiState(
            1,
            ProblemSeverity.ERROR,
            UiText.literal("Invalid command"),
            path = a,
            line = 4,
            column = 2,
        )
        val state = ProblemsUiState(
            items = listOf(issue, issue.copy(id = 2, path = b), issue.copy(id = 3)),
            tab = ProblemsTab.PROJECT_ERRORS,
            collapsed = setOf(a),
            inspection = InspectionProgress(InspectionPhase.COMPLETE, 2, 2),
        )
        val rows = ProblemRows.build(state)
        assertEquals(listOf(a, b), rows.mapNotNull { it.problemGroup })
        assertEquals(listOf("2"), rows.first().suffix?.args)
        assertNotEquals(rows[0].detail, rows[1].detail)
        assertEquals(listOf(2L), rows.mapNotNull { it.id })
        assertEquals(":4:2", rows.last().suffix?.key)
    }

    @Test
    fun anIncompleteOrCancelledInspectionNeverReportsACleanProject() {
        val state = ProblemsUiState(tab = ProblemsTab.PROJECT_ERRORS)
        for (phase in listOf(
            InspectionPhase.CANCELLED,
            InspectionPhase.PARTIAL,
            InspectionPhase.INSPECTING,
        )) {
            val row = ProblemRows.build(state.copy(inspection = InspectionProgress(phase))).single()
            assertFalse(row.enabled)
            assertNotEquals("screen.databench.problems.cleanProject", row.label.key)
        }
    }

}
