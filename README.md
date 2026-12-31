# Mis Finanzas

App Android personal que **registra tus gastos sola leyendo las notificaciones** de Google Wallet y de tus
bancos. Kotlin + Jetpack Compose + Room. No usa servidor: todo se queda en tu teléfono (solo usa
internet para dibujar el mapa y escribir direcciones).
No está en la Play Store; se instala con ADB.

## Qué hace

- Lee las notificaciones de Google Wallet, BBVA, Nu, RappiCard, Banamex y Mercado Pago y registra cada
  compra con su comercio, monto, tarjeta y categoría.
- Evita duplicados: si Wallet y el banco avisan del mismo pago (mismo monto y banco, y casi a la vez o con
  un comercio parecido hasta 48 h después) se guarda uno solo. Lo que marques como "Es duplicado de" no
  se vuelve a registrar.
- Lo que no sabe leer lo guarda en Más → "Notificaciones por revisar" para que tú lo etiquetes (gasto, ingreso,
  transferencia o ignorar). La publicidad clara y las confirmaciones de pago entran ya ignoradas, y los
  códigos de seguridad nunca se guardan.
- Si Android desconecta el lector de notificaciones, la app lo nota, lo reconecta y te avisa.
- Pantalla de tarjetas con fecha de corte y fecha límite de pago, en el orden que quieras (Ordenar → arrastrar). El aviso de pago usa el monto del banco que
  escribiste menos lo abonado; si no lo pusiste, muestra lo registrado y te pide revisar tu banco.
- **Topes de gasto** al mes (apps y juegos, pedidos a domicilio): avisa al 80 % y con cada compra después de
  pasarte. Se cambian en Más; en 0 no avisan.
- Compras a meses: pasas una compra a N meses y la app suma cada mensualidad en su mes, no la compra entera.
- Huella, rostro o PIN para entrar (se vuelve a pedir tras 60 s fuera de la app).
- "Ocultar cantidades" (el ojo de arriba) para enseñar la app sin mostrar cifras; también aplica al widget de
  gastos. Volver a mostrarlas pide huella o PIN. Split siempre se ve.
- Modo oscuro (se activa en Más; los widgets siguen blancos).
- **Línea de crédito usada** (opcional): escribes el límite al editar la tarjeta y te dice qué porcentaje llevas y cuánto
  te queda, contando completas las compras a meses. Ámbar desde el 80 %, roja al llenarse.
- Mapa de gastos: cada compra en persona guarda dónde estabas al pagar (una sola lectura de ubicación,
  no te sigue). Las compras en línea y suscripciones no se ubican. También puedes poner el lugar a mano.
  Abre en todo el mes; con el calendario eliges un día y salen solo sus compras, numeradas y con hora.
- Widget con lo gastado esta semana y hoy, y captura rápida de gastos a mano.
- Respaldo semanal a tu Google Drive: cada sábado, solo en el WiFi de casa, sube una copia de la base a la
  carpeta "Respaldos Mis Finanzas", con tus ajustes incluidos. Conserva los últimos 8 y uno por mes (hasta 12). Si
  pasan 14 días sin respaldo, avisa. Con ese permiso la app solo ve los archivos que ella crea.
- Restaurar un respaldo desde la app (Más → Respaldo en Drive): te enseña qué trae antes de aplicarlo y guarda
  primero una copia de lo que tienes.
- Aviso cuando sale tu estado de cuenta: con la notificación del banco (Nu, Mercado Pago) o, si el banco no
  avisa, unos días después del corte.
- Los avisos que la app no supo leer quedan "por revisar": al tocarlos se abre el formulario ya lleno, y te dice
  si ese pago ya estaba registrado.
- Lo que pagas en otra moneda no se suma hasta saber cuánto fue en pesos.
- Las notificaciones que marcas "Ignorar" se borran solas a los 30 días.
- **Presupuesto** entre dos fechas (o cada mes) con límites por grupo: cuánto te queda por día y aviso al 80 % y al
  pasarte.
- **¿Me alcanza?**: escribes cuánto tienes en la cuenta y la app le suma tus quincenas y le resta tarjetas,
  presupuesto y metas, para decirte tu punto más bajo y si completas. También prueba una compra antes de hacerla.
