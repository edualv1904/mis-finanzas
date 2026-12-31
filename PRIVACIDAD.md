# Política de privacidad de Mis Finanzas

Última actualización: 31 de diciembre de 2026

Mis Finanzas es una app Android de uso personal para llevar el registro de tus gastos. No tiene servidor
propio, no tiene anuncios y no vende ni comparte datos con nadie.

## Qué datos usa

- **Notificaciones de tus bancos y de Google Wallet**: la app las lee en el teléfono para registrar cada
  compra (comercio, monto, tarjeta, fecha). Se guarda en una base de datos dentro del teléfono.
- **Ubicación** (opcional): al pagar en persona guarda dónde estabas, para mostrar tus gastos en un mapa.
  Se guarda en el teléfono. Para dibujar el mapa y escribir la dirección se usan los servicios de
  Google Maps del propio teléfono.
- **Recordatorios por SMS** (opcional, apagado de inicio y por persona): para cobrarle a quien te debe, guardas su
  teléfono y, si quieres, tu CLABE. Se quedan en el teléfono y en tu respaldo de Drive. Ver abajo.
- **Nombre de tu red WiFi** (opcional): solo para saber si estás en casa antes de hacer el respaldo.

## Recordatorios por SMS (opcional)

Si lo activas para una persona, tu teléfono le manda un SMS desde tu propia línea el día que le toca pagar y cada semana,
hasta 4 por pago. El mensaje lleva cómo le dices, lo que te debe y, si lo dejas activado, tu CLABE: quien lo recibe y las
compañías de teléfono pueden verlo. Usa el permiso `SEND_SMS`, que solo permite mandar: la app no lee tus mensajes.
Para tomar un teléfono de tus contactos se abre la lista de Android y la app recibe solo el que elijas. Se apaga en el
perfil de cada persona, y el permiso se quita en los Ajustes del teléfono.

## Respaldo en Google Drive (opcional)

Si lo activas, una vez por semana la app sube una copia de su base de datos y de tus ajustes a **tu propio Google Drive**,
en la carpeta "Respaldos Mis Finanzas". Usa el permiso `drive.file`: la app solo puede ver y modificar los
archivos que ella misma crea, no el resto de tu Drive. Los respaldos son privados de tu cuenta; nadie más
tiene acceso. Puedes quitar el permiso cuando quieras en https://myaccount.google.com/permissions y borrar
la carpeta de tu Drive.

## Bitácora

La app lleva una bitácora de lo que hace sola y de lo que le falla (por ejemplo "Registré un aviso de nu"). No
incluye montos, comercios, nombres ni el texto de tus notificaciones. Si conectaste Drive, cada 300 anotaciones
sube una copia a la carpeta "Bitácora Mis Finanzas" de tu Drive y a los 2 meses la manda a la papelera.

## Leer tus estados y recibos de Drive (opcional y aparte)

En Más → Estados y recibos puedes activar "Revisar mi Drive". Pide otro permiso, `drive.readonly`, que técnicamente
permite leer todo tu Drive; la app solo busca en las carpetas de tus bancos y en la de nómina. De los estados de
cuenta solo revisa si existen, sin bajarlos. De los recibos de nómina (XML) guarda en el teléfono fechas, montos y el folio
fiscal, nunca RFC, CURP ni número de seguro social. Es de solo lectura: no puede cambiar ni borrar nada con él.
Al apagarlo deja de leer; el permiso se quita en https://myaccount.google.com/permissions.

## Copia de seguridad de Android

Si tu teléfono tiene activada la copia de seguridad de Google, Android puede incluir los datos de esta app en
la copia de **tu propia cuenta**, como hace con otras apps. Se controla en los Ajustes del teléfono (Google →
Copia de seguridad); la app no recibe ni ve esa copia.

## Lo que la app no hace

- No envía tus datos a ningún servidor del autor ni de terceros.
- No usa analítica, publicidad ni rastreo.
- No comparte información con nadie, salvo los SMS de cobro que tú actives.

## Borrar tus datos

Desinstalar la app borra todo lo que guarda en el teléfono. Los respaldos en tu Drive se borran
eliminando las carpetas "Respaldos Mis Finanzas" y "Bitácora Mis Finanzas".

## Contacto

Dudas sobre esta política: abre un *issue* en https://github.com/edualv1904/mis-finanzas/issues
