package xyz.kalalokia.texto.data

sealed class CloseAction {
    object CloseSilently : CloseAction()
    data class PromptSave(val tab: Tab) : CloseAction()
    data class PromptSaveAs(val tab: Tab) : CloseAction()
}
