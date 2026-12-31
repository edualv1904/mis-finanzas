package com.misfinanzas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Las preferencias viajan dentro de la copia de la base, en una tabla aparte: montos del banco por corte,
 * topes, orden de tarjetas, lo marcado "No es esto"… Así el respaldo sigue siendo un solo archivo.
 */
object AjustesEnRespaldo {
    const val TABLA = "respaldo_ajustes"

    /** Completas. Fuera quedan `escucha` y `split_widget`, que son de cada instalación. */
    private val ARCHIVOS = listOf("ajustes", "estados_tarjeta", "cobros", "debo", "topes", "registro", "avisos_pago", "presupuesto", "documentos", "alcanza", "metas", "recibos", "lineas", "sms_cobros")
    /** De `respaldo` solo dónde quedó en Drive cada split y cada foto; la conexión y el WiFi son de cada instalación. */
    private const val RESPALDO = "respaldo"
    private val DE_RESPALDO = setOf("tickets", "splits")

    fun guardar(ctx: Context, copia: File) = SQLiteDatabase.openDatabase(copia.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
        db.beginTransaction()
        try {
            db.execSQL("DROP TABLE IF EXISTS $TABLA")
            db.execSQL("CREATE TABLE $TABLA (archivo TEXT NOT NULL, clave TEXT NOT NULL, tipo TEXT NOT NULL, valor TEXT NOT NULL)")
            for (a in ARCHIVOS + RESPALDO) for ((k, v) in ctx.getSharedPreferences(a, Context.MODE_PRIVATE).all) {
                if (a == RESPALDO && k !in DE_RESPALDO) continue
                val filas = when (v) {
                    is Boolean -> listOf("b" to "$v")
                    is Int -> listOf("i" to "$v")
                    is Long -> listOf("l" to "$v")
                    is Float -> listOf("f" to "$v")
                    is String -> listOf("s" to v)
                    is Set<*> -> v.map { "c" to it.toString() }
                    else -> emptyList()
                }
                for ((tipo, valor) in filas) db.execSQL("INSERT INTO $TABLA VALUES (?, ?, ?, ?)", arrayOf(a, k, tipo, valor))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Un respaldo de antes de que se guardaran no trae la tabla: entonces no cambia nada. */
    fun aplicar(ctx: Context, de: SQLiteDatabase) {
        val hay = de.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(TABLA)).use { it.moveToFirst() }
        if (!hay) return
        class Fila(val archivo: String, val clave: String, val tipo: String, val valor: String)
        val filas = de.rawQuery("SELECT archivo, clave, tipo, valor FROM $TABLA", null).use { c ->
            generateSequence { if (c.moveToNext()) Fila(c.getString(0), c.getString(1), c.getString(2), c.getString(3)) else null }.toList()
        }.groupBy { it.archivo }
        for (a in ARCHIVOS + RESPALDO) {
            val e = ctx.getSharedPreferences(a, Context.MODE_PRIVATE).edit()
            if (a == RESPALDO) DE_RESPALDO.forEach { e.remove(it) } else e.clear()
            for ((clave, l) in filas[a].orEmpty().groupBy { it.clave }) {
                val v = l.first().valor
                when (l.first().tipo) {
                    "b" -> e.putBoolean(clave, v.toBoolean())
                    "i" -> e.putInt(clave, v.toInt())
                    "l" -> e.putLong(clave, v.toLong())
                    "f" -> e.putFloat(clave, v.toFloat())
                    "s" -> e.putString(clave, v)
                    "c" -> e.putStringSet(clave, l.map { it.valor }.toSet())
                }
            }
            e.commit()
        }
    }
}
