# Informe descargable por tutora

En el histórico, abrir **Informe por tutora**, elegir la destinataria y pulsar **Ver sus nóminas**.
Seleccionar las nóminas de las aplicaciones de la semana actual, la anterior y las semanas del mes.
El lunes más reciente seleccionado determina la semana actual. La fecha de carga se propone si fue lunes.
Se puede corregir el lunes para cargas tardías o archivos que se volvieron a cargar.
Estas fechas no modifican el histórico y se incluyen en la hoja de períodos del informe.

El Excel incluye resumen por aplicación, evolución mensual frente al lunes anterior y al primero del mes,
listados de quienes continúan, quienes aparecen solo en la actual y quienes ya no aparecen, además de la nómina actual.
La hoja de seguimiento contiene el WhatsApp cuando el dato está guardado.

## Criterios de conteo

- Se cuenta la presencia de un ID en la nómina, incluido un registro con importe cero. No se confirma el pago efectivo.
- Los duplicados del mismo ID dentro de una aplicación y semana cuentan una sola vez.
- El acumulado mensual cuenta cada ID una vez por aplicación entre las semanas seleccionadas.
- El total suma aplicaciones. Puede repetir a una persona que use distintas aplicaciones, porque no existe una identidad unificada entre ellas.
- Solo se comparan las aplicaciones con nómina seleccionada en ambos lunes. La ausencia de una nómina completa no se interpreta como abandono de todas las chicas.
- Se informa cuando la cobertura mensual está incompleta. Es necesario seleccionar todas las nóminas correspondientes a la tutora.
- Una ausencia corresponde a esa tutora y aplicación. También puede deberse a un cambio de tutora.
- No se clasifica a nadie como nueva o reactivada basándose únicamente en dos semanas.

Cuando falta el nombre de la tutora en el histórico, se pueden seleccionar manualmente sus períodos bajo **Sin tutora registrada** e indicar la destinataria.
Si un período mezcla varias tutoras sin identificar, se debe corregir el origen antes de usar ese período para un informe individual.

No se guardan notas, contactos ni estados de seguimiento. No se cambian los cálculos de dinero existentes.

## Prueba local

La aplicación usa el puerto configurado 8081. Con ella en ejecución, abrir
http://localhost:8081/historico/informe-tutora y entrar con el acceso habitual al histórico.

Las pruebas automatizadas cubren una chica ausente sin registro actual, presencia con cero,
duplicados, aplicaciones incompletas, fechas, renderizado del formulario, acceso protegido y descarga del Excel.
