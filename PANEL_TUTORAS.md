# Panel de seguimiento de Imperium

Abre **/login**. La administradora ingresa con el usuario **admin** y la contraseña definida en la variable de entorno `IMPERIUM_ADMIN_PASSWORD`. Configura esta variable antes de iniciar la aplicación. Sin ella, el acceso administrativo queda deshabilitado. La misma clave confirma el borrado del histórico. Reserva el usuario admin para administración.

Desde **Panel de gestión → Tutoras** crea cada cuenta, cambia su clave o suspende su acceso. Cada tutora ingresa en la misma pantalla con el nombre exacto de su cuenta. En **Mi cuenta** puede cambiar su contraseña. El cambio cierra la sesión y exige volver a entrar. Para cambiar de usuario en un dispositivo compartido, pulsa **Salir**.

## Publicación semanal

1. En **Cargar nómina**, selecciona el equipo y la aplicación. Usa el lunes inmediatamente posterior al domingo del reporte. Por ejemplo, el 14 de diciembre de 2026 para el período del 7 al 13.
2. Compara un reporte general con el Excel de esa tutora. Se utiliza solo la hoja de la aplicación elegida. Repite la operación con el mismo reporte y cada equipo. La opción de comparación habitual conserva el flujo anterior sin publicar en el panel.
3. Comprueba **Control de nómina**. El reporte financiero se cuenta una sola vez. Los IDs que faltan quedan pendientes. Si dos equipos incluyen una misma cuenta, selecciona la tutora correcta. Repetir el mismo corte y equipo sustituye su lista. Un reporte financiero diferente para ese cierre se rechaza para evitar mezclar versiones.
4. En **Semana**, abre una ficha para registrar observaciones, contactar por WhatsApp o, como administradora, confirmar identidades entre plataformas. Confirma el vínculo en la ficha solo después de comprobar ambas cuentas. La coincidencia de teléfonos es una sugerencia.
5. En **Constancia**, elige el mes del sorteo. Se usa el mes del domingo de fin de semana. Si hay cinco domingos, selecciona las primeras o las últimas cuatro semanas. Verifica que estén publicados todos los equipos y aplicaciones antes de descargar el Excel o CSV para el sorteo. La opción Todas permite alternar aplicaciones para una misma persona vinculada.
6. En **Observaciones**, busca por nombre, ID o texto. Pulsa en el nombre para consultar la ficha, sus resultados y las notas del equipo.

## Interpretación

- El panel empieza con las nóminas publicadas aquí. El histórico anterior por sí solo no contiene los reportes generales ni todos los equipos. Los períodos viejos se pueden volver a procesar. El primer cobro observado depende del historial visible.
- Las altas se cuentan de lunes a domingo, antes del lunes de cierre. Las filas sin fecha no acreditan un ingreso nuevo. La fecha de carga de un archivo no reemplaza la fecha de ingreso.
- SALSA usa pago de agencia positivo para identificar cobros y compara monedas totales. La comisión de la tutora usa el descuento histórico, por defecto 60 %. El reporte de ejemplo no informa dólares cobrados por la streamer. Administración puede introducir un pago confirmado en la ficha de ese cierre. Un campo vacío retira el importe individual sin modificar el bono o el estado de cobro.
- Livejoy usa ingresos positivos en USD. Olive aplica el porcentaje del histórico sobre el 10 % de los ingresos, por defecto el 60 % de esa base. Valida estas reglas con los reportes de cada plataforma antes de usarlas para pagos.
- Superlive usa cortes manuales por ID. La diferencia de acumulados se divide por los diamantes por dólar. Un descenso requiere revisión. La estimación no acredita un cobro. Registra el pago confirmado por separado, cero si no cobró y vacío si no se sabe.
- Las observaciones se conservan por equipo, aplicativo e ID. Los cambios de equipo se reflejan en cada corte y no trasladan las observaciones. Las asignaciones del panel no corrigen liquidaciones históricas ya descargadas.
- La descarga semanal del panel reúne el resumen, la selección filtrada, los cobros, las altas, el seguimiento, la continuidad y la evolución. Para obtener un archivo de una sola tutora selecciona su equipo antes de descargar. La vista anterior de Excel por presencia se conserva por compatibilidad fuera del menú.

## Lectura de la semana

- Cambio resta el resultado anterior del actual. El porcentaje se calcula sobre el anterior solo cuando es distinto de cero. Si falta el dato de alguna semana, se explica el motivo.
- En Salsa la producción total suma las monedas registradas, incluidas las cuentas sin cobro. La tabla de resultados por aplicación conserva la suma de las cuentas con cobro. La comisión sigue dependiendo del bono de agencia.
- Los filtros se pueden solapar. Una streamer que dejó de cobrar y sigue generando monedas figura también en Activas sin cobro. Mejoró y Disminuyó filtran por el signo del cambio, incluso sin cobro.
- Los botones de información se abren con el puntero, el teclado o un toque. Escape cierra la ayuda.

## Revisión de cierre

1. Abre **Control de nómina** y confirma el lunes y la aplicación. Las cargas recibidas representan combinaciones de equipo y aplicación. Comprueba que estén las tutoras que realmente trabajan esa aplicación. No todas tienen por qué trabajar en todas.
2. En **Cuentas sin tutora**, verifica el ID de la plataforma y el listado del equipo. Una cuenta que no coincide se mantiene pendiente. Si falta un archivo, publícalo con el mismo corte. **Conflictos abiertos** muestra una situación diferente, en la que más de una tutora incluyó el mismo ID. Confirma el equipo correcto antes de asignar.
3. En **Fechas por revisar**, solicita a la tutora la fecha de ingreso real. Una fecha vacía o igual o posterior al lunes de cierre no acredita un alta de la semana cerrada. Si realmente ingresó después, no retrocedas la fecha para quitar el aviso.
4. En **Importes por confirmar**, abre la ficha y comprueba el aplicativo. Registra solo importes de Salsa confirmados por administración. El resultado de Olive usa el cálculo histórico. LiveJoy muestra lo reportado y Superlive separa la estimación del pago manual. No interpretes un importe que falta como una deuda.
5. En **Teléfonos compartidos** revisa coincidencias entre todas las aplicaciones incluso si la vista está filtrada. No vincules por teléfono sin contrastar nombres e IDs. Dos cuentas vinculadas cuentan como una persona en el consolidado. No se suman comisiones dos veces por republicar el mismo reporte.
6. Revisa los motivos de provisionalidad del CSV y Excel antes de compartirlos. Un informe de constancia provisional no certifica las cuatro semanas. Los USD pendientes de Salsa no invalidan por sí mismos un cobro observado por bono positivo.

### Correcciones

Para corregir un listado usa el mismo período, aplicación, equipo e informe financiero. El sistema conserva porcentajes por cuenta y aplica la tasa común del período a las cuentas nuevas si es uniforme. Si cambió el reporte financiero, detente y revisa la diferencia con administración. No crees otra semana para eludir la validación. Las notas permanecen en el equipo donde se registraron.

### Mensaje para las tutoras

Por favor, revisen la columna **Fecha** de cada streamer en todas las hojas de su Excel. Usen la fecha real de ingreso, con día, mes y año. Si desconocen la fecha o hay una diferencia, avisen a administración. Una fecha inventada o la del día de carga puede alterar el informe de nuevos ingresos. En **Semana → Revisar fechas de ingreso** pueden consultar los casos de su equipo.