- **Metas**: juntar para algo o terminar de pagar una deuda, apartando algo cada quincena.
- **Estados y recibos**: lista de lo que falta subir a Drive cada mes. Si activas "Revisar mi Drive" (permiso de
  solo lectura, aparte), marca sola los estados que encuentra y compara tus recibos de nómina (XML del SAT, México) con el depósito.
- **Bitácora**: lo que la app hace sola y lo que le falla, sin montos ni comercios.
- **Conoce la app**: ejemplos que se tocan, con datos inventados.
- **Personas**: lo que te deben y lo que debes, por persona, y en su perfil todo lo que tienes con ella
  (también los splits). Al dar de alta a alguien eliges de la gente que ya tienes (sugiere nombres parecidos
  para no repetirla).
  - *Te deben*: cobros cada mes, a meses o de una vez (su parte de una suscripción, una compra que hiciste por
    alguien, un préstamo), con aviso cuando se atrasan. Si llega un depósito que parece su pago, sale en "Por
    confirmar": lo confirmas o tocas "No es esto".
  - *Recordatorio por SMS* (opcional, por persona): el día que toca y cada semana hasta que pague, máximo 4 por pago, con
    el desglose de lo que debe y tu CLABE si quieres. Si llega un depósito que parece suyo, no manda nada hasta que
    lo confirmes. Los SMS salen de tu línea y los cobra tu plan.
  - *Le debes*: una libreta sin fecha fija (préstamos, clases que pagas después); también sugiere qué
    transferencia tuya fue un abono, o si es uno que ya habías anotado.
- **Splits** (estilo Splitwise): viajes y cuentas compartidas. Quién pagó qué, repartos iguales o por
  cantidades, quién le paga a quién con pocas transferencias, gráfica "Cada quien", fotos del
  ticket (blanco y negro, ~100 KB) y resumen para mandar por WhatsApp. Un gasto de tu tarjeta compartido en
  un split solo suma **tu parte** en lo gastado. Cuando alguien te paga, eliges su depósito y deja de contar
  como ingreso. Cada split se guarda en Drive en su carpeta
  "Split - nombre" con sus tickets y un resumen en Markdown (al terminarlo y en el respaldo semanal).
- Widget de Split: eliges el split al ponerlo; muestra cuánto debes o te deben y tiene "+ Gasto" para
  capturar sin abrir la app.
- Scripts en Python para cargar los movimientos de tus estados de cuenta en PDF (lo que se pagó sin
  notificación).

## Carpetas

```
app/src/main/java/com/misfinanzas/
  WalletListener.kt   Servicio que recibe cada notificación
  Parsers.kt          Un lector por app + qué ignorar + nombres de tarjeta + tipos + "gemelas" (duplicados)
  Categorias.kt       Reglas comercio → categoría (EL ORDEN IMPORTA)
  Registro.kt         Única vía de escritura: llaves anti-duplicado, fusión, importar archivo
  Ciclos.kt           Fechas de corte / límite de pago
  EstadosTarjeta.kt   Monto del banco y lo abonado por corte
  Lineas.kt           Límite de crédito por tarjeta y cuánto está usado
  Recordatorios.kt    Aviso de fecha límite de pago
  AvisoEstado.kt      Aviso de "ya salió tu estado de cuenta"
  Borrador.kt         Llena el formulario de un aviso por revisar
  Topes.kt            Topes de gasto mensuales
  Presupuesto.kt      Presupuesto entre dos fechas, por grupos
  Alcanza.kt          "¿Me alcanza?": saldo y lo que viene
  Metas.kt            Ahorro o deuda por quincena
  Documentos.kt       Lista de estados y recibos por subir
  Recibos.kt          Lee los recibos de nómina y busca los estados en Drive
  Bitacora.kt         Bitácora y su copia en Drive
  Escucha.kt          Vigila y reconecta el lector de notificaciones
  Montos.kt           Comas y centavos al escribir dinero
  Meses.kt            Compras a meses: reparto de mensualidades
  Ubicacion.kt        Ubicación de cada compra en persona + dirección escrita
  Ajustes.kt          Preferencias (huella, ocultar cantidades, modo oscuro, topes, orden de tarjetas)
  Respaldo.kt         Respaldo semanal a Google Drive (+ carpetas de los splits)
  AjustesEnRespaldo.kt Los ajustes que viajan dentro del respaldo
  Cobros.kt           Lo que te deben (cobros y depósitos por confirmar)
  SmsCobros.kt        Recordatorios de cobro por SMS
  Deudas.kt           Lo que debes (libretas)
  Personas.kt         Perfiles por persona
  Grupos.kt           Split: saldos, repartos, quién le paga a quién
  Tickets.kt          Fotos de tickets de los splits
  ResumenSplit.kt     Resumen de un split (WhatsApp y Markdown)
  data/Db.kt          Base de datos (Room)
  ui/                 Pantallas (Tema.kt: colores y letras; Componentes.kt: botones, tarjetas y formularios comunes)
  widget/             Widgets (gastos de la semana y Split) + ventana de captura del split
app/src/test/         Pruebas (lectores, fechas, registro y restauración con Room en memoria)
herramientas/         Scripts Python para estados de cuenta
estados/              Tus PDFs y movimientos.csv   (NO se sube a git)
respaldos/            Copias de tu base de datos   (NO se sube a git)
```

