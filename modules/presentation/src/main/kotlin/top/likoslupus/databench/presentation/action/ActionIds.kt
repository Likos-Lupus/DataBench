package top.likoslupus.databench.presentation.action

object ActionIds {

    val WORKSPACE_OPEN = ActionId("databench.workspace.open")
    val WORKSPACE_REFRESH = ActionId("databench.workspace.refresh")

    val DATAPACK_NEW = ActionId("databench.datapack.new")
    val DATAPACK_VALIDATE = ActionId("databench.datapack.validate")
    val DATAPACK_RELOAD = ActionId("databench.datapack.reload")
    val DATAPACK_RUN_FUNCTION = ActionId("databench.datapack.runFunction")

    val FILE_OPEN = ActionId("databench.file.open")
    val FILE_NEW = ActionId("databench.file.new")
    val FILE_SAVE = ActionId("databench.file.save")
    val FILE_SAVE_ALL = ActionId("databench.file.saveAll")
    val FILE_REVERT = ActionId("databench.file.revert")
    val FILE_MOVE = ActionId("databench.file.move")
    val FILE_RENAME = ActionId("databench.file.rename")
    val FILE_DELETE = ActionId("databench.file.delete")
    val FILE_COPY_PATH = ActionId("databench.file.copyPath")
    val FILE_COPY_RESOURCE_ID = ActionId("databench.file.copyResourceId")

    val TAB_CLOSE = ActionId("databench.tab.close")
    val TAB_CLOSE_OTHERS = ActionId("databench.tab.closeOthers")
    val TAB_CLOSE_ALL = ActionId("databench.tab.closeAll")
    val TAB_PIN = ActionId("databench.tab.pin")
    val EDITOR_SPLIT_RIGHT = ActionId("databench.editor.splitRight")

    val EDITOR_UNDO = ActionId("databench.editor.undo")
    val EDITOR_REDO = ActionId("databench.editor.redo")
    val EDITOR_CUT = ActionId("databench.editor.cut")
    val EDITOR_COPY = ActionId("databench.editor.copy")
    val EDITOR_PASTE = ActionId("databench.editor.paste")
    val EDITOR_SELECT_ALL = ActionId("databench.editor.selectAll")
    val EDITOR_CONTEXT_ACTIONS = ActionId("databench.inspection.showContextActions")
    val EDITOR_COMPLETE = ActionId("databench.editor.complete")
    val EDITOR_SMART_COMPLETE = ActionId("databench.editor.smartComplete")
    val EDITOR_REFORMAT = ActionId("databench.editor.reformat")
    val REFACTOR_THIS = ActionId("databench.refactor.this")

    val NAVIGATION_SEARCH_EVERYWHERE = ActionId("databench.navigation.searchEverywhere")
    val NAVIGATION_FIND_ACTION = ActionId("databench.navigation.findAction")
    val NAVIGATION_GO_TO_FILE = ActionId("databench.navigation.goToFile")
    val NAVIGATION_RECENT_FILES = ActionId("databench.navigation.recentFiles")
    val NAVIGATION_NEXT_PROBLEM = ActionId("databench.navigation.nextProblem")
    val NAVIGATION_PREVIOUS_PROBLEM = ActionId("databench.navigation.previousProblem")
    val NAVIGATION_GO_TO_DEFINITION = ActionId("databench.navigation.goToDefinition")
    val NAVIGATION_FIND_USAGES = ActionId("databench.navigation.findUsages")

    val TOOLWINDOW_PROJECT = ActionId("databench.toolwindow.project")
    val TOOLWINDOW_STRUCTURE = ActionId("databench.toolwindow.structure")
    val TOOLWINDOW_DATAPACK = ActionId("databench.toolwindow.datapack")
    val TOOLWINDOW_PROBLEMS = ActionId("databench.toolwindow.problems")
    val TOOLWINDOW_RUN = ActionId("databench.toolwindow.run")
    val TOOLWINDOW_OUTPUT = ActionId("databench.toolwindow.output")
    val TOOLWINDOW_SEARCH_RESULTS = ActionId("databench.toolwindow.searchResults")

    val PROJECT_EXPAND_ALL = ActionId("databench.project.expandAll")
    val PROJECT_COLLAPSE_ALL = ActionId("databench.project.collapseAll")

    val SETTINGS_OPEN = ActionId("databench.settings.open")
    val KEYMAP_OPEN = ActionId("databench.keymap.open")
    val KEYMAP_RESET = ActionId("databench.keymap.reset")
    val VIEW_RESET_LAYOUT = ActionId("databench.view.resetLayout")
    val VIEW_TOGGLE_STRIPE_LABELS = ActionId("databench.view.toggleStripeLabels")
    val VIEW_TOGGLE_BREADCRUMBS = ActionId("databench.view.toggleBreadcrumbs")
    val VIEW_HIDE_ALL_WINDOWS = ActionId("databench.view.hideAllWindows")

    val DEBUG_THEME_PREVIEW = ActionId("databench.debug.themePreview")
    val DEBUG_ACTION_INSPECTOR = ActionId("databench.debug.actionInspector")

}
