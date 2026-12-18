package eu.kanade.tachiyomi.extension.es.yuriisland

import eu.kanade.tachiyomi.source.model.Filter

class StatusFilter :
    Filter.Select<String>(
        "Estado",
        arrayOf("Todos los estados", "En emisión", "Finalizada", "Pausada"),
    )

class OrderByFilter :
    Filter.Select<String>(
        "Ordenar por",
        arrayOf("Más recientes", "Título A-Z", "Más capítulos"),
    )