## Compilar e instalar

Necesitas JDK 17 y el Android SDK (o Android Studio, que trae ambos).

```bash
echo "sdk.dir=/ruta/a/android-sdk" > local.properties     # solo si no usas Android Studio
export JAVA_HOME=/ruta/a/jdk17
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Para ADB inalámbrico: en el teléfono, Opciones de desarrollador → Depuración inalámbrica →
"Vincular con código" y luego `adb pair IP:PUERTO` y `adb connect IP:PUERTO`.

**Después de instalar**, abre la app y dale permiso de **acceso a notificaciones** (Ajustes →
Notificaciones → Acceso a notificaciones → Mis Finanzas). Sin eso no registra nada. Para el mapa, dale
ubicación **"Permitir todo el tiempo"**: el pago llega con la app cerrada.

### Mapa (opcional): tu propia llave de Google Maps

Sin llave la app funciona igual, solo no aparecen la pantalla "Mapa" ni "Elegir en el mapa".

1. En [console.cloud.google.com](https://console.cloud.google.com) crea un proyecto y habilita
   **Maps SDK for Android** (el mapa en apps Android no tiene costo).
2. **APIs y servicios → Credenciales → Crear credenciales → Clave de API.**
3. Restríngela: *Apps para Android* con el paquete `com.misfinanzas` y el SHA-1 de tu llave de firma
   (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`), y *Restringir clave* solo a
   Maps SDK for Android.
4. Ponla en `local.properties` (no se sube a git):
   ```
   MAPS_API_KEY=tu_llave
   ```
5. Vuelve a compilar.

### Respaldo en Drive (opcional)

En el mismo proyecto de Google Cloud:

1. Habilita **Google Drive API**.
2. **Google Auth Platform → Comenzar**: tipo *Externo*, tu correo de contacto. En *Público* agrega tu cuenta
   como usuario de prueba (o publica la app para que el permiso no caduque a los 7 días).
3. **Clientes → Crear cliente → Android** con el paquete `com.misfinanzas` y el SHA-1 de tu llave de firma.
4. En la app: Más → **Respaldo en Drive** → *Usar el WiFi actual* (estando en casa) → *Conectar Drive*.

Para "Revisar mi Drive": crea en tu Drive una carpeta `Nomina` (los XML) y una por banco (`Rappi`, `Nu`, `Bbva`,
`Banamex`, `Mercadopago`, `Bbva Debito`); pueden ir dentro de una carpeta por año. El día de corte de tu cuenta de
débito se cambia en `CORTE_DEBITO` de `Documentos.kt`.

No hace falta copiar ningún ID a la app: Google la reconoce por el paquete y la huella.

## Adaptarla a ti

- **Tus tarjetas**: dalas de alta en la pantalla Tarjetas con su día de corte y día límite de pago.
- **Apodo de tarjeta en Wallet**: si en Google Wallet le pusiste un nombre a una tarjeta, agrégalo en
  `Tarjetas.canonica` de `Parsers.kt` para que se agrupe con el banco correcto.
- **Categorías**: agrega en `Categorias.kt` los comercios que uses seguido. El orden importa (por ejemplo,
  "OXXO GAS" debe ir a Gasolina antes de que "OXXO" lo mande a Tienditas).
