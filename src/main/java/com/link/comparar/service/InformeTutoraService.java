package com.link.comparar.service;

import com.link.comparar.model.HistoricoIngreso;
import org.springframework.stereotype.Service;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class InformeTutoraService {
    public static final String SIN_TUTORA = "Sin tutora registrada";
    public record Periodo(String clave, String nombre, String app, String fecha) {}
    public record Semana(LocalDate fecha, Map<String, HistoricoIngreso> chicas, Set<String> apps) {}
    public record Informe(String tutora, LocalDate actual, List<Semana> semanas,
                          List<HistoricoIngreso> ausentes, List<HistoricoIngreso> continuan,
                          List<HistoricoIngreso> soloActual, List<String> avisos) {}

    public String tutora(HistoricoIngreso r) {
        String t = r.getNombreTutora();
        return t == null || t.isBlank() || t.trim().equals("-") ? SIN_TUTORA : t.trim();
    }
    private String app(HistoricoIngreso r) {
        return r.getSheet() == null || r.getSheet().isBlank() ? "SALSA" : r.getSheet().trim().toUpperCase(Locale.ROOT);
    }
    public String clave(HistoricoIngreso r) {
        return app(r) + "\n" + Objects.toString(r.getPeriodoComparacion(), "");
    }
    private String persona(HistoricoIngreso r) {
        if (r.getIdentificacion() == null || r.getIdentificacion().isBlank())
            throw new IllegalArgumentException("Hay un registro sin identificación. Corrígelo antes de generar el informe.");
        return app(r) + "\n" + r.getIdentificacion().trim();
    }
    public List<Periodo> periodos(List<HistoricoIngreso> registros) {
        Map<String, List<HistoricoIngreso>> grupos = registros.stream()
                .filter(r -> r.getPeriodoComparacion() != null)
                .collect(Collectors.groupingBy(this::clave));
        return grupos.entrySet().stream().map(e -> {
            HistoricoIngreso r = e.getValue().get(0);
            LocalDate fecha = e.getValue().stream().map(HistoricoIngreso::getFechaRegistro)
                    .filter(Objects::nonNull).max(Comparator.naturalOrder()).map(x -> x.toLocalDate()).orElse(null);
            return new Periodo(e.getKey(), r.getPeriodoComparacion(), app(r),
                    fecha != null && fecha.getDayOfWeek() == DayOfWeek.MONDAY ? fecha.toString() : "");
        }).sorted(Comparator.comparing(Periodo::nombre, String.CASE_INSENSITIVE_ORDER).reversed()
                .thenComparing(Periodo::app)).toList();
    }
    public Informe preparar(List<HistoricoIngreso> registros, String tutora, Map<String, LocalDate> fechas) {
        if (fechas.isEmpty()) throw new IllegalArgumentException("Selecciona al menos una nómina e indica su lunes de cierre.");
        LocalDate actual = Collections.max(fechas.values());
        LocalDate primero = actual.withDayOfMonth(1);
        for (LocalDate fecha : fechas.values()) {
            if (fecha.getDayOfWeek() != DayOfWeek.MONDAY)
                throw new IllegalArgumentException("Las fechas de cierre deben ser lunes.");
            if (fecha.isBefore(primero) && !fecha.equals(actual.minusWeeks(1)))
                throw new IllegalArgumentException("Incluye las semanas del mes actual y, si corresponde, el lunes anterior para comparar.");
        }
        Set<String> disponibles = registros.stream().map(this::clave).collect(Collectors.toSet());
        if (!disponibles.containsAll(fechas.keySet()))
            throw new IllegalArgumentException("Algún período seleccionado ya no está disponible. Recarga la página.");
        Map<LocalDate, Map<String, HistoricoIngreso>> semanas = new TreeMap<>();
        Map<LocalDate, Set<String>> apps = new TreeMap<>();
        for (HistoricoIngreso r : registros) {
            LocalDate fecha = fechas.get(clave(r));
            if (fecha == null) continue;
            apps.computeIfAbsent(fecha, k -> new TreeSet<>()).add(app(r));
            Map<String, HistoricoIngreso> chicas = semanas.computeIfAbsent(fecha, k -> new TreeMap<>());
            if (tutora(r).equalsIgnoreCase(tutora)) chicas.putIfAbsent(persona(r), r);
        }
        if (semanas.values().stream().allMatch(Map::isEmpty))
            throw new IllegalArgumentException("No hay registros de esta tutora en las nóminas seleccionadas.");
        Map<String, HistoricoIngreso> antes = semanas.getOrDefault(actual.minusWeeks(1), Map.of());
        Map<String, HistoricoIngreso> ahora = semanas.getOrDefault(actual, Map.of());
        Set<String> appsAntes = apps.getOrDefault(actual.minusWeeks(1), Set.of());
        Set<String> appsAhora = apps.getOrDefault(actual, Set.of());
        List<HistoricoIngreso> ausentes = new ArrayList<>(), continuan = new ArrayList<>(), soloActual = new ArrayList<>();
        antes.forEach((id, r) -> { if (!ahora.containsKey(id) && appsAhora.contains(app(r))) ausentes.add(r); });
        ahora.forEach((id, r) -> {
            if (antes.containsKey(id)) continuan.add(r);
            else if (appsAntes.contains(app(r))) soloActual.add(r);
        });
        List<String> avisos = new ArrayList<>();
        avisos.add("Se cuenta la presencia en la nómina, incluso con valores cero. No se confirma el pago efectivo.");
        avisos.add("Cada ID se cuenta una vez por aplicación y semana. El total suma aplicaciones y puede repetir personas entre ellas.");
        avisos.add("La ausencia corresponde a esta tutora y aplicación. Puede deberse a un cambio de tutora, no necesariamente a inactividad.");
        avisos.add("Los resultados dependen de que se hayan seleccionado todas las nóminas de la tutora para cada semana.");
        if (!appsAntes.equals(appsAhora) || appsAntes.isEmpty())
            avisos.add("Comparación parcial o no disponible. Solo se comparan aplicaciones con nóminas seleccionadas en ambos lunes.");
        Set<String> todasApps = apps.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        LocalDate lunes = primero;
        while (lunes.getDayOfWeek() != DayOfWeek.MONDAY) lunes = lunes.plusDays(1);
        for (; !lunes.isAfter(actual); lunes = lunes.plusWeeks(1)) {
            if (!apps.getOrDefault(lunes, Set.of()).containsAll(todasApps))
                avisos.add("Cobertura mensual incompleta el " + lunes + ". Los acumulados incluyen únicamente las nóminas seleccionadas.");
        }
        return new Informe(tutora, actual, semanas.entrySet().stream()
                .map(e -> new Semana(e.getKey(), e.getValue(), apps.get(e.getKey()))).toList(),
                ausentes, continuan, soloActual, avisos);
    }

    public byte[] excel(Informe informe, Map<String, LocalDate> fechas) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet resumen = wb.createSheet("Resumen");
            fila(resumen, "INFORME DE NÓMINA", informe.tutora());
            fila(resumen, "Lunes de cierre", informe.actual().toString());
            for (String aviso : informe.avisos()) fila(resumen, "Criterio", aviso);
            fila(resumen, "Aplicación", "Semana anterior", "Semana actual", "Variación", "IDs del mes sin repetir dentro de la app");
            Semana actual = informe.semanas().stream().filter(s -> s.fecha().equals(informe.actual())).findFirst().orElseThrow();
            Semana anterior = informe.semanas().stream().filter(s -> s.fecha().equals(informe.actual().minusWeeks(1))).findFirst().orElse(null);
            Set<String> aplicaciones = informe.semanas().stream().flatMap(s -> s.apps().stream()).collect(Collectors.toCollection(TreeSet::new));
            Set<String> mes = informe.semanas().stream().filter(s -> YearMonth.from(s.fecha()).equals(YearMonth.from(informe.actual())))
                    .flatMap(s -> s.chicas().keySet().stream()).collect(Collectors.toSet());
            for (String app : aplicaciones) {
                Object a = anterior != null && anterior.apps().contains(app) ? contar(anterior, app) : "Sin nómina";
                Object b = actual.apps().contains(app) ? contar(actual, app) : "Sin nómina";
                fila(resumen, app, a, b, a instanceof Number && b instanceof Number ? ((Number)b).longValue()-((Number)a).longValue() : "No comparable",
                        mes.stream().filter(id -> id.startsWith(app + "\n")).count());
            }
            fila(resumen, "Total de participaciones por aplicación", anterior == null ? "Sin nómina" : anterior.chicas().size(), actual.chicas().size(),
                    anterior != null && anterior.apps().equals(actual.apps()) ? actual.chicas().size()-anterior.chicas().size() : "No comparable", mes.size());
            fila(resumen, "Presentes en ambas semanas (aplicaciones comparables)", informe.continuan().size());
            fila(resumen, "Presentes solo en la actual (aplicaciones comparables)", informe.soloActual().size());
            fila(resumen, "No aparecen en la actual (aplicaciones comparables)", informe.ausentes().size());

            Sheet evolucion = wb.createSheet("Evolución mensual");
            fila(evolucion, "Lunes", "Aplicación", "Chicas en nómina", "Variación frente al lunes anterior", "Variación frente al primer lunes del mes");
            LocalDate primerLunes = informe.actual().withDayOfMonth(1);
            while (primerLunes.getDayOfWeek() != DayOfWeek.MONDAY) primerLunes = primerLunes.plusDays(1);
            Map<LocalDate, Semana> porFecha = informe.semanas().stream().collect(Collectors.toMap(Semana::fecha, s -> s));
            for (LocalDate d = primerLunes; !d.isAfter(informe.actual()); d = d.plusWeeks(1)) {
                for (String app : aplicaciones) {
                    Semana s = porFecha.get(d), prev = porFecha.get(d.minusWeeks(1)), base = porFecha.get(primerLunes);
                    fila(evolucion, d.toString(), app, s != null && s.apps().contains(app) ? contar(s, app) : "Sin nómina",
                            diferencia(s, prev, app), diferencia(s, base, app));
                }
            }
            detalle(wb, "Para seguimiento", informe.ausentes(), "No aparece en la nómina actual");
            detalle(wb, "Continúan", informe.continuan(), "Figura en ambas nóminas");
            detalle(wb, "Solo en la actual", informe.soloActual(), "No figura en la anterior; puede ser nueva o haber regresado");
            detalle(wb, "Nómina actual", new ArrayList<>(actual.chicas().values()), "Figura en la nómina actual");
            Sheet origen = wb.createSheet("Períodos incluidos");
            fila(origen, "Aplicación", "Período", "Lunes asignado");
            fechas.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEach(e -> {
                String[] partes = e.getKey().split("\n", 2);
                fila(origen, partes[0], partes[1], e.getValue().toString());
            });
            CellStyle cabecera = wb.createCellStyle();
            Font font = wb.createFont(); font.setBold(true); font.setColor(IndexedColors.WHITE.getIndex());
            cabecera.setFont(font); cabecera.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex()); cabecera.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            for (Sheet sheet : wb) {
                sheet.createFreezePane(0, 1);
                for (Cell c : sheet.getRow(0)) c.setCellStyle(cabecera);
                for (int i=0; i<8; i++) { sheet.autoSizeColumn(i); sheet.setColumnWidth(i, Math.min(16000, Math.max(4000, sheet.getColumnWidth(i)+500))); }
                sheet.setFitToPage(true);
                sheet.getPrintSetup().setLandscape(true);
                sheet.getPrintSetup().setFitWidth((short)1);
            }
            CellStyle nota = wb.createCellStyle(); nota.setWrapText(true); nota.setVerticalAlignment(VerticalAlignment.TOP);
            resumen.setColumnWidth(1, 16000);
            for (Row row : resumen) {
                if ("Criterio".equals(row.getCell(0).getStringCellValue())) {
                    row.getCell(1).setCellStyle(nota); row.setHeightInPoints(54);
                }
                if ("Aplicación".equals(row.getCell(0).getStringCellValue())) {
                    for (Cell cell : row) cell.setCellStyle(cabecera);
                }
            }
            wb.write(out); return out.toByteArray();
        }
    }
    private long contar(Semana s, String app) { return s.chicas().values().stream().filter(r -> app(r).equals(app)).count(); }
    private Object diferencia(Semana a, Semana b, String app) {
        return a != null && b != null && a.apps().contains(app) && b.apps().contains(app) ? contar(a, app)-contar(b, app) : "No comparable";
    }
    private void detalle(Workbook wb, String nombre, List<HistoricoIngreso> registros, String estado) {
        Sheet s = wb.createSheet(nombre);
        fila(s, "Aplicación", "ID", "Nombre", "WhatsApp", "Situación");
        registros.stream().sorted(Comparator.comparing(r -> Objects.toString(r.getNombreCompleto(), ""), String.CASE_INSENSITIVE_ORDER))
                .forEach(r -> fila(s, app(r), r.getIdentificacion(), r.getNombreCompleto(), r.getWhatsapp(), estado));
    }
    private void fila(Sheet s, Object... valores) {
        Row row = s.createRow(s.getPhysicalNumberOfRows());
        for (int i=0; i<valores.length; i++) {
            Cell cell = row.createCell(i);
            if (valores[i] instanceof Number n) cell.setCellValue(n.doubleValue());
            else cell.setCellValue(Objects.toString(valores[i], ""));
        }
    }
}
