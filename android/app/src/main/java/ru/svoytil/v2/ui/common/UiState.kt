package ru.svoytil.v2.ui.common

/**
 * Общий UDF-контракт (MVVM+MVI). Каждый экран держит свой `StateFlow<XxxUiState>`,
 * но для однотипных экранов загрузка/ошибка выражаются этим sealed-типом.
 */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Error(val message: String? = null) : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
}