- **Otro banco**: escribe un `object` nuevo que implemente `FuenteNotificacion` en `Parsers.kt`, agrégalo a
  `Fuentes.todas`, su paquete a `<queries>` en `AndroidManifest.xml`, y una prueba en `ParsersTest.kt`.
  Las que juntes en "Notificaciones por revisar" sirven de ejemplo para escribirlo.

## Tipos de movimiento

`gasto`, `ingreso`, `transferencia`. Solo `gasto` suma en "Gastado este mes". Los pagos de tarjeta y
movimientos entre tus cuentas son transferencias.

## Estados de cuenta (opcional, mensual)

Sirve para cargar lo que no llegó por notificación. Requiere Python 3 con `pdfplumber`
(`pip install pdfplumber`).

```bash
# 1. Pon cada PDF en estados/<banco>/ o estados/<año>/<banco>/  (carpetas: rappi, nu, bbva, banamex, mercadopago)
#    Fíate del periodo impreso dentro del PDF, no del nombre del archivo.
# 2. PDF → texto (solo los que no tienen .txt o cuyo PDF es más nuevo)
python -I herramientas/pdf_a_texto.py estados
# 3. Extraer y cuadrar contra los totales del banco → estados/movimientos.csv
python -I herramientas/extraer_estados.py estados/
# 4. Copiar la base del teléfono (también los archivos -wal y -shm) y simular la carga
adb exec-out run-as com.misfinanzas cat databases/finanzas.db > respaldos/finanzas.db
adb exec-out run-as com.misfinanzas cat databases/finanzas.db-wal > respaldos/finanzas.db-wal
python -I herramientas/importar_estados.py estados/movimientos.csv respaldos/finanzas.db
#    Revisa la lista de montos por corregir y de devoluciones que encontró con su compra.
# 5. Si todo se ve bien: generar el archivo y dejar que la app lo cargue al abrirse
python -I herramientas/importar_estados.py estados/movimientos.csv respaldos/finanzas.db --exportar importar.json
adb exec-in run-as com.misfinanzas sh -c 'cat > files/importar.tmp' < importar.json
adb shell run-as com.misfinanzas mv files/importar.tmp files/importar.json
adb shell am start -n com.misfinanzas/.MainActivity     # logcat: "Registro: Importados N movimientos"
```

Los estados de una cuenta de débito BBVA se leen y cuadran aparte (no se cargan a la app): ponlos en
`estados/bbva-debito/` y corre `python -I herramientas/leer_debito.py estados/`.

Para revisar un estado antes de cargarlo (cuadre, intereses y comisiones, duplicados, cargos que la app no
tenía, mensualidades, comercios nuevos):

```bash
python -I herramientas/revisar_estado.py estados/<banco>/<archivo>.txt respaldos/finanzas.db
```

En el paso 3 cada línea debe decir `[OK]`. Un `[DIF]` solo es aceptable si lo explican mensualidades,
intereses o ajustes; si no, tu banco tiene un formato que el lector no entiende.

**Qué se carga** (con `fuente = 'estado'`, a las 12:00):

| En el estado | En la app |
|---|---|
| compra | gasto, categoría según `Categorias.kt` |
| reembolso, cashback | ingreso |
| interés, IVA, comisión | gasto, categoría "Intereses y comisiones" |
| pago de tarjeta, mensualidad ("02 DE 03"), traspaso a meses, disposición a Cuenta Nu | no se carga |

Se puede repetir sin duplicar: cada movimiento lleva una llave única, y lo que la app ya capturó por
notificación (misma tarjeta y monto, ±2 días) se salta.

## Cuidado con tus datos

- **Nunca reemplaces el archivo de la base en el teléfono**: para cargas masivas usa `files/importar.json`.
- Antes de instalar una versión que cambie la base (migración), haz una copia a `respaldos/`.
- `estados/`, `respaldos/`, `*.db`, `*.csv`, `*.json` y `*.pdf` están en `.gitignore`: no los subas.
- Tu llave de Google Maps va en `local.properties`, que también está en `.gitignore`. Nunca la pongas en el código.

## Letras

La app usa [Instrument Sans](https://github.com/Instrument/instrument-sans) y
[Wix Madefor Display](https://github.com/wix/wixmadefor), ambas con licencia SIL Open Font License 1.1.
