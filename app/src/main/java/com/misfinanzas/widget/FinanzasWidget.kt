package com.misfinanzas.widget

import androidx.glance.appwidget.SizeMode
import androidx.glance.LocalSize
import androidx.compose.ui.unit.DpSize
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.launch
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.graphics.Color
import com.misfinanzas.CapturaRapidaActivity
import com.misfinanzas.MainActivity
import com.misfinanzas.data.FinanzasDb
import com.misfinanzas.ui.Iconos
import com.misfinanzas.ui.Tinta
import com.misfinanzas.ui.TintaSuave
import com.misfinanzas.ui.dinero
import com.misfinanzas.Ajustes
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.ZoneId

class FinanzasWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(CHICO, ALTO))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Ajustes.cargar(context)
        val dao = FinanzasDb.get(context).dao()
        val zona = ZoneId.systemDefault()
        val hoy = LocalDate.now()
        val lunes = hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        fun ms(d: LocalDate) = d.atStartOfDay(zona).toInstant().toEpochMilli()

        val rangoSemana = ms(lunes) to ms(lunes.plusWeeks(1))
        val rangoHoy = ms(hoy) to ms(hoy.plusDays(1))
        val semanaInicial = dao.sumaGastos(rangoSemana.first, rangoSemana.second)
        val hoyInicial = dao.sumaGastos(rangoHoy.first, rangoHoy.second)

        // provideGlance solo corre al "despertar" el widget; las actualizaciones posteriores solo
        // redibujan. Por eso los totales se escuchan de la base de datos en vez de leerse una vez.
        provideContent {
            val totalSemana by remember { dao.observarSumaGastos(rangoSemana.first, rangoSemana.second) }.collectAsState(semanaInicial)
            val totalHoy by remember { dao.observarSumaGastos(rangoHoy.first, rangoHoy.second) }.collectAsState(hoyInicial)
            Contenido(totalSemana, totalHoy)
        }
    }

    @Composable
    private fun Contenido(totalSemana: Double, totalHoy: Double) {
        val tinta = ColorProvider(Tinta)
        val suave = ColorProvider(TintaSuave)
        val alto = LocalSize.current.height >= ALTO.height // cabe el nombre de cada atajo
        Column(GlanceModifier.fillMaxSize().background(Color.White).cornerRadius(20.dp).padding(14.dp)) {
            Row(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.Top) {
                Column(GlanceModifier.defaultWeight()) {
                    Text("Gastado esta semana", style = TextStyle(color = suave, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                    Text(dinero(totalSemana), maxLines = 1, style = TextStyle(color = tinta, fontSize = 26.sp, fontWeight = FontWeight.Bold))
                }
                Box(GlanceModifier.cornerRadius(12.dp).background(Gris).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("Hoy ${dinero(totalHoy)}", maxLines = 1, style = TextStyle(color = suave, fontSize = 12.sp))
                }
            }
            Spacer(if (alto) GlanceModifier.defaultWeight() else GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                ATAJOS.forEachIndexed { i, nombre ->
                    val estilo = Iconos.de(nombre)
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    Box(
                        GlanceModifier
                            .defaultWeight()
                            .height(if (alto) 68.dp else 40.dp)
                            .cornerRadius(if (alto) 16.dp else 12.dp)
                            .background(Gris)
                            .clickable(
                                actionStartActivity<CapturaRapidaActivity>(
                                    actionParametersOf(KEY_CATEGORIA to nombre)
                                )
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                provider = ImageProvider(estilo.icono),
                                contentDescription = nombre,
                                colorFilter = ColorFilter.tint(tinta),
                                modifier = GlanceModifier.size(20.dp),
                            )
                            if (alto) Text(nombre, GlanceModifier.padding(top = 6.dp), maxLines = 1, style = TextStyle(color = tinta, fontSize = 10.sp, fontWeight = FontWeight.Medium))
                        }
                    }
                }
            }
            Spacer(if (alto) GlanceModifier.defaultWeight() else GlanceModifier.height(6.dp))
            Box(
                GlanceModifier
                    .fillMaxWidth()
                    .height(if (alto) 48.dp else 40.dp)
                    .cornerRadius(if (alto) 24.dp else 20.dp)
                    .background(Tinta)
                    .clickable(actionStartActivity<CapturaRapidaActivity>()),
                contentAlignment = Alignment.Center,
            ) {
                Text("Agregar movimiento", style = TextStyle(color = ColorProvider(Color.White), fontSize = 14.sp, fontWeight = FontWeight.Medium))
            }
        }
    }

    private companion object {
        val CHICO = DpSize(180.dp, 110.dp)
        val ALTO = DpSize(250.dp, 220.dp)

        /** Gris de las fichas del diseño (los widgets siempre van en claro). */
        val Gris = Color(0xFFF4F5F7)
        val ATAJOS = listOf("Comida", "Súper", "Transporte", "Gasolina")
        val KEY_CATEGORIA = ActionParameters.Key<String>(CapturaRapidaActivity.EXTRA_CATEGORIA)
    }
}

class FinanzasWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FinanzasWidget()
}

/**
 * Al instalar una versión nueva, Android deja el widget en "cargando" hasta su próxima actualización
 * (hasta 30 min). Este aviso llega justo después de instalar y lo redibuja de inmediato.
 */
class AppActualizadaReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: android.content.Intent) {
        if (intent.action != android.content.Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pendiente = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            try {
                FinanzasWidget().updateAll(ctx.applicationContext)
                SplitWidget.refrescar(ctx)
            } finally {
                pendiente.finish()
            }
        }
    }
}
