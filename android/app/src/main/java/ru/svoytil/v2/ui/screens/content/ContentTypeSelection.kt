package ru.svoytil.v2.ui.screens.content

import ru.svoytil.v2.domain.model.ContentMaterialType
import javax.inject.Inject
import javax.inject.Singleton

/** Передача выбранного в модалке типа контента между Dashboard и редактором. */
@Singleton
class ContentTypeSelection @Inject constructor() {
    var type: ContentMaterialType = ContentMaterialType.NEWS
}
